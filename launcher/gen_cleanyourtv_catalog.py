#!/usr/bin/env python3
"""Generate launcher/app/src/main/assets/cleanyourtv_profiles.tsv from examples/*/tv.json and debloat.txt.

Keeps the launcher's on-TV CleanYourTV cleanup catalog synchronized with all tested TV profiles in
examples/ while excluding core Android / TV middleware packages that must never be disabled.
"""
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent.parent
EXAMPLES = ROOT / "examples"
OUTPUT = Path(__file__).resolve().parent / "app" / "src" / "main" / "assets" / "cleanyourtv_profiles.tsv"

PACKAGE_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$")
# Same core blocklist as tools/disable.sh and tools/recovery.py.
CORE_RE = re.compile(
    r"^(android|android\.ext\.(services|shared)|com\.android\.systemui|com\.android\.shell|"
    r"com\.android\.phone|com\.android\.settings|com\.android\.tv\.settings|"
    r"com\.(google\.)?android\.(permissioncontroller|packageinstaller|ext\.services|ext\.shared|modulemetadata)|"
    r"com\.google\.android\.overlay\.modules.*|com\.android\.providers\..*|"
    r"com\.cltv\.mal|com\.mediatek\.(tis|tv\.service|tv\.agent))$"
)
CORE_OK = re.compile(r"^com\.android\.providers\.(calendar|contacts|userdictionary|blockednumber)$")
ALWAYS_PROTECTED = {
    "com.google.android.gms",
    "com.android.vending",
    "com.gathin.tvhome",
}


def clean_text(value: str) -> str:
    return re.sub(r"[\t\r\n]+", " ", value or "").strip()


def is_protected(pkg: str) -> bool:
    if not PACKAGE_RE.fullmatch(pkg):
        return True
    if pkg in ALWAYS_PROTECTED:
        return True
    return bool(CORE_RE.match(pkg) and not CORE_OK.match(pkg))


def pick_better_note(existing: str, candidate: str) -> str:
    if not candidate:
        return existing
    trimmed = candidate[:96].strip()
    if not existing:
        return trimmed
    # Prefer concise, readable descriptions over very short fragments or long prose.
    if len(existing) < 12 and len(trimmed) >= 12:
        return trimmed
    if 12 <= len(trimmed) < len(existing):
        return trimmed
    return existing


def main() -> int:
    if not EXAMPLES.is_dir():
        print(f"examples directory not found: {EXAMPLES}", file=sys.stderr)
        return 1

    notes = {}
    all_pkgs = set()
    profiles = []

    for tv_json in sorted(EXAMPLES.glob("*/tv.json")):
        folder = tv_json.parent
        debloat = folder / "debloat.txt"
        if not debloat.is_file():
            continue
        meta = json.loads(tv_json.read_text(encoding="utf-8"))
        brand = clean_text(meta.get("brand", ""))
        tv_name = clean_text(meta.get("tv", "")) or folder.name
        os_name = clean_text(meta.get("os", ""))

        plist = []
        seen = set()
        for raw_line in debloat.read_text(encoding="utf-8-sig", errors="replace").splitlines():
            parts = raw_line.split("#", 1)
            code = parts[0].strip()
            if not code:
                continue
            pkg = code.split()[0]
            if is_protected(pkg) or pkg in seen:
                continue
            seen.add(pkg)
            plist.append(pkg)
            all_pkgs.add(pkg)
            note = clean_text(parts[1]) if len(parts) > 1 else ""
            if note:
                notes[pkg] = pick_better_note(notes.get(pkg, ""), note)

        if plist:
            profiles.append((clean_text(folder.name), brand, tv_name, os_name, plist))

    pkg_list = sorted(all_pkgs)
    pkg_idx = {pkg: idx for idx, pkg in enumerate(pkg_list)}

    lines = ["V1"]
    for pkg in pkg_list:
        lines.append(f"P\t{pkg}\t{notes.get(pkg, '')}")
    for profile_id, brand, tv_name, os_name, plist in profiles:
        indices = ",".join(str(pkg_idx[pkg]) for pkg in plist)
        lines.append(f"T\t{profile_id}\t{brand}\t{tv_name}\t{os_name}\t{indices}")

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(f"Wrote {OUTPUT}: {len(profiles)} profiles, {len(pkg_list)} unique packages, {OUTPUT.stat().st_size} bytes")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
