"""Convert the pinned Lucide source archive to Android vectors using the Python standard library."""

import base64
import hashlib
import io
from pathlib import Path
import re
import sys
import tarfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main"
VERSION = "0.577.0"
INTEGRITY = "hx39J5Tq4JWF2ALY+5YRg+SxQLpeAmLJDXNcqiBJH/UuVwp43it9fyki/onZO7AVFgG5ZbB+fWwZR9mwGHE2XQ=="
EDITOR = {
    "bullets": "list", "checklist": "list-checks", "indent": "list-indent-increase",
    "outdent": "list-indent-decrease", "numbered": "list-ordered", "link": "link",
    "unlink": "unlink", "quote": "quote", "undo": "undo-2", "redo": "redo-2",
}


def path_data(node):
    tag = node.tag.split("}")[-1]
    if tag == "path":
        return node.attrib["d"]
    if tag == "line":
        return "M{x1} {y1}L{x2} {y2}".format(**node.attrib)
    if tag == "circle":
        x, y, r = (float(node.attrib[k]) for k in ("cx", "cy", "r"))
        return f"M{x-r:g} {y:g}a{r:g} {r:g} 0 1 0 {2*r:g} 0a{r:g} {r:g} 0 1 0 {-2*r:g} 0Z"
    if tag == "rect":
        x, y, w, h, r = (float(node.attrib[k]) for k in ("x", "y", "width", "height", "rx"))
        arc = f"a{r:g} {r:g} 0 0 1"
        return (f"M{x+r:g} {y:g}H{x+w-r:g}{arc} {r:g} {r:g}V{y+h-r:g}{arc} {-r:g} {r:g}"
                f"H{x+r:g}{arc} {-r:g} {-r:g}V{y+r:g}{arc} {r:g} {-r:g}Z")
    raise ValueError(f"Unknown primitive {tag}")


def convert(name, svg):
    root = ET.fromstring(svg)
    if root.attrib["viewBox"] != "0 0 24 24" or root.attrib["stroke-width"] != "2":
        raise ValueError(name)
    lines = [
        f"<!-- Converted from lucide-static {VERSION} icons/{name}.svg. See assets/licenses/lucide.txt. -->",
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        '    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">',
    ]
    for node in root:
        fill = "#FF000000" if node.get("fill") == "currentColor" else "#00000000"
        lines.extend([
            f'    <path android:pathData="{path_data(node)}" android:fillColor="{fill}"',
            '        android:strokeColor="#FF000000" android:strokeWidth="2"',
            '        android:strokeLineCap="round" android:strokeLineJoin="round" />',
        ])
    return "\n".join(lines + ["</vector>", ""])


def main(archive):
    data = Path(archive).read_bytes()
    if base64.b64encode(hashlib.sha512(data).digest()).decode() != INTEGRITY:
        sys.exit("Unexpected Lucide archive. Review the release and its license first.")
    catalog = (MAIN / "java/app/linesikeep/android/JournalIconCatalog.kt").read_text()
    icons = {dest: key for key, dest in re.findall(r'\("([a-z-]+)", .*?R.drawable.(ic_journal_\w+)\)', catalog)}
    if len(icons) != 42:
        sys.exit("Review journal icon mappings")
    icons.update({"ic_editor_" + key: name for key, name in EDITOR.items()})
    icons.update(ic_media_play="play", ic_search_mic="mic")
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as source:
        for dest, name in icons.items():
            svg = source.extractfile(f"package/icons/{name}.svg").read()
            (MAIN / "res/drawable" / (dest + ".xml")).write_text(convert(name, svg))
        (MAIN / "assets/licenses/lucide.txt").write_bytes(source.extractfile("package/LICENSE").read())
    print(f"Converted {len(icons)} icons from Lucide {VERSION}")


if __name__ == "__main__":
    main(sys.argv[1])
