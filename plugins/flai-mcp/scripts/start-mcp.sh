#!/usr/bin/env bash
set -euo pipefail

plugin_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
server_jar="${FLAI_MCP_JAR:-${plugin_root}/lib/flai-mcp.jar}"

if [[ "${server_jar}" != /* || ! -f "${server_jar}" ]]
then
    printf '%s\n' 'Cannot find the MCP JAR. Install the bundled marketplace or set FLAI_MCP_JAR to an absolute JAR path.' >&2
    exit 2
fi

if [[ -z "${FLAI_PROJECT_ROOT:-}" || "${FLAI_PROJECT_ROOT}" != /* || ! -d "${FLAI_PROJECT_ROOT}" ]]
then
    printf '%s\n' 'Set FLAI_PROJECT_ROOT to the absolute path of the project containing .flai pipelines.' >&2
    exit 2
fi

if [[ -n "${JAVA_HOME:-}" ]]
then
    java_command="${JAVA_HOME}/bin/java"
else
    java_command="java"
fi

exec "${java_command}" -jar "${server_jar}" --project "${FLAI_PROJECT_ROOT}"
