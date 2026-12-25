---
name: flai-cli
description: "Run and troubleshoot flai YAML pipelines from the terminal using flai-cli. Use for local or CI execution, input handling, output capture, and exit-code diagnosis when the user wants the CLI."
---

# flai CLI

Use the standalone flai CLI to execute an existing pipeline. This skill works in Codex and Claude Code.

## Locate the runtime and pipeline

- Use Java 21+ and Bash. Resolve `../../scripts/run-cli.sh` relative to the installed directory containing this SKILL.md. Use its absolute path below and keep the target project as the working directory.
- For a user-specified JAR, set `FLAI_CLI_JAR` to its absolute path for this invocation. Otherwise the launcher uses the bundled JAR or a verified local cache. Git installs download the matching release on first use with `curl` and verify it using `sha256sum` or `shasum`. If the release is unavailable, suggest the bundled marketplace ZIP or a local override.
- Pipeline files usually live in the target project's `.flai/` directory. Supported suffixes: `.flai.yaml`, `.flai.yml`, `.flai`, `.yaml`, `.yml`. Identify the requested file before running; inspect its input schema, gates, and final output mappings to determine what it needs and does.

## Run

```bash
bash "/absolute/path/to/flai-cli/scripts/run-cli.sh" run .flai/review.flai.yaml --input file=src/Main.kt --format json
```

Available options after `run <pipeline-file>`:

| Option | Meaning |
|--------|---------|
| `--input key=value` | Repeatable string input; overrides the same key in `--inputs-json` |
| `--inputs-json <file>` | A JSON object with typed numbers, booleans, objects, and arrays |
| `--workdir <directory>` | Base directory for shell/file gates and tools |
| `--format text\|json` | Final outputs on stdout; default is `text` |
| `--quiet` | Suppress normal event logs on stderr; errors remain visible |

Use `--inputs-json` when input types matter; `--input count=3` supplies a string. Keep temporary input files out of source control and avoid including secrets in command arguments.

The default working directory is the pipeline file's parent, or the project root when that parent is named `.flai`. Pass an explicit `--workdir` when executing a pipeline from another location.

## Credentials and tool availability

- `endpoint.credentialId: openai-key` resolves from `FLAI_CREDENTIAL_OPENAI_KEY`: uppercase the ID and replace non-alphanumeric characters with `_`. Use the environment already configured by the user; never print secret values.
- `endpoint.apiKeyVar` reads a key from a pipeline context variable. IntelliJ PasswordSafe is unavailable in the CLI.
- Standalone tool/LLM gates can use `ide.readFile` and `ide.runCommand`. PSI symbol search is IDE-only. Preserve the pipeline's LLM tool allowlist when configuring inputs.
- Running a pipeline can execute its shell commands, write files, and call paid LLM endpoints. Keep execution within the user's requested pipeline/task; do not rerun successful or potentially non-idempotent steps just to obtain a cleaner log.

## Interpret the result

- stdout contains only final output-gate values (`key = value` text, or one JSON object). Parse `--format json` output when feeding another tool.
- stderr contains execution events and errors. Capture it separately when diagnosing failures; `--quiet` does not hide errors.
- Exit `0` means completed; `1` means load, validation, or execution failure; `2` means invalid command arguments. Fix the reported cause before retrying; do not automatically retry failed shell or LLM operations.
- An empty outputs object can be valid: the output gate must explicitly map context variables to expose them.

Report the pipeline file, exit status, and requested outputs. If execution fails, summarize the relevant stderr error without exposing credentials. Never claim the pipeline succeeded merely because the Java process started.
