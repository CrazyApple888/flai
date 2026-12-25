# flai CLI

Run an existing flai YAML pipeline from Codex or Claude Code. Install Java 21 or newer and Bash, then ask the agent to run a pipeline and report its outputs. Use `$flai-cli:flai-cli` in Codex or `/flai-cli:flai-cli` in Claude Code.

Git installs download the matching JAR from GitHub Releases on first use and cache it after SHA-256 verification. Install `curl` and either `sha256sum` or `shasum`. The offline marketplace ZIP includes `lib/flai-cli.jar`. Set `FLAI_CLI_JAR` to an absolute path to override either source.

Run only trusted pipelines. They can execute shell commands and call external services.
