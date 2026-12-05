#!/usr/bin/env bash
set -euo pipefail
project="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
destination="$project/.local/offline-ai"
mkdir -p -- "$destination"

download() (
    local name="$1" url="$2" sha="${3:-}" target tmp
    target="$destination/$name"
    if [[ -s "$target" ]] && { [[ -z "$sha" ]] || printf '%s  %s\n' "$sha" "$target" | sha256sum --check --status; }; then
        exit 0
    fi
    tmp="$(mktemp "$destination/.download.XXXXXXXX")"
    trap 'rm -f -- "$tmp"' EXIT
    curl --fail --location --retry 2 --max-time 900 --silent --show-error --output "$tmp" "$url"
    [[ -s "$tmp" ]]
    if [[ -n "$sha" ]]; then
        printf '%s  %s\n' "$sha" "$tmp" | sha256sum --check --status || { echo "Checksum mismatch for $name" >&2; exit 1; }
    fi
    mv -- "$tmp" "$target"
)

download 'llama.cpp-b12800.tar.gz' 'https://codeload.github.com/ggml-org/llama.cpp/tar.gz/refs/tags/b12800' '8fcf468223fd7137886cdc2775ec3187e2c85f5279c9dedc14fc41f8a0acbfe3'

if [[ ! -f "$destination/llama.cpp-b12800/include/llama.h" || ! -f "$destination/llama.cpp-b12800/LICENSE" ]]; then
    tar -xzf "$destination/llama.cpp-b12800.tar.gz" -C "$destination"
fi
printf '%s\n' 'EcoSense offline AI inputs are ready.'
