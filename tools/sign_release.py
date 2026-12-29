#!/usr/bin/env python3
"""Sign one release APK for Android 8+ and package the four GitHub release assets."""
import argparse
import getpass
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
CERT = ROOT / "app/src/main/res/raw/release_signer.crt"
COMPAT = "da943c218a48af271f3f35fa23fdc4a7801b125ca160e63d652a593acbc1ac51"
RELEASE = "93ef754f9fc655af88be2a4b83a1f3fe1062fe26063d4d923a77bf7107678368"
UNSIGNED = ROOT / "app/build/outputs/apk/current/release/app-current-release-unsigned.apk"


def password(prompt):
    if prompt:
        value = getpass.getpass("Keystore password: ").encode()
    else:
        value = subprocess.check_output([
            "/usr/bin/security", "find-generic-password", "-a", "release-2026",
            "-s", "io.frtsvnth.disktv.signing", "-w",
        ]).rstrip(b"\n")
    if not value or b"\n" in value or b"\r" in value:
        raise SystemExit("Expected a single-line keystore password")
    return value + b"\n"


def metadata(sdk, apk):
    badging = subprocess.check_output([sdk / "aapt", "dump", "badging", apk], text=True)
    match = re.match(
        r"package: name='io\.frtsvnth\.disktv' versionCode='([0-9]+)' "
        r"versionName='([0-9]{1,8}[.][0-9]{1,8}[.][0-9]{1,8})'", badging)
    if not match or "application-debuggable" in badging or "sdkVersion:'26'" not in badging:
        raise SystemExit("Unexpected APK package, version, minimum SDK or debug flag")
    code, version = match.groups()
    if not 16 <= int(code) <= 2147483647 or not 0 < apk.stat().st_size <= 64 * 1024 * 1024:
        raise SystemExit("APK exceeds updater version or size limits")
    with zipfile.ZipFile(apk) as data:
        if not any(data.read(p) == CERT.read_bytes() for p in data.namelist() if p.endswith(".crt")):
            raise SystemExit("Missing release certificate in APK")
    return int(code), version


def verify(sdk, apk):
    subprocess.run([sdk / "zipalign", "-c", "-p", "4", apk], check=True)
    signer = sdk / "apksigner"
    subprocess.run([signer, "verify", "--verbose", apk], check=True)
    lineage = subprocess.check_output(
        [signer, "lineage", "--in", apk, "--print-certs", "-v"], text=True)
    if (re.findall(r"in lineage certificate SHA-256 digest: (\w+)", lineage) != [COMPAT, RELEASE]
            or "Has installed data capability: true" not in lineage.split("Signer #2")[0]
            or re.search(r"Has rollback capability\s*: true", lineage)):
        raise SystemExit("Unexpected Android signing lineage or capabilities")
    for api in (26, 27, 28, 31, 32, 33, 34):
        result = subprocess.check_output([
            signer, "verify", "--print-certs", "--min-sdk-version", str(api),
            "--max-sdk-version", str(api), apk], text=True)
        # Build Tools 34 prints both SDK ranges when v3.1 applies.
        actual = dict(re.findall(r"^Signer (.+?) certificate SHA-256 digest: (\w+)", result, re.M))
        expected = {"#1": COMPAT} if api < 33 else {
            "(minSdkVersion=24, maxSdkVersion=32)": COMPAT,
            "(minSdkVersion=33, maxSdkVersion=2147483647)": RELEASE,
        }
        if actual != expected:
            raise SystemExit(f"Unexpected certificate on API {api}: {result}")
        print(f"API {api}: verified {'release' if api >= 33 else 'compatibility'} signer")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, nargs="?", default=UNSIGNED)
    parser.add_argument("--prompt", action="store_true", help="Ask instead of using macOS Keychain")
    parser.add_argument("--output", type=Path, default=ROOT / "build", help="Parent of the release directory")
    args = parser.parse_args()
    sdk = Path(os.environ["ANDROID_HOME"]) / "build-tools/34.0.0"
    keys = Path(os.environ.get("DISKTV_SIGNING_DIR", Path.home() / "Library/Application Support/DiskTV/signing"))
    if hashlib.sha256(CERT.read_bytes()).hexdigest() != RELEASE:
        raise SystemExit("Wrong pinned certificate")
    code, version = metadata(sdk, args.apk)
    dest = args.output / f"DiskTV-{version}"
    if dest.exists():
        raise SystemExit(f"Refusing to overwrite {dest}. Choose another --output directory.")
    args.output.mkdir(parents=True, exist_ok=True)
    secret = password(args.prompt)
    with tempfile.TemporaryDirectory(dir=args.output) as tmp:
        folder = Path(tmp)
        apk = folder / "DiskTV-New.apk"
        subprocess.run([
            sdk / "apksigner", "sign", "--v1-signing-enabled", "false",
            "--v2-signing-enabled", "true", "--v3-signing-enabled", "true",
            "--v4-signing-enabled", "false", "--rotation-min-sdk-version", "33",
            "--lineage", keys / "rotation.lineage",
            "--ks", keys / "compat.p12", "--ks-key-alias", "compat", "--ks-pass", "stdin",
            "--next-signer", "--ks", keys / "release.p12", "--ks-key-alias", "disktv",
            "--ks-pass", "stdin", "--out", apk, args.apk,
        ], input=secret * 2, check=True)
        verify(sdk, apk)
        if metadata(sdk, apk) != (code, version):
            raise SystemExit("Signed APK differs from input version")
        signature = subprocess.check_output([
            "java", ROOT / "tools/SignUpdate.java", keys / "release.p12", CERT, apk,
        ], input=secret).decode("ascii").strip()
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        info = {
            "versionCode": code, "versionName": version,
            "apkUrl": f"https://github.com/frtsvnth/disk-tv/releases/download/v{version}/{apk.name}",
            "size": apk.stat().st_size, "sha256": digest, "releaseSignature": signature,
        }
        (folder / "update-new.json").write_text(json.dumps(info, indent=2) + "\n")
        public = folder / f"DiskTV-{version}.apk"
        shutil.copyfile(apk, public)
        (folder / "SHA256SUMS.txt").write_text(f"{digest}  {public.name}\n{digest}  {apk.name}\n")
        folder.rename(dest)
    print(f"Verified release assets in {dest}")


if __name__ == "__main__":
    main()
