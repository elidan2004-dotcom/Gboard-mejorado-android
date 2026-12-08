"""Package the two DEX changes before alignment and signing."""
import re
import sys
import zipfile
from pathlib import Path


def repack(baseline, main_dex, bridge_dex, output):
    with zipfile.ZipFile(baseline) as source, zipfile.ZipFile(output, "w") as target:
        dex_names = [m for name in source.namelist()
                     if (m := re.fullmatch(r"classes(\d*)\.dex", name))]
        next_index = max(int(match[1] or "1") for match in dex_names) + 1
        for entry in source.infolist():
            if entry.filename.upper().startswith("META-INF/") and (
                entry.filename.upper().endswith((".SF", ".RSA", ".DSA", ".EC"))
                or entry.filename.upper() == "META-INF/MANIFEST.MF"
            ):
                continue
            data = main_dex.read_bytes() if entry.filename == "classes.dex" else source.read(entry)
            entry.extra = b""
            target.writestr(entry, data)
        bridge = zipfile.ZipInfo(f"classes{next_index}.dex")
        bridge.compress_type = zipfile.ZIP_DEFLATED
        target.writestr(bridge, bridge_dex.read_bytes())


if __name__ == "__main__":
    repack(*map(Path, sys.argv[1:]))
