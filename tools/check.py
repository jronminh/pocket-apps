"""Check the three built APKs against their manifests without using adb."""
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGES = {"dashboard": "local.dashboard", "hotspot": "local.shortcuts", "browser": "local.browser"}


def check(name, package, aapt2):
    manifest = ET.parse(ROOT / name / "AndroidManifest.xml").getroot()
    apk = ROOT / "out" / (name + ".apk")
    with zipfile.ZipFile(apk) as archive:
        if "classes.dex" not in archive.namelist() or archive.testzip():
            raise ValueError("invalid APK contents")

    info = subprocess.check_output([aapt2, "dump", "badging", apk], text=True)
    sdk = manifest.find("uses-sdk")
    fields = {
        "package: name=": package,
        "versionCode=": manifest.attrib[ANDROID + "versionCode"],
        "minSdkVersion:": sdk.attrib[ANDROID + "minSdkVersion"],
        "targetSdkVersion:": sdk.attrib[ANDROID + "targetSdkVersion"],
    }
    for field, expected in fields.items():
        if field + "'" + expected + "'" not in info:
            raise ValueError(f"expected {field}{expected}")
    requested = {e.attrib[ANDROID + "name"] for e in manifest.findall("uses-permission")}
    if set(re.findall(r"uses-permission: name='([^']+)'", info)) != requested:
        raise ValueError("APK permissions differ from the manifest")

    result = subprocess.run(["jarsigner", "-J-Duser.language=en", "-verify", apk],
                            stdout=subprocess.PIPE, text=True, check=True)
    if "jar verified." not in result.stdout or "unsigned entries" in result.stdout:
        raise ValueError("missing or incomplete JAR signature")
    print(f"ok   {package} v{fields['versionCode=']} ({apk.stat().st_size} bytes)")


def main():
    if not os.environ.get("TOOLS"):
        sys.exit("Set TOOLS as described in README.md")
    failures = 0
    for name, package in PACKAGES.items():
        try:
            check(name, package, Path(os.environ["TOOLS"]) / "aapt2")
        except (OSError, subprocess.CalledProcessError, ValueError, KeyError,
                ET.ParseError, zipfile.BadZipFile) as error:
            print(f"FAIL {name}: {error}")
            failures += 1
    print(f"{failures} failed")
    return int(bool(failures))


if __name__ == "__main__":
    sys.exit(main())
