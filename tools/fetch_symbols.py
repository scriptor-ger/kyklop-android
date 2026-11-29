#!/usr/bin/env python3
"""Downloads the Material Symbols listed in tools/material_symbols.txt as vector drawables
into app/src/main/res/drawable (ic_<name>.xml and, if requested, ic_<name>_fill1.xml)."""

import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TARGET = ROOT / "app" / "src" / "main" / "res" / "drawable"
BASE = "https://raw.githubusercontent.com/google/material-design-icons/master/symbols/android"


def main() -> None:
    for line in (ROOT / "tools" / "material_symbols.txt").read_text().splitlines():
        line = line.split("#", 1)[0].split()
        if not line:
            continue
        name, options = line[0], line[1:]
        variants = ["_fill1"] if "fill-only" in options else [""] + (["_fill1"] if "fill" in options else [])
        for variant in variants:
            url = f"{BASE}/{name}/materialsymbolsoutlined/{name}{variant}_24px.xml"
            data = urllib.request.urlopen(url, timeout=30).read().decode()
            # Without AppCompat, ?attr/colorControlNormal does not exist; Compose tints the symbols itself anyway.
            data = data.replace("?attr/colorControlNormal", "?android:attr/colorControlNormal")
            (TARGET / f"ic_{name}{variant}.xml").write_text(data)
            print(f"ic_{name}{variant}.xml")


if __name__ == "__main__":
    main()
