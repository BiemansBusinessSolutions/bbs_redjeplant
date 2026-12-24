#!/usr/bin/env python3
"""Puts what the iPhone app shares with the other apps into its bundle. Xcode runs this in every build ("Shared resources").

    python3 apps/ios/scripts/resources.py <folder of the app bundle>      or --check, to only check the texts

Nothing is copied into the source tree. Texts come from the Android app's strings.xml and shared/i18n, so that a new
language there is a new language here; Resources/strings/<lang>.json has what only the iPhone app says, or says differently.
It has to work with Python 3.9, which is what Xcode has.
"""
import json
import plistlib
import re
import shutil
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

IOS = Path(__file__).resolve().parent.parent
REPO = IOS.parent.parent
SHARED = REPO / "shared"
ANDROID = REPO / "apps/android"
RES = ANDROID / "app/src/main/res"


def fail(message: str) -> None:
    print(f"error: {message}")
    sys.exit(1)


def release(name: str, probe: str) -> Path:
    """A downloaded release: the iPhone app's own, or the one that the Android app already has."""
    for app in (IOS, ANDROID):
        if (app / name / probe).exists():
            return app / name
    fail(f"no {name}. Run apps/ios/scripts/fetch-releases.sh first.")


def unescape(text: str) -> str:
    """Android's string escapes, and %1$s as Foundation writes it."""
    text = re.sub(r"\s*\n\s*", " ", text)
    text = re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m[1], 16)), text)
    text = re.sub(r"\\(.)", lambda m: "\n" if m[1] == "n" else m[1], text)
    return re.sub(r"%(\d)\$s", r"%\1$@", text)


def site_texts(lang: str) -> dict[str, str]:
    """What the site says about sync and paying: `sync.file_text` with {names} and {link} becomes sync_file_text with %1$@ and %2$@."""
    read = lambda l: json.loads((REPO / f"apps/web/src/lib/i18n/{l}.json").read_text("utf-8"))
    dutch, out = read("nl"), {}
    # A text that is not translated yet is in English, and the build says so.
    own = read(lang)
    if missing := [k for k in dutch if k.startswith(("sync.", "pay.")) and k not in own]:
        print(f"warning: {len(missing)} texts about sync are not in {lang} yet")
    for key, text in (read("en") | own).items():
        if key.startswith(("sync.", "pay.")):
            slots = list(dict.fromkeys(re.findall(r"\{(\w+)\}", dutch[key])))
            out[key.replace(".", "_")] = re.sub(r"\{(\w+)\}", lambda m: f"%{slots.index(m[1]) + 1}$@", text)
    return out


def texts() -> dict[str, dict[str, str]]:
    out = {}
    for domain in sorted(SHARED.glob("i18n/domain.*.json")):
        lang = domain.name.split(".")[1]
        folder = RES / ("values" if lang == "nl" else f"values-{lang}")
        own = IOS / f"Resources/strings/{lang}.json"
        if not (folder / "strings.xml").exists() or not own.exists():
            fail(f"{lang}: needs {folder}/strings.xml and {own}")
        words = site_texts(lang) | {k.replace(".", "_"): v for k, v in json.loads(domain.read_text("utf-8")).items()}
        for item in ET.parse(folder / "strings.xml").getroot().iter("string"):
            words[item.get("name")] = unescape("".join(item.itertext()))
        words |= json.loads(own.read_text("utf-8"))
        out[lang] = words
    return out


def check(words: dict[str, dict[str, str]]) -> None:
    """Every key in the code exists in every language, with the same places to fill in."""
    used = {}
    for file in sorted((IOS / "RedJePlant").rglob("*.swift")):
        for match in re.finditer(r'\bt\((?:[\w. =]+\? *)?\s*"([^"\\]+)"', file.read_text("utf-8")):
            used.setdefault(match[1], file.name)
    if len(used) < 50:
        fail("the texts in the code were not found")
    slots = lambda text: sorted(re.findall(r"%(?:\d\$)?@", text))
    for lang, own in words.items():
        for key, file in used.items():
            if key not in own:
                fail(f"{file}: no text {key} in {lang}")
        for key, text in own.items():
            if slots(text) != slots(words["nl"].get(key, text)):
                fail(f"{key} in {lang} has other places to fill in than in Dutch")
        if missing := words["nl"].keys() - own.keys() - {"app_name"}:
            fail(f"{lang} misses {sorted(missing)}")


def ground() -> None:
    """The launch screen comes from the asset catalogue, so it can't read the design tokens itself."""
    colours = json.loads((SHARED / "design-tokens/tokens.json").read_text("utf-8"))["color"]
    asset = json.loads((IOS / "RedJePlant/Assets.xcassets/Ground.colorset/Contents.json").read_text("utf-8"))["colors"]
    for theme, entry in zip(("light", "dark"), asset):
        parts = entry["color"]["components"]
        have = "#" + "".join(parts[c].removeprefix("0x") for c in ("red", "green", "blue"))
        if have.upper() != colours[theme]["background"]["$value"].upper():
            fail(f"Ground.colorset ({theme}) is not the background of shared/design-tokens")


def fresh(folder: Path) -> Path:
    shutil.rmtree(folder, ignore_errors=True)
    folder.mkdir(parents=True)
    return folder


def copy(files, folder: Path) -> None:
    folder = fresh(folder)
    files = list(files)
    if not files:
        fail(f"nothing for {folder.name}")
    for file in files:
        shutil.copyfile(file, folder / file.name)


def build(app: Path, words: dict[str, dict[str, str]]) -> None:
    plant_db, model = release("plant-db", "plant.db"), release("id-model", "species.json")
    copy(sorted((SHARED / "care-rules/rules").glob("*.json")), app / "care-rules")
    copy(SHARED.glob("i18n/checks.*.json"), app / "checks")
    copy([SHARED / "drawings/recipes.json", SHARED / "icons/facts.json", SHARED / "design-tokens/tokens.json"], app / "design")
    copy([*(SHARED / "user-db/migrations").glob("*.sql"), SHARED / "user-db/migrations.lock.json"], app / "user-db")
    copy([SHARED / "plant-db/keys/plant-db-mldsa65.pub.pem", *(plant_db / n for n in ("plant.db", "manifest.json", "manifest.sig"))], app / "plant-db")
    copy((plant_db / "thumbs").glob("*.webp"), app / "plant-photos")
    names = json.loads((SHARED / "identification/model.json").read_text("utf-8"))["files"]
    copy([SHARED / "identification/model.json", *(model / n for n in names)], app / "identify")
    copy([SHARED / "cutout" / n for n in ("model.json", "encoder.onnx", "decoder.onnx")], app / "cutout")
    copy([SHARED / "sync/plants.txt"], app / "sync")
    copy(RES.glob("font/rethink_sans_*.ttf"), app / "fonts")
    android = ANDROID / "app/src/main/assets/licences"
    copy([*(android / n for n in ("apache-2.0.txt", "bioclip-2-MIT.txt", "onnx-runtime-MIT.txt", "rethink-sans-OFL.txt")),
          *(IOS / "Resources/licences").glob("*.txt")], app / "licences")
    for lang, own in words.items():
        folder = fresh(app / f"{lang}.lproj")
        (folder / "Localizable.strings").write_bytes(plistlib.dumps(own, fmt=plistlib.FMT_BINARY))
        info = {"CFBundleDisplayName": "Red je plant", "NSCameraUsageDescription": own["camera_reason"]}
        (folder / "InfoPlist.strings").write_bytes(plistlib.dumps(info, fmt=plistlib.FMT_BINARY))


if __name__ == "__main__":
    if len(sys.argv) != 2:
        fail("give the folder of the app bundle, or --check")
    words = texts()
    check(words)
    ground()
    if sys.argv[1] != "--check":
        build(Path(sys.argv[1]), words)
