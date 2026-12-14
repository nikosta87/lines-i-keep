"""Verify the bundled notices and rebuild the exact Public Suffix List delivered by OkHttp."""

import argparse
import hashlib
import re
from pathlib import Path
import struct
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets/licenses"
PSL = ROOT / "docs/licenses/public_suffix_list.dat"
REQUIRED = {
    "NOTICE", "GPL-3.0", "Apache-2.0", "Components", "inter_OFL", "newsreader_OFL", "lucide", "Tailwind-MIT",
    "Kotlin-Boost", "Kotlin-ThreeTenBP", "MPL-2.0", "OkHttp-PSL", "Protobuf-33.6", "Unicode-3.0",
    "ZXing-Barcode4J",
}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def compiled_suffix_list(source):
    def block(lines):
        rules = b"".join(rule + b"\n" for rule in sorted(set(lines)))
        return struct.pack(">I", len(rules)) + rules

    entries = [r for r in source.splitlines() if r.strip() and not r.startswith(b"//")]
    return block(r for r in entries if not r.startswith(b"!")) + block(r[1:] for r in entries if r.startswith(b"!"))


def verify(apk):
    for name, copy in (("LICENSE", "GPL-3.0"), ("NOTICE", "NOTICE")):
        require((ROOT / name).read_bytes() == (ASSETS / (copy + ".txt")).read_bytes(), f"Stale {name} copy")
    for filename, digest in (
        ("GPL-3.0.txt", "3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986"),
        ("Apache-2.0.txt", "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30"),
        ("ZXing-Barcode4J.txt", "51771c45e75552741f1d781a1663b5f144daaf2d4e0e052e4afc091b3c6a58cd"),
    ):
        require(hashlib.sha256((ASSETS / filename).read_bytes()).hexdigest() == digest, f"Unexpected {filename}")
    require("SPDX-License-Identifier: GPL-3.0-only" in (ROOT / "NOTICE").read_text(), "Missing project license")
    coordinates = (ASSETS / "Components.txt").read_text().split("Resolved release classpath")[-1].strip().splitlines()
    inventory = (ROOT / "docs/licenses/runtime-sources.md").read_text()
    linked = re.findall(r"^\| \[([^\]]+)\]\(https://[^ )]+-sources\.jar\).*? `[a-f0-9]{64}` \|$", inventory, re.M)
    require(coordinates and linked == coordinates, "Review runtime source URLs and checksums for the release classpath")
    source = PSL.read_bytes()
    require(hashlib.sha256(source).hexdigest() == "986879fc41f0a5cc65f5e7d88fa68f6f0d9c366bb620418b8b8045f61a134077", "Review the pinned Public Suffix List source")
    with ZipFile(apk) as archive:
        actual = {name for name in archive.namelist() if name.startswith("assets/licenses/")}
        require(actual == {"assets/licenses/" + stem + ".txt" for stem in REQUIRED}, "Check the APK license inventory")
        for entry in actual:
            text = archive.read(entry)
            require(text.strip() and text == (ASSETS / Path(entry).name).read_bytes(), f"Invalid {entry}")
        require(archive.read("assets/PublicSuffixDatabase.list") == compiled_suffix_list(source),
                "Provide the matching list source and update the MPL source notice")
        require("assets/demo_coffee.jpg" not in archive.namelist(), "Test image in app")
    print(f"Verified {len(actual)} bundled notices and matching Public Suffix List source in {apk.name}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    verify(parser.parse_args().apk)
