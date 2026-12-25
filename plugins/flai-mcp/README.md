# flai MCP

Build, edit, validate, save, and run flai pipelines from Codex or Claude Code. Install Java 21 or newer and Bash. Set `FLAI_PROJECT_ROOT` to your project's absolute path before starting the host. Invoke `$flai-mcp:flai-mcp` in Codex or `/flai-mcp:flai-mcp` in Claude Code.

The release plugin starts the bundled `lib/flai-mcp.jar` over stdio. Set `FLAI_MCP_JAR` only to override it with an absolute path. Run only trusted pipelines. They can execute shell commands and call external services.
