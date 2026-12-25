# flai MCP

Build, edit, validate, save, and run flai pipelines from Codex or Claude Code. Install Java 21 or newer and Bash. Set `FLAI_PROJECT_ROOT` to your project's absolute path before starting the host. Invoke `$flai-mcp:flai-mcp` in Codex or `/flai-mcp:flai-mcp` in Claude Code.

Git installs download the matching JAR from GitHub Releases on first use and cache it after SHA-256 verification. Install `curl` and either `sha256sum` or `shasum`. The offline marketplace ZIP includes `lib/flai-mcp.jar`. Set `FLAI_MCP_JAR` to an absolute path to override either source.

Run only trusted pipelines. They can execute shell commands and call external services.
