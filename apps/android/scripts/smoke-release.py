#!/usr/bin/env python3
"""Uses the release build on a running emulator: find a plant, see its photos, add it, water it, restart, open the settings,
identify a photo, check a plant, cut out a photo, enter a plant code.

The device tests run on the debug build. Google Play gets the release build, which R8 has shrunk, and that can break
an app that passes every other check. Run after `./gradlew :app:assembleRelease` without an upload key; this script signs
the APK with a key it makes and throws away.
"""

import json
import os
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

APP = "nl.redjeplant.app"
ROOT = Path(__file__).resolve().parent.parent
SDK = Path(os.environ["ANDROID_HOME"])
ADB = str(SDK / "platform-tools/adb")
STRINGS = {s.get("name"): s.text for s in ET.parse(ROOT / "app/src/main/res/values-en/strings.xml").getroot().iter("string")}


def adb(*args: str) -> str:
    return subprocess.run([ADB, *args], check=True, capture_output=True, text=True).stdout


def crashes() -> str:
    return adb("logcat", "-d", "-b", "crash")


def nodes() -> list[tuple[str, tuple[int, int]]]:
    """The texts and descriptions on the screen, with the middle of each."""
    try:
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        root = ET.fromstring(adb("shell", "cat", "/sdcard/ui.xml"))
    except (subprocess.CalledProcessError, ET.ParseError):
        return []  # The screen was still moving.
    found = []
    for node in root.iter("node"):
        x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds", "[0,0][0,0]")))
        for value in (node.get("text"), node.get("content-desc")):
            if value and x2 > x1 and y2 > y1:
                found.append((value, ((x1 + x2) // 2, (y1 + y2) // 2)))
    return found


def find(text: str, seconds: int = 30, scroll: bool = False) -> tuple[int, int]:
    print(f"looking for: {text}", flush=True)
    end = time.time() + seconds
    screen = []
    while time.time() < end:
        screen = nodes()
        for value, middle in screen:
            if text in value:
                return middle
        if APP in crashes():
            break
        if scroll:
            adb("shell", "input", "swipe", "540", "1500", "540", "900", "300")
        time.sleep(1)
    print("on the screen:", [value for value, _ in screen])
    print(crashes())
    sys.exit(f"Not found: {text}")


def tap(text: str, **how) -> None:
    x, y = find(text, **how)
    adb("shell", "input", "tap", str(x), str(y))


def choose_photo(name: str) -> None:
    """Puts one photo on the phone and picks it in Android's photo picker."""
    adb("shell", "rm", "-f", "/sdcard/Pictures/*.jpg")
    adb("push", str(ROOT.parent.parent / f"shared/conformance/identification/{name}.jpg"), f"/sdcard/Pictures/{name}.jpg")
    adb("shell", "content", "call", "--method", "scan_volume", "--uri", "content://media", "--arg", "external_primary")
    tap(STRINGS["identify_choose"], scroll=True)
    tap("Photo taken", seconds=60)  # What Android's photo picker calls a photo.


def main() -> None:
    apk = ROOT / "app/build/outputs/apk/release/app-release-unsigned.apk"
    signer = sorted((SDK / "build-tools").glob("*/apksigner"), key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)])[-1]
    signed = apk.with_name("app-release-smoke.apk")
    with tempfile.TemporaryDirectory() as folder:
        key = ["-keystore", f"{folder}/key", "-storepass", "android", "-keypass", "android", "-alias", "smoke"]
        subprocess.run(["keytool", "-genkeypair", *key, "-keyalg", "RSA", "-dname", "CN=Smoke test"], check=True)
        subprocess.run([str(signer), "sign", "--ks", f"{folder}/key", "--ks-pass", "pass:android", "--out", str(signed), str(apk)], check=True)
    subprocess.run([ADB, "uninstall", APP], check=False, capture_output=True)
    adb("install", str(signed))
    # Without an on-screen keyboard nothing is hidden behind it.
    for keyboard in adb("shell", "ime", "list", "-s").split():
        adb("shell", "ime", "disable", keyboard)
    adb("logcat", "-c", "-b", "all")
    start = ("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")

    adb(*start)
    tap(STRINGS["nav_search"], seconds=60)
    tap(STRINGS["finder_placeholder"])
    adb("shell", "input", "text", "monstera%sdeliciosa")
    tap("Monstera deliciosa", scroll=True)
    find(STRINGS["species_toxic_to_pets_toxic"])
    # Its photos, which come from the site.
    tap(STRINGS["gallery_open"], scroll=True)
    find(STRINGS["gallery_like"], seconds=60)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap(STRINGS["plants_add"], scroll=True)
    # The plant reacts to its care, and its page then says so.
    tap(STRINGS["plants_water_now"], scroll=True)
    find(STRINGS["plants_watered_today"])

    # The plant is still there after a restart.
    adb("shell", "am", "force-stop", APP)
    adb(*start)
    find("Swiss cheese plant", seconds=60)

    tap(STRINGS["nav_settings"])
    find(STRINGS["settings_about"])
    find(STRINGS["legal_details"], scroll=True)

    # The library that runs the model is native code that calls back into Java, which R8 could break.
    tap(STRINGS["nav_search"])
    choose_photo("monstera")
    find(STRINGS["identify_sure"], seconds=60)
    find("Monstera deliciosa")

    # The plant check: "don't know" to every question after the first, until the advice.
    texts = json.loads((ROOT.parent.parent / "shared/i18n/checks.en.json").read_text(encoding="utf-8"))
    tap(STRINGS["nav_plants"])
    tap("Swiss cheese plant")
    tap(STRINGS["check_open"], scroll=True)
    find(STRINGS["check_what"])
    tap(texts["symptom.yellow_leaves"])
    tap(texts["answer.soil.wet"], scroll=True)
    for _ in range(5):
        time.sleep(1)
        if any(value == STRINGS["check_do"] for value, _ in nodes()):
            break
        tap(texts["answer.unknown"], scroll=True)
    find(STRINGS["check_do"])

    # Cut the plant out of a photo of your own.
    tap(STRINGS["nav_plants"])
    tap("Swiss cheese plant")
    tap(STRINGS["look_open"], scroll=True)
    tap(STRINGS["look_tab_photo"])
    choose_photo("spathiphyllum")
    find(STRINGS["look_cutout_fix"], seconds=90, scroll=True)

    # Sync, as far as it goes without a subscription: the keys from a plant code, and what the server says about it. Nobody
    # has plants with this code.
    link = json.loads((ROOT.parent.parent / "shared/conformance/sync/crypto.json").read_text(encoding="utf-8"))["vectors"][0]["link"]
    adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW", "-d", f"'{link}'", "-n", f"{APP}/.MainActivity")
    find(STRINGS["sync_join_none"], seconds=60, scroll=True)
    if APP in crashes():
        sys.exit(crashes())
    print("The release build works.")


if __name__ == "__main__":
    main()
