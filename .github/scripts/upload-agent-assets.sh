#!/usr/bin/env bash
# Git installations resolve both JARs by the exact plugin version, even on plugin-only releases.
set -euo pipefail

version="$1"
shift
if [[ ! "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
then
    echo "Expected a flai release tag, got $version" >&2
    exit 1
fi

assets=(build/agent-plugins/flai-marketplace.zip)
if command -v sha256sum >/dev/null
then
    checksum_command=(sha256sum)
else
    checksum_command=(shasum -a 256)
fi
for module in cli mcp
do
    runtime="$module/build/libs/flai-$module-$version.jar"
    "${checksum_command[@]}" < "$runtime" | cut -d ' ' -f 1 > "$runtime.sha256"
    assets+=("$runtime" "$runtime.sha256")
done
gh release upload "$version" "${assets[@]}" "$@"
