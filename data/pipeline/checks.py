"""Work out the plant check ("Red mij"): ready-made question routes per plant, from data/rules/checks.toml.

A route is a small graph: ask a question, follow the answer, end at a result. Everything is computed here, so both
apps show the same questions and the same advice and need no logic of their own beyond walking the route.
How to walk one: shared/plant-db/README.md. Which texts belong to it: shared/i18n/checks.<lang>.json.

The safety rule, tested over every path of every plant: a plant hangs or yellows from too much water as well as
from too little, so watering advice needs a sign of drought, and "too much water" a look at the soil.
"""
from __future__ import annotations

import json
import math
import tomllib
import unicodedata
from dataclasses import dataclass, field
from pathlib import Path

from data.pipeline.curated import Plant

SEASONS = ("growing", "autumn", "winter")
SYMPTOMS = ("yellow_leaves", "drooping", "brown_leaves", "dull_leaves", "small_leaves", "leaf_drop", "spots",
            "pests", "other")
RESULTS = ("one", "two", "open", "feel_soil_first", "normal")
LATER = ("changed", "nothing_left")  # results the apps make themselves, when advice was tried and did not help
UNKNOWN = "unknown"

MAX_QUESTIONS = 4  # after the symptom itself, so five taps at most
MIN_QUESTIONS = 2  # one tap is too little to judge a plant on, unless the cause is plain to see
SURE, CERTAIN = 0.72, 0.95  # stop asking; stop asking even before MIN_QUESTIONS
ONE, TWO = 0.6, 0.62  # share of the first cause, or of the first two, to name one or two causes
MIN_GAIN = 0.04  # a question that teaches less than this is not worth asking
NEXT, MAX_NEXT = 0.03, 2  # after the one likely cause: the next best, for when that one was tried and did not help
ALSO = 0.25  # next to "feel the soil first": other causes with at least this share
MOISTURE = ("soil", "roots", "touch")
WATER = ("too_wet", "too_dry")
WETTER = {("soil", "wet"), ("soil", "moist"), ("roots", "mushy"), ("roots", "green"), ("touch", "mushy")}
SOAKED = {("soil", "wet"), ("roots", "mushy"), ("touch", "mushy")}
DRY = {("soil", "dry"), ("roots", "silver"), ("touch", "wrinkled")}
CONDITIONS = ("scientific_name", "genus", "plant_group", "leaf_cycle", "category", "place", "season", "soil_moisture",
              "light", "humidity", "hardiness")


class ChecksError(ValueError):
    pass


@dataclass(frozen=True)
class Question:
    answers: tuple[str, ...]
    usual: tuple[float, ...]
    given: dict[str, tuple[float, ...]]
    only: tuple[str, ...]
    on_request: bool

    def chance(self, cause: str) -> tuple[float, ...]:
        return self.given.get(cause, self.usual)


@dataclass(frozen=True)
class Knowledge:
    causes: dict[str, float]
    symptoms: dict[str, dict[str, float]]
    questions: dict[str, Question]
    rules: list[dict]

    @staticmethod
    def load(path: Path) -> "Knowledge":
        return Knowledge.parse(tomllib.loads(path.read_text(encoding="utf-8")))

    @staticmethod
    def parse(raw: dict) -> "Knowledge":
        causes = raw["causes"]

        def known(names, where: str) -> None:
            strange = sorted(set(names) - set(causes))
            if strange:
                raise ChecksError(f"{where}: unknown cause {', '.join(strange)}")

        if set(raw["symptoms"]) != set(SYMPTOMS):
            raise ChecksError(f"symptoms must be exactly: {', '.join(SYMPTOMS)}")
        for name, fits in raw["symptoms"].items():
            known(fits, f"symptom {name}")
        questions = {}
        for name, q in raw["questions"].items():
            given = {k: tuple(v) for k, v in q.items() if k not in ("answers", "usual", "only", "on_request")}
            known(given, f"question {name}")
            for row in (tuple(q["usual"]), *given.values()):
                if len(row) != len(q["answers"]) or (sum(row) and abs(sum(row) - 1) > 1e-9):
                    raise ChecksError(f"question {name}: each row needs one chance per answer, together 1")
            if name in RESULTS:
                raise ChecksError(f"question {name}: that is the name of a result")
            questions[name] = Question(tuple(q["answers"]), tuple(q["usual"]), given, tuple(q.get("only", ())),
                                       q.get("on_request", False))
        for n, rule in enumerate(raw["rule"], start=1):
            where = f"rule {n} {rule.get('when')}"
            if not rule.get("when") or set(rule["when"]) - set(CONDITIONS):
                raise ChecksError(f"{where}: conditions must be from {', '.join(CONDITIONS)}")
            if not rule.get("source") or set(rule["source"]) - set(raw["sources"]):
                raise ChecksError(f"{where}: needs a source from [sources]")
            known([*rule.get("times", {}), *rule.get("set", {})], where)
            if set([*rule.get("ask", []), *rule.get("skip", [])]) - set(questions):
                raise ChecksError(f"{where}: unknown question")
        return Knowledge(causes, raw["symptoms"], questions, raw["rule"])

    def unused_rules(self, plants: list[Plant]) -> list[dict]:
        """Rules whose plant conditions match no plant: a typo, or a plant that was removed."""
        return [r for r in self.rules if not any(_matches(r["when"], p, s) for p in plants for s in SEASONS)]


def place(p: Plant) -> str:
    return "outdoor" if p.category == "outdoor" or (p.category == "both" and p.hardiness == "hardy") else "indoor"


def _matches(when: dict, p: Plant, season: str) -> bool:
    for key, wanted in when.items():
        value = season if key == "season" else place(p) if key == "place" else getattr(p, key)
        if value not in (wanted if isinstance(wanted, list) else [wanted]):
            return False
    return True


def symptoms_of(p: Plant) -> tuple[str, ...]:
    """What can go wrong with this plant: a cactus has no leaves to lose."""
    return tuple(s for s in SYMPTOMS if not (p.plant_group == "cactus" and s == "leaf_drop"))


def is_normal(p: Plant, season: str, symptom: str) -> bool:
    """The plant does this every year at this time, so there is nothing to save."""
    if p.leaf_cycle == "summer_rest":  # spring bulbs and the like: gone after flowering, back the next year
        if season == "growing":
            return symptom in ("yellow_leaves", "brown_leaves", "drooping", "leaf_drop")
        return symptom == "leaf_drop" and place(p) == "outdoor"
    if season == "growing" or p.leaf_cycle == "evergreen":
        return False
    if symptom in ("yellow_leaves", "brown_leaves", "leaf_drop"):
        return True
    return symptom == "drooping" and p.leaf_cycle in ("dies_back", "annual")


# First words that keep their capital in the middle of a sentence: "je Japanse esdoorn", but "je vrouwentong".
KEEP_CAPITAL = {
    "nl": """Afrikaanse Afrikaantje Amerikaanse Californische Chinees Chinese Dalmatiëklokje Europese Gelderse
        Indisch Italiaanse Japans Japanse Kaaps Kaapse Kaukasisch Mexicaanse Nieuw-Guinea-impatiens Noorse Oost-Indische
        Patagonisch Portugese Russische Spaanse Toscaanse Zeeuws Zweedse""".split(),
    "en": """Adanson's African Balkan Barberton Boston Brazilian California Cape China Chinese Christmas Cretan
        Dalmatian Easter Ebbing's English European French Grecian Indian Italian Japanese Lawson Leyland London
        Mediterranean Mexican Michaelmas Moses-in-the-cradle New Norway Oregon Persian Peruvian Portugal Russian Shasta
        Siberian Spanish Swedish Swiss Triostar Turkish Virginia ZZ""".split(),
}


def in_text(p: Plant, lang: str) -> str:
    """What replaces {plant} in the texts of this language. The French and German texts leave the word for "your" to the
    name, because it depends on the gender. German uses {plant} only as a subject, so one case is enough."""
    name = in_sentence(p.names(lang)[0], lang)
    if lang == "fr":
        vowel = unicodedata.normalize("NFKD", name.replace("œ", "oe"))[0] in "aeiouh"  # "ton agapanthe", though feminine
        return f"{'ta' if p.gender_fr == 'f' and not vowel else 'ton'} {name}"
    if lang == "de":
        return f"{'deine' if p.gender_de == 'f' else 'dein'} {name}"
    return name


def in_sentence(name: str, lang: str) -> str:
    """The name as it stands in the middle of a sentence."""
    if lang == "de":
        return name  # nouns keep their capital, and so do the adjectives in the name of a species
    if name.split(" ")[0] in KEEP_CAPITAL.get(lang, ()):
        return name
    start = 2 if name.startswith("IJ") else 1
    return name[:start].lower() + name[start:]


@dataclass
class Routes:
    """Collects the nodes of all routes; equal nodes are stored once."""
    know: Knowledge
    nodes: list[str] = field(default_factory=list)
    _ids: dict[str, int] = field(default_factory=dict)
    _starts: dict[tuple, int] = field(default_factory=dict)

    def start(self, p: Plant, season: str, symptom: str) -> int:
        """The first node of the route for this plant, season and symptom."""
        node = self._tree(*self._profile(p, season), symptom)
        if is_normal(p, season, symptom):
            return self._node(["normal", node])
        return node

    def _node(self, body: list) -> int:
        """A question: its name, then the next node per answer (null: not offered) with "I don't know" last.
        A result: its kind, then the causes, the likeliest first ("one" names only the first, the next ones are for
        when that was tried and did not help). "normal" has the node to go on with instead."""
        text = json.dumps(body, separators=(",", ":"))
        if text not in self._ids:
            self._ids[text] = len(self.nodes)
            self.nodes.append(text)
        return self._ids[text]

    def _profile(self, p: Plant, season: str) -> tuple[tuple, tuple]:
        weights = dict(self.know.causes)
        ask = [name for name, q in self.know.questions.items() if not q.on_request]
        for rule in self.know.rules:
            if _matches(rule["when"], p, season):
                for cause, factor in rule.get("times", {}).items():
                    weights[cause] *= factor
                weights.update(rule.get("set", {}))
                ask = [q for q in ask if q not in rule.get("skip", [])]
                ask += [q for q in rule.get("ask", []) if q not in ask]
        # Twelve digits: products in another order must not make another profile.
        return tuple(float(f"{weights[c]:.12g}") for c in self.know.causes), tuple(q for q in self.know.questions if q in ask)

    def _tree(self, weights: tuple, ask: tuple, symptom: str) -> int:
        key = (weights, ask, symptom)
        if key not in self._starts:
            fits = self.know.symptoms[symptom]
            causes = {c: w * fits[c] for c, w in zip(self.know.causes, weights) if w and c in fits}
            questions = []
            for name in ask:
                q = self.know.questions[name]
                if q.only and symptom not in q.only or symptom == "pests" and symptom not in q.only:
                    continue
                if any(c in q.given for c in causes):  # else no answer could change anything
                    questions.append(name)
            self._starts[key] = _Tree(self, questions).grow(_share(causes), ())
        return self._starts[key]


def _share(causes: dict[str, float]) -> dict[str, float]:
    total = sum(causes.values())
    return {c: v / total for c, v in causes.items() if v > 0}


def _doubt(causes: dict[str, float]) -> float:
    return -sum(v * math.log(v) for v in causes.values())


def _ranked(causes: dict[str, float]) -> list[tuple[str, float]]:
    return sorted(causes.items(), key=lambda t: (-round(t[1], 6), t[0]))


class _Tree:
    def __init__(self, routes: Routes, questions: list[str]):
        self.routes, self.questions = routes, questions
        self.moisture = next((q for q in MOISTURE if q in questions), None)  # soil when it is asked, else roots or leaf

    def grow(self, causes: dict[str, float], asked: tuple) -> int:
        question = self._next(causes, asked)
        if question is None:
            return self._result(causes, asked)
        q = self.routes.know.questions[question]
        follow = {}
        for i, answer in enumerate(q.answers):
            left = {c: v * q.chance(c)[i] for c, v in causes.items()}
            if sum(left.values()) > 0:  # an answer that fits no cause of this plant is not offered
                follow[answer] = self.grow(_share(left), (*asked, (question, answer)))
        follow[UNKNOWN] = self.grow(causes, (*asked, (question, UNKNOWN)))
        if len(set(follow.values())) == 1:
            return follow[UNKNOWN]
        return self.routes._node([question, *(follow.get(a) for a in (*q.answers, UNKNOWN))])

    def _next(self, causes: dict[str, float], asked: tuple) -> str | None:
        left = [q for q in self.questions if q not in {name for name, _ in asked}]
        if len(asked) == MAX_QUESTIONS or not left:
            return None
        cause, share = _ranked(causes)[0]
        look = self.moisture in left and cause in WATER  # never settle on water without looking
        if share >= (SURE if len(asked) >= MIN_QUESTIONS else CERTAIN) and not look:
            return None
        if look and (share >= SURE or len(asked) == MAX_QUESTIONS - 1):
            return self.moisture
        best, best_gain = None, MIN_GAIN if asked else 0.0
        for name in left:
            gain = round(self._gain(causes, name), 6)
            if gain > best_gain:
                best, best_gain = name, gain
        return best

    def _gain(self, causes: dict[str, float], name: str) -> float:
        q = self.routes.know.questions[name]
        after = 0.0
        for i in range(len(q.answers)):
            left = {c: v * q.chance(c)[i] for c, v in causes.items()}
            chance = sum(left.values())
            if chance > 0:
                after += chance * _doubt(_share(left))
        return _doubt(causes) - after

    def _result(self, causes: dict[str, float], asked: tuple) -> int:
        seen = set(asked)
        dry, wetter = bool(seen & DRY) and not seen & SOAKED, bool(seen & WETTER)
        looked = dry or wetter
        denied = {"too_wet"} if dry else {"too_dry"} if wetter else set()
        ranked = _ranked(_share({c: v for c, v in causes.items() if c not in denied}))
        kind, named = _verdict(ranked)
        if not looked and any(c in WATER for c in named[:2]):
            rest = [c for c, v in _ranked(causes) if c not in WATER and v >= ALSO]
            return self.routes._node(["feel_soil_first", *rest[:2]])
        if not looked:
            named = [c for c in named if c not in WATER]
            ranked = [(c, v) for c, v in ranked if c not in WATER]
        if kind == "one":
            named += [c for c, v in ranked if c not in named and v >= NEXT][:MAX_NEXT]
        return self.routes._node([kind, *named])


def _verdict(ranked: list[tuple[str, float]]) -> tuple[str, list[str]]:
    names = [c for c, _ in ranked]
    if ranked[0][1] >= ONE:
        return "one", names[:1]
    if ranked[0][1] + ranked[1][1] >= TWO:
        return "two", names[:2]
    return "open", names[:3]
