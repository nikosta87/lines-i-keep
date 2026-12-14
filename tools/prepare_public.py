"""Assemble a reviewable source tree without copying private history or build outputs."""

from pathlib import Path
import re
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
ROOT_FILES = {
    ".gitignore", "AGENTS.md", "README.md", "ROADMAP.md", "SECURITY.md",
    "gradlew", "gradlew.bat", "gradle.properties", "build.gradle", "settings.gradle",
    "app/build.gradle", "app/src/main/res/resources.properties", "LICENSE", "LICENSE.md", "NOTICE", "CONTRIBUTING.md",
    "docs/licenses/public_suffix_list.dat", "docs/licenses/Gradle-NOTICE.txt", "docs/licenses/JCIP.txt",
    "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties",
}
SOURCE_TYPES = {
    ".codex/agents/": {".toml"},
    ".github/": {".yml", ".yaml", ".md"},
    "app/src/": {".kt", ".xml", ".png", ".webp", ".ttf", ".jpg", ".txt"},
    "docs/": {".md", ".png", ".svg"},
    "tools/": {".py", ".sh"},
}


def allowed(name, version):
    if name.startswith("docs/releases/"):
        return name in {"docs/releases/signing.md", "docs/releases/maintenance.md", f"docs/releases/{version}.md"}
    return name in ROOT_FILES or any(
        name.startswith(prefix) and Path(name).suffix in extensions
        for prefix, extensions in SOURCE_TYPES.items()
    )


def main():
    if len(sys.argv) != 2 or not re.fullmatch(r"[a-zA-Z0-9_-]+", sys.argv[1]):
        sys.exit("Supply a new staging directory name under build/public")
    target = ROOT / "build" / "public" / sys.argv[1]
    if target.resolve() != target or target.exists():
        sys.exit("Use a new directory without symbolic links")
    version = re.search(r"versionName '([0-9.]+)'", (ROOT / "app/build.gradle").read_text())[1]
    files = subprocess.check_output(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"], cwd=ROOT,
    ).decode().split("\0")
    removed = subprocess.check_output(["git", "ls-files", "-z", "--deleted"], cwd=ROOT).decode().split("\0")
    selected = []
    for name in sorted(set(files) - set(removed) - {""}):
        src = ROOT / name
        if not allowed(name, version):
            if not name.startswith("docs/releases/"):
                sys.exit(f"Review this file before adding it to the allowlist: {name}")
            continue
        if src.resolve() != src or not src.is_file() or src.stat().st_size > 5_000_000:
            sys.exit(f"Unexpected source path or size: {name}")
        selected.append(name)
    for required in ("LICENSE", "NOTICE", "docs/licenses/README.md", "docs/licenses/runtime-sources.md", "docs/licenses/public_suffix_list.dat"):
        if required not in selected:
            sys.exit(f"Missing publication file: {required}")
    target.mkdir(parents=True)
    for name in selected:
        dst = target / name
        dst.parent.mkdir(exist_ok=True, parents=True)
        shutil.copyfile(ROOT / name, dst)
        dst.chmod(0o755 if (ROOT / name).stat().st_mode & 0o111 else 0o644)
    roadmap = target / "ROADMAP.md"
    current = roadmap.read_text().split("<!-- private-release-history -->")[0].rstrip()
    roadmap.write_text(current + "\n")
    print(f"Prepared {len(selected)} files in {target}. Review before creating a new repository.")


if __name__ == "__main__":
    main()
