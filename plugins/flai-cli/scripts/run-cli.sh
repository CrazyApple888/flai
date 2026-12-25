#!/usr/bin/env bash
set -euo pipefail

plugin_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cli_jar="${FLAI_CLI_JAR:-}"
if [[ -n "$cli_jar" ]]
then
    if [[ "$cli_jar" != /* || ! -f "$cli_jar" ]]
    then
        echo 'Set FLAI_CLI_JAR to an absolute JAR path.' >&2
        exit 2
    fi
elif [[ -f "$plugin_root/lib/flai-cli.jar" ]]
then
    cli_jar="$plugin_root/lib/flai-cli.jar"
else
    cli_jar="$(bash "$plugin_root/scripts/download-runtime.sh" flai-cli)"
fi

if [[ -n "${JAVA_HOME:-}" ]]
then
    java_command="${JAVA_HOME}/bin/java"
else
    java_command="java"
fi

exec "${java_command}" -jar "${cli_jar}" "$@"
