#!/usr/bin/env bash
# Each host installs plugins in isolation. Edit the CLI copy and run ./gradlew syncAgentPlugins.
set -euo pipefail
umask 077

plugin_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
plugin_name="$1"
if [[ "$plugin_name" != flai-cli && "$plugin_name" != flai-mcp ]]
then
    echo 'Unknown flai runtime.' >&2
    exit 2
fi
manifest="$plugin_root/.claude-plugin/plugin.json"
if [[ ! -f "$manifest" ]]
then
    manifest="$plugin_root/.codex-plugin/plugin.json"
fi
version="$(sed -nE 's/^[[:space:]]*"version":[[:space:]]*"([^"]+)",?$/\1/p' "$manifest")"
if [[ ! "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
then
    echo "Missing or invalid $plugin_name release version." >&2
    exit 2
fi

cache_directory="${XDG_CACHE_HOME:-$HOME/.cache}/flai/$version"
if [[ "$cache_directory" != /* ]]
then
    echo "The flai cache requires an absolute XDG_CACHE_HOME or HOME." >&2
    exit 2
fi
filename="$plugin_name-$version.jar"
destination="$cache_directory/$filename"
release="https://github.com/CrazyApple888/flai/releases/download/$version"

if command -v sha256sum >/dev/null
then
    checksum_command=(sha256sum)
elif command -v shasum >/dev/null
then
    checksum_command=(shasum -a 256)
else
    echo 'Install sha256sum or shasum to verify the flai runtime.' >&2
    exit 2
fi

verify_runtime() {
    local expected actual
    [[ -s "$1" && -f "$1.sha256" ]] || return 1
    expected="$(<"$1.sha256")"
    [[ "$expected" =~ ^[a-f0-9]{64}$ ]] || return 1
    actual="$("${checksum_command[@]}" < "$1")" || return 1
    [[ "${actual%% *}" == "$expected" ]]
}

download_asset() {
    if ! curl -q --fail --silent --show-error --location --proto '=https' --proto-redir '=https' \
        --connect-timeout 10 --max-time 40 --output "$temporary/$1" "$release/$1"
    then
        echo "Cannot download $release/$1. Check the release or use the bundled flai-marketplace.zip." >&2
        exit 2
    fi
}

cleanup_download() {
    rm -f "$temporary/$filename" "$temporary/$filename.sha256"
    rmdir "$temporary"
}

if ! verify_runtime "$destination"
then
    mkdir -p "$cache_directory"
    temporary="$(mktemp -d "$cache_directory/.download.XXXXXXXX")"
    trap cleanup_download EXIT
    download_asset "$filename.sha256"
    download_asset "$filename"
    if ! verify_runtime "$temporary/$filename"
    then
        echo "SHA-256 verification failed for $filename. Refusing to run it." >&2
        exit 2
    fi
    mv -f "$temporary/$filename.sha256" "$destination.sha256"
    mv -f "$temporary/$filename" "$destination"
fi
printf '%s\n' "$destination"
