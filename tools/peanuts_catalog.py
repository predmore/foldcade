# SPDX-License-Identifier: MIT
"""Refresh Peanuts Native profile metadata for the release pinned in the recomp catalog."""

import json
from pathlib import Path
import re
from urllib.request import urlopen

resources = Path(__file__).resolve().parents[1] / "plugins/recomp/src/main/resources"
entries = json.loads((resources / "recomp-catalog.json").read_text(encoding="utf-8"))["entries"]
entry = next(e for e in entries if e["id"] == "peanuts-native")
tag = entry["release"]["tag"]


def source(path):
    url = f"https://raw.githubusercontent.com/igawa6/peanuts-native/{tag}/{path}"
    with urlopen(url, timeout=30) as response:
        return response.read().decode("utf-8")


games = json.loads(source("peanuts/games.json"))
if games["app_version"] != entry["android"]["versionName"]:
    raise ValueError("Catalog release and game table versions differ")
ids = set(source("peanuts/release-titles.txt").splitlines())
profiles = {g["title_id"]: (g["name"], g["readme_update"]) for g in games["games"]}
if not ids or not profiles or not profiles.keys() <= ids:
    raise ValueError("Check release-titles.txt against games.json")

rows = []
for title_id in sorted(ids):
    if not re.fullmatch(r"0100[0-9A-F]{12}", title_id):
        raise ValueError(title_id)
    # Secondary programs such as Sonic Generations ship without their own README row.
    if title_id not in profiles:
        fields = [s.split("\t") for s in source(f"dm/games/{title_id}/game.tsv").splitlines()]
        name = next(f[1] for f in fields if f[0] == "name")
        profiles[title_id] = name, ", ".join(f[2] for f in fields if f[0] == "build")
    row = (title_id, *profiles[title_id])
    if any(not field or not field.isprintable() for field in row):
        raise ValueError(row)
    rows.append("\t".join(row) + "\n")

(resources / "peanuts-titles.tsv").write_text("".join(rows), encoding="utf-8")
