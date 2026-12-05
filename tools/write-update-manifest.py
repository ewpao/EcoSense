#!/usr/bin/env python3
"""Write update.json for a same-certificate, verified production APK."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess

def apk_metadata(tool, path):
    result = subprocess.check_output([tool, "dump", "badging", str(path)], text=True, encoding="utf-8")
    first = next(line for line in result.splitlines() if line.startswith("package: "))
    return dict(re.findall(r"\s(name|versionCode|versionName)='([^']*)'", first))

def certificates(tool, path):
    result = subprocess.check_output([tool, "verify", "--print-certs", "--min-sdk-version", "26", str(path)],
                                     text=True, encoding="utf-8")
    matches = re.findall(r"^Signer #(\d+) certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", result, re.M)
    if not matches:
        raise SystemExit(f"Cannot verify signing certificate for {path.name}")
    return {digest.lower() for _, digest in matches}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--previous-apk", type=Path, required=True)
    parser.add_argument("--aapt", default="aapt")
    parser.add_argument("--apksigner", default="apksigner")
    args = parser.parse_args()
    meta = apk_metadata(args.aapt, args.apk)
    previous = apk_metadata(args.aapt, args.previous_apk)
    version = meta.get("versionName", "")
    code = int(meta.get("versionCode", "0"))
    if (meta.get("name") != "com.ecosense.app" or previous.get("name") != meta.get("name") or
        not re.fullmatch(r"\d+\.\d+\.\d+", version) or args.apk.name != f"EcoSense-v{version}.apk" or
        not int(previous.get("versionCode", "0")) < code <= 2_100_000_000):
        raise SystemExit("Expected a newer production APK with matching name and version, not a preview.")
    if certificates(args.apksigner, args.apk) != certificates(args.apksigner, args.previous_apk):
        raise SystemExit("Signing certificates do not match the previous release.")
    digest = hashlib.sha256()
    with args.apk.open("rb") as src:
        for chunk in iter(lambda: src.read(1024 * 1024), b""):
            digest.update(chunk)
    file = args.apk.with_name("update.json")
    file.write_text(json.dumps(dict(schemaVersion=1, versionCode=code, apk=args.apk.name,
                                    sha256=digest.hexdigest()), indent=2) + "\n", encoding="utf-8")
    print(file)

if __name__ == "__main__":
    main()
