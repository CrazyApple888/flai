# Agent skills, plugins, and marketplace

This repository includes two agent plugins, each with one skill shared by Codex and Claude Code:

| Plugin | Skill | Purpose |
|--------|-------|---------|
| `flai-cli` | `flai-cli` | Run existing pipelines from the terminal, supply typed inputs, capture outputs, and diagnose failures |
| `flai-mcp` | `flai-mcp` | Discover, build, edit, validate, save, and run pipelines using the bundled MCP connection |

## Get the bundled marketplace

Download `flai-marketplace.zip` from [GitHub Releases](https://github.com/CrazyApple888/flai/releases)
or build it locally with `./gradlew buildAgentMarketplace`. The build writes
`build/agent-plugins/flai-marketplace.zip`. Unzip it into a permanent location, keeping the
hidden catalog directories intact. For example, from the directory containing the ZIP, run

```bash
unzip flai-marketplace.zip -d "$HOME"
```

The commands below assume the extracted directory is `$HOME/flai-marketplace`. Both plugins
include their own executable JAR. The launchers require Bash and Java 21 or newer. They use
`JAVA_HOME/bin/java` when configured and otherwise use `java` on PATH. Neither launcher
downloads dependencies or builds code at startup.

For MCP, set the target project in the environment that starts your agent application.

```bash
export FLAI_PROJECT_ROOT="/absolute/path/to/your-project"
```

The server manages this project's `.flai/` directory. The explicit path keeps the project
separate from the agent's plugin cache. The CLI plugin only needs the pipeline path at run time.

## Install in Codex

Register the marketplace, then install either or both plugins.

```bash
codex plugin marketplace add "$HOME/flai-marketplace"
codex plugin add flai-cli@flai
codex plugin add flai-mcp@flai
codex plugin list --marketplace flai --json
```

In the desktop app, open the plugin browser and choose the repository's `flai` marketplace.
Start a new chat after installation so its skills and MCP server are loaded. Invoke `$flai-cli:flai-cli`
or `$flai-mcp:flai-mcp`, or describe the corresponding task for normal skill discovery.

The MCP plugin's `.mcp.codex.json` sets a plugin-relative `cwd` and launches its packaged script
without relying on Claude-specific path interpolation. It explicitly forwards `FLAI_MCP_JAR`,
`FLAI_PROJECT_ROOT`, `JAVA_HOME`, and these conventional credential variables:

- `FLAI_CREDENTIAL_MODEL_API` for `credentialId: model-api`
- `FLAI_CREDENTIAL_OPENAI_KEY` for `credentialId: openai-key`
- `FLAI_CREDENTIAL_ANTHROPIC_KEY` for `credentialId: anthropic-key`

For pipelines using another credential ID, add its environment-variable **name** to `env_vars`
in the source package's `.mcp.codex.json` and reinstall the plugin. Keep the secret value in the
host environment; do not put credentials into manifests or commit them. Preserve existing pipeline
credential IDs when editing a pipeline.

## Install in Claude Code

```bash
claude plugin marketplace add "$HOME/flai-marketplace"
claude plugin install flai-cli@flai
claude plugin install flai-mcp@flai
```

Start a new session with the required environment configured. Invoke `/flai-cli:flai-cli`
or `/flai-mcp:flai-mcp`. Skills are also available through normal discovery.
The MCP configuration uses `${CLAUDE_PLUGIN_ROOT}` to locate the same packaged launcher.
The server inherits the host environment, including the credentials required by your pipelines.

## Source checkouts and runtime overrides

The repository catalogs point to source packages. Installing from a Git checkout directly
requires an external JAR for each installed plugin. For a bundled installation, register the
extracted release directory instead. To test a local build, set either override to an absolute
file path before starting the host. A nonempty override takes precedence over the bundled JAR.
An invalid override stops the launcher with a message on stderr.

```bash
# From the flai source checkout, substitute the actual version in each filename.
./gradlew :cli:fatJar buildMcp
export FLAI_CLI_JAR="$PWD/cli/build/libs/flai-cli-<version>.jar"
export FLAI_MCP_JAR="$PWD/mcp/build/libs/flai-mcp-<version>.jar"
```

Unset the overrides to return to the bundled versions. For development, Claude Code also
accepts `claude --plugin-dir /absolute/path/to/flai/plugins/flai-mcp` or the corresponding CLI path.

## Using the skills

The CLI skill calls `scripts/run-cli.sh` in the installed plugin. It preserves the CLI's distinction
between string `--input` values and typed `--inputs-json` values. It interprets the real exit status
and keeps stdout results separate from stderr diagnostics. See [CLI reference](cli.md).

The MCP skill uses the connected server's tools. It guides graph edits through immutable drafts,
validates before saving, uses the loaded file revision when replacing an existing pipeline,
and interprets execution progress, failures, timeout, and cancellation. If the connection is
unavailable, configure the plugin and restart the host rather than starting an unattached stdio
server in a shell. See [MCP reference](mcp.md).

The CLI plugin has no MCP connection. Installing both provides both workflows without starting
duplicate MCP servers. Only the MCP plugin starts a server.

## Build and validate the release

`buildAgentMarketplace` builds both fat JARs, places each in the corresponding plugin's
`lib/` directory, and stamps both hosts' plugin manifests with the Gradle project version.
The ZIP contains the Codex catalog at `.agents/plugins/marketplace.json` and the Claude Code
catalog at `.claude-plugin/marketplace.json`. Both reference the same packages under `plugins/`.
Each includes host manifests, a launcher, and one shared skill. CI publishes the ZIP as a
build artifact and attaches it to draft and published releases.

```bash
./gradlew buildAgentMarketplace
python3 -B -m unittest discover -s tests/plugins -v
```

The tests extract the archive to a temporary directory, check both catalogs, run a typed CLI
pipeline, and exercise both hosts' MCP launch configurations with no JAR overrides. They also
cover missing configuration and developer overrides. They use local echo pipelines without
calling paid LLM endpoints.

Packaging follows the [Codex plugin guide](https://developers.openai.com/plugins/build/plugins)
and the [Claude Code manifest reference](https://code.claude.com/docs/en/plugins/manifest-reference).
