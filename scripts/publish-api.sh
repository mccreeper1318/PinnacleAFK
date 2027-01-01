#!/usr/bin/env bash
# Upload only missing files. A retry must never replace a previously published API.
set -euo pipefail
tag="${1:?release tag required}"
api="${2:?verified API JAR required}"
dir="$(mktemp -d)"
trap 'rm -rf "$dir"' EXIT
(cd "$(dirname "$api")" && sha256sum -c "$(basename "$api").sha256")
assets="$(gh release view "$tag" --json assets --jq '.assets[].name')"
missing=()
for file in "$api" "$api.sha256"; do
    name="$(basename "$file")"
    if grep -Fxq "$name" <<< "$assets"; then
        gh release download "$tag" --pattern "$name" --dir "$dir"
        cmp "$file" "$dir/$name" || { echo "Refusing to overwrite $name" >&2; exit 1; }
    else
        missing+=("$file")
    fi
done
if (( ${#missing[@]} )); then
    gh release upload "$tag" "${missing[@]}"
fi
