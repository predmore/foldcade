#!/usr/bin/env bash
# README's "Install Foldcade" section must send players to the latest release.
# A link pinned to one Foldcade tag goes stale on the next release.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
section="$(awk '/^## /{on=($0=="## Install Foldcade")} on' "$root/README.md")"

if [ -z "$section" ]; then
  echo "README.md has no '## Install Foldcade' section" >&2
  exit 1
fi
if ! grep -q 'https://github.com/predmore/foldcade/releases/latest' <<<"$section"; then
  echo "README.md Install Foldcade must link https://github.com/predmore/foldcade/releases/latest" >&2
  exit 1
fi
if pinned="$(grep -nE 'predmore/foldcade/releases/(tag|download)/' <<<"$section")"; then
  echo "README.md Install Foldcade links a specific Foldcade release; use /releases/latest:" >&2
  echo "$pinned" >&2
  exit 1
fi
