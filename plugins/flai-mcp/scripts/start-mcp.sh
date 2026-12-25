#!/usr/bin/env bash
set -euo pipefail

plugin_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
if [[ -z "${FLAI_PROJECT_ROOT:-}" || "${FLAI_PROJECT_ROOT}" != /* || ! -d "${FLAI_PROJECT_ROOT}" ]]
then
    printf '%s\n' 'Set FLAI_PROJECT_ROOT to the absolute path of the project containing .flai pipelines.' >&2
    exit 2
fi

server_jar="${FLAI_MCP_JAR:-}"
if [[ -n "$server_jar" ]]
then
    if [[ "$server_jar" != /* || ! -f "$server_jar" ]]
    then
        echo 'Set FLAI_MCP_JAR to an absolute JAR path.' >&2
        exit 2
    fi
elif [[ -f "$plugin_root/lib/flai-mcp.jar" ]]
then
    server_jar="$plugin_root/lib/flai-mcp.jar"
else
    server_jar="$(bash "$plugin_root/scripts/download-runtime.sh" flai-mcp)"
fi

if [[ -n "${JAVA_HOME:-}" ]]
then
    java_command="${JAVA_HOME}/bin/java"
else
    java_command="java"
fi

exec "${java_command}" -jar "${server_jar}" --project "${FLAI_PROJECT_ROOT}"
