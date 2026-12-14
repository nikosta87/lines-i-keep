"""Verify an Android release using only public signing information and Android Build Tools."""

import argparse
import check_distribution
import hashlib
import re
import subprocess
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
RELEASE = "e8e5beb31c2da0c6e6d934440be69fbdebc798880cabac53f83cc64afeb6889b"


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def run(*args):
    return subprocess.check_output(args, text=True)


def check_signatures(apk):
    report = run("apksigner", "verify", "--verbose", "--print-certs", apk)
    for scheme in ("v2", "v3"):
        require(f"Verified using {scheme} scheme (APK Signature Scheme {scheme}): true" in report,
                f"Missing or invalid {scheme} signature")
    require("Number of signers: 1" in report, "Expected one signer")
    # Check Android 8 (v2), Android 9 (v3), the old rotation boundary and the target.
    for sdk in (26, 28, 32, 33, 37):
        check = run("apksigner", "verify", "--min-sdk-version", str(sdk),
                    "--max-sdk-version", str(sdk), "--print-certs", apk)
        require(re.findall(r"certificate SHA-256 digest: (\w+)", check) == [RELEASE],
                f"Unexpected signing certificate for API {sdk}")


def check_sources(source, version):
    require(source.name == f"Lines-I-Keep-{version}-source.zip", "Unexpected source archive name")
    paths = run("git", "-C", str(ROOT), "ls-files", "-z").split("\0")
    tracked = {f"lines-i-keep/{name}": ROOT / name for name in paths if name}
    require("lines-i-keep/LICENSE" in tracked, "Check the release from the public Git checkout")
    with ZipFile(source) as archive:
        files = [entry for entry in archive.infolist() if not entry.is_dir()]
        require(len(files) == len(tracked) and {e.filename for e in files} == tracked.keys(),
                "Source archive must contain exactly the tracked files from this release")
        for entry in files:
            path = tracked[entry.filename]
            require(entry.file_size == path.stat().st_size and archive.read(entry) == path.read_bytes(),
                    f"Source mismatch for {entry.filename}")
    print(f"Verified all {len(tracked)} files in {source.name}")


def verify(apk, tag, source=None):
    gradle = (ROOT / "app/build.gradle").read_text()
    version = re.search(r"versionName '([\d.]+)'", gradle)[1]
    code = re.search(r"versionCode (\d+)", gradle)[1]
    if tag:
        require(tag == f"v{version}", "Tag does not match the Android version")
    require(apk.name == f"Lines-I-Keep-{version}.apk", "Unexpected release filename")
    if source is not None:
        check_sources(source, version)
    info = run("aapt", "dump", "badging", apk)
    require(f"package: name='app.linesikeep.android' versionCode='{code}' versionName='{version}'" in info,
            "Package name or version mismatch")
    for label in ("application-label", "application-label-de"):
        require(f"{label}:'Lines I Keep'" in info.splitlines(), f"Unexpected label for {label}")
    require("launchable-activity: name='app.linesikeep.android.MainActivity'" in info,
            "Unexpected launcher activity")
    require("application-debuggable" not in info and "application-testOnly" not in info,
            "This is a test or debuggable build")
    require("sdkVersion:'26'" in info, "Review changes to the minimum supported Android version")
    require("targetSdkVersion:'37'" in info, "Expected Android 17 as the target platform")
    require("uses-permission: name='android.permission.ACCESS_LOCAL_NETWORK'" in info,
            "Missing local network permission")
    run("zipalign", "-c", "-P", "16", "4", apk)
    check_signatures(apk)
    check_distribution.verify(apk)
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    checksum = apk.with_suffix(".apk.sha256")
    require(checksum.read_text().strip() == f"{digest}  {apk.name}", "SHA-256 mismatch")
    print(f"Verified {apk.name} ({code}) with the Lines I Keep certificate. SHA-256 {digest}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--tag")
    parser.add_argument("--source", type=Path, help="Compare the source ZIP with the checked-out release")
    args = parser.parse_args()
    verify(args.apk, args.tag, args.source)
