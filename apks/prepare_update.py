"""Check or publish metadata for the newest signed standalone build in this directory."""
import argparse
import hashlib
import json
import re
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
PACKAGE = "dev.triplog"
# Public certificate fingerprint from the standalone 1.0 build.
SIGNER = "14d2cc12b80830d781813aaa46f8bbb0864da9d9a78ed805c1b0653c977ab163"


def inspect(tools, apk):
    badging = subprocess.check_output([tools / "aapt", "dump", "badging", apk], text=True)
    match = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    if not match or match[1] != PACKAGE or apk.name != f"trip-log-v{match[3]}-debug.apk":
        raise SystemExit(f"Unexpected package or version in {apk.name}")
    output = subprocess.check_output([tools / "apksigner", "verify", "--print-certs", apk], text=True)
    if re.findall(r"certificate SHA-256 digest: (\w+)", output) != [SIGNER]:
        raise SystemExit(f"{apk.name} is signed with a different key")
    return {
        "versionCode": int(match[2]), "versionName": match[3], "file": apk.name,
        "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("build_tools", type=Path, help="Directory containing Android aapt and apksigner")
    parser.add_argument("--write", action="store_true", help="Update the local manifest after verification")
    args = parser.parse_args()
    builds = [inspect(args.build_tools, apk) for apk in HERE.glob("*.apk")
              if re.fullmatch(r"trip-log-v\d+(?:\.\d+)+-debug\.apk", apk.name)]
    if not builds or len({b["versionCode"] for b in builds}) != len(builds):
        raise SystemExit("Expected standalone builds with distinct version codes")
    release = max(builds, key=lambda b: b["versionCode"])
    path = HERE / "updates.json"
    manifest = json.loads(path.read_text()) if path.exists() else {}
    previous = manifest.get(PACKAGE, {})
    if previous.get("versionCode", 0) >= release["versionCode"] and previous != release:
        raise SystemExit("Increment versionCode and versionName before publishing a new APK")
    if args.write:
        manifest[PACKAGE] = release
        path.write_text(json.dumps(manifest, indent=2) + "\n")
    elif previous != release:
        raise SystemExit("Run with --write to prepare the newest standalone update")
    print(f"Verified {release['file']} with version code {release['versionCode']}")


if __name__ == "__main__":
    main()
