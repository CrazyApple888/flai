# flai CLI

Run an existing flai YAML pipeline from Codex or Claude Code. The release plugin includes the CLI JAR. Install Java 21 or newer and Bash, then ask the agent to run a pipeline and report its outputs. Use `$flai-cli:flai-cli` in Codex or `/flai-cli:flai-cli` in Claude Code.

The launcher uses `lib/flai-cli.jar` unless you set `FLAI_CLI_JAR` to an absolute path. Run only trusted pipelines. They can execute shell commands and call external services.
