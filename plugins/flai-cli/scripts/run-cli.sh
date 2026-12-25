#!/usr/bin/env bash
set -euo pipefail

plugin_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cli_jar="${FLAI_CLI_JAR:-${plugin_root}/lib/flai-cli.jar}"

if [[ "${cli_jar}" != /* || ! -f "${cli_jar}" ]]
then
    printf '%s\n' 'Cannot find the CLI JAR. Install the bundled marketplace or set FLAI_CLI_JAR to an absolute JAR path.' >&2
    exit 2
fi

if [[ -n "${JAVA_HOME:-}" ]]
then
    java_command="${JAVA_HOME}/bin/java"
else
    java_command="java"
fi

exec "${java_command}" -jar "${cli_jar}" "$@"
