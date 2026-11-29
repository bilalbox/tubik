#!/usr/bin/env python3
"""Generate :shared-ui string resources from :app's Android strings.

Usage: sync_shared_strings.py KEYS_FILE (one string or plurals name per line)

Compose Multiplatform has no script or UN M.49 region qualifiers, so values-b+es+419 falls back to
Spanish and values-b+en+Shaw to English. Legacy codes (in, iw) are emitted under both spellings.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from xml.sax.saxutils import escape

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "app/src/main/res"
DST = ROOT / "shared-ui/src/commonMain/composeResources"
UNSUPPORTED = {"values-b+es+419", "values-b+en+Shaw"}
ALIASES = {"values-in": "values-id", "values-iw": "values-he"}


def text_of(node):
    text = "".join(node.itertext()).strip()
    if len(text) > 1 and text[0] == text[-1] == '"':
        text = text[1:-1]
    text = re.sub(r"\\(['\"?@])", r"\1", text)
    # Compose only substitutes positional arguments.
    counter = iter(range(1, 10))
    return escape(re.sub(r"%([sd])", lambda m: f"%{next(counter)}${m.group(1)}", text))


def convert(path, keys):
    lines = []
    for node in ET.parse(path).getroot():
        name = node.get("name")
        if name not in keys:
            continue
        if node.tag == "string":
            lines.append(f'    <string name="{name}">{text_of(node)}</string>')
        elif node.tag == "plurals":
            lines.append(f'    <plurals name="{name}">')
            lines += [
                f'        <item quantity="{i.get("quantity")}">{text_of(i)}</item>' for i in node
            ]
            lines.append("    </plurals>")
    return wrap_resources(lines)


def wrap_resources(lines):
    body = "\n".join(lines)
    return f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{body}\n</resources>\n' if lines else None


def main():
    keys = set(Path(sys.argv[1]).read_text().split())
    for path in sorted(SRC.glob("values*/strings.xml")):
        folder = path.parent.name
        content = None if folder in UNSUPPORTED else convert(path, keys)
        if content is None:
            continue
        for name in {folder, ALIASES.get(folder, folder)}:
            (DST / name).mkdir(parents=True, exist_ok=True)
            (DST / name / "strings.xml").write_text(content, encoding="utf-8")


if __name__ == "__main__":
    main()
