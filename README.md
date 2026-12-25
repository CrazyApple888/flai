# flai

![Build](https://github.com/CrazyApple888/flai/workflows/Build/badge.svg)
[![Version](https://img.shields.io/jetbrains/plugin/v/31958-flai.svg)](https://plugins.jetbrains.com/plugin/31958-flai)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/31958-flai.svg)](https://plugins.jetbrains.com/plugin/31958-flai)

> **Agentic pipelines for your IDE.** Wire LLMs, IDE tools, shell commands, and file I/O into reusable YAML workflows — and run them from a gutter icon.

<!-- Plugin description -->
**flai** turns IntelliJ-based IDEs into an agent runtime. Define multi-step LLM pipelines as plain YAML, drop them in <code>.flai/</code>, and run them on any file with a single click — straight from a gutter icon or a dedicated tool window. No external orchestrator, no separate app, no copy-paste between a chat window and your editor.

Each pipeline is a graph of <b>gates</b> connected by edges. Outputs of one gate flow into the next through a shared execution context, so you can chain an LLM call into a shell command into a file write without glue code.

<b>Gate types:</b>
<ul>
  <li><b>input</b> — entry point; seeds context from a typed schema (string / number / boolean / JSON).</li>
  <li><b>llm</b> — calls an LLM endpoint with a templated prompt and optional reusable skills. Anthropic and OpenAI response shapes supported out of the box.</li>
  <li><b>logic</b> — branches execution on context variables (comparison, switch, always).</li>
  <li><b>tool</b> — invokes a built-in IDE tool: file read, symbol search, run command.</li>
  <li><b>bash</b> — runs a non-interactive shell command with timeout and env overlay.</li>
  <li><b>read-file / write-file</b> — move data between disk and context.</li>
  <li><b>output</b> — terminal gate; surfaces selected results back in the IDE.</li>
</ul>

<b>Why flai:</b>
<ul>
  <li><b>Pipelines as code.</b> YAML files checked into git — reviewable in PRs, diffable, branchable.</li>
  <li><b>Native IDE integration.</b> Gutter run icon on <code>*.flai.yaml</code>, <code>*.flai.yml</code>, <code>*.flai</code>, <code>*.yaml</code>, and <code>*.yml</code> files, plus a live execution log.</li>
  <li><b>Bring your own model.</b> Endpoint and credentials configured per gate.</li>
  <li><b>Skills, not megaprompts.</b> Compose reusable instruction files (<code>.flai/skills/*.md</code>) per LLM gate.</li>
  <li><b>Secrets stay local.</b> LLM API keys resolve from a pipeline context variable (<code>apiKeyVar</code>) or from IntelliJ's <code>PasswordSafe</code> (<code>flai/&lt;credentialId&gt;</code>) — never written to YAML.</li>
</ul>

Built for engineers who want their AI workflows to live in the same repo as the code they operate on — versioned, reviewable, and runnable without leaving the IDE.

<p><b>Documentation:</b> <a href="https://github.com/CrazyApple888/flai">github.com/CrazyApple888/flai</a> — full <a href="https://github.com/CrazyApple888/flai/blob/main/docs/pipeline-yaml-spec.md">pipeline YAML specification</a>, examples, and gate reference.</p>
<!-- Plugin description end -->

---

## Screenshots

<div align="center">
  <img src="docs/screenshots/pipeline_editor.png" alt="Visual pipeline editor" width="100%" /><br/>
  <sub><b>Visual editor</b> — drag-and-drop pipeline graph with per-gate config panel</sub>
</div>

<br/>

<table>
  <tr>
    <td align="center" width="45%">
      <img src="docs/screenshots/pipeline_runner.png" alt="Pipeline runner tool window" /><br/>
      <sub><b>Tool window</b> — pick a pipeline, fill inputs, watch the execution log</sub>
    </td>
    <td align="center" width="55%">
      <img src="docs/screenshots/pipeline_output.png" alt="LLM output" /><br/>
      <sub><b>Output</b> — LLM response surfaced directly in the IDE</sub>
    </td>
  </tr>
</table>

---

## Why flai

- **Pipelines as code.** YAML files in `.flai/`, checked into git. Reviewable in PRs, diffable, branchable.
- **Native IDE integration.** Gutter run icon on `.flai`, YAML, and YML pipeline files, dedicated tool window, live execution log.
- **Bring your own model.** Anthropic and OpenAI response shapes supported out of the box. Endpoint and credentials per-gate.
- **Tools that touch your code.** Built-in `ide.readFile`, `ide.searchSymbol`, `ide.runCommand`, plus first-class `bash`, `read-file`, and `write-file` gates.
- **Skills, not megaprompts.** Compose reusable instruction files (`.flai/skills/*.md`) per LLM gate.
- **Branching logic.** `logic` gates with `comparison` / `switch` / `always` conditions route execution across paths.
- **Secrets stay local.** LLM API keys resolve from a pipeline context variable (`apiKeyVar`) or via IntelliJ `PasswordSafe` under `flai/<credentialId>`. Never written to YAML.

## Gate types

| Gate         | Purpose                                                                   |
|--------------|---------------------------------------------------------------------------|
| `input`      | Entry point. Seeds context from typed schema (`STRING`/`NUMBER`/`BOOLEAN`/`JSON`). |
| `llm`        | Calls an LLM endpoint with templated prompt and optional skills.          |
| `logic`      | Branches on context variables (comparison, switch, always).               |
| `tool`       | Invokes a registered IDE tool (file read, symbol search, run command).    |
| `bash`       | Runs a non-interactive shell command with timeout and env overlay.        |
| `read-file`  | Reads a file from disk into context.                                      |
| `write-file` | Writes a context variable to disk (`overwrite` / `append` / `fail-if-exists`). |
| `output`     | Terminal gate. Surfaces selected context values as final results.         |

Full spec: [`docs/pipeline-yaml-spec.md`](docs/pipeline-yaml-spec.md).

## Quick start

1. **Install** flai (see below).
2. Create `.flai/` at your project root.
3. Drop in a pipeline file, e.g. `.flai/code-review.flai.yaml` (YML and `.flai` suffixes are also supported):

   ```yaml
   id: code-review
   name: Code Review
   entry: inputs

   gates:
     inputs:
       type: input
       schema:
         - { name: file_path, type: STRING, required: true }

     read:
       type: read-file
       path: "{{file_path}}"
       outputKey: file_content

     review:
       type: llm
       promptTemplate: |
         Review this code for correctness and style:

         ```
         {{file_content}}
         ```
       endpoint:
         url: https://api.anthropic.com/v1/messages
         credentialId: anthropic-key
         model: claude-sonnet-4-6

     result:
       type: output
       outputMapping: { review: response }

   edges:
     - { from: inputs, to: read }
     - { from: read,   to: review }
     - { from: review, to: result }
   ```

4. **Store your API key.** `Settings → Appearance & Behavior → System Settings → Passwords`, add entry under service name `flai/anthropic-key`.
5. **Run.** Open the YAML file and click the gutter run icon, or use the **Flai Pipelines** tool window on the right.

## Installation

Using Codex or Claude Code? [Add this repository as a plugin marketplace](#use-this-repository-as-a-plugin-marketplace).

- **From JetBrains Marketplace** (recommended):
  <kbd>Settings/Preferences</kbd> → <kbd>Plugins</kbd> → <kbd>Marketplace</kbd> → search **flai** → <kbd>Install</kbd>

- **From the marketplace site:** [plugins.jetbrains.com/plugin/31958-flai](https://plugins.jetbrains.com/plugin/31958-flai) → <kbd>Install to ...</kbd>

- **Manually:** download the [latest release](https://github.com/CrazyApple888/flai/releases/latest) →
  <kbd>Settings/Preferences</kbd> → <kbd>Plugins</kbd> → <kbd>⚙️</kbd> → <kbd>Install plugin from disk…</kbd>

**Compatibility:** IntelliJ IDEA 2025.2+ (and other IntelliJ Platform IDEs on the same build).

## Error logs

- **Pipeline runs:** open the **Flai Pipelines** tool window and check the execution log for gate failures and error messages.
- **Plugin errors:** open the IDE log from **Help → Show Log in Finder/Explorer** and inspect `idea.log`. The default log directory is `~/Library/Logs/JetBrains/<product><version>` on macOS, `~/.cache/JetBrains/<product><version>/log` on Linux, and `%LOCALAPPDATA%\JetBrains\<product><version>\log` on Windows.
- **CLI runs:** execution events and errors are written to standard error. Redirect them to a file with `2>flai-error.log`; `--quiet` suppresses normal execution events but still reports errors.

## CLI

Run the same pipelines from the terminal — no IDE required. `flai-cli` is a non-interactive runner packaged as a fat JAR (Java 21+), built for CI.

```bash
# grab it from the latest release, or build from source:
./gradlew :cli:fatJar   # -> cli/build/libs/flai-cli-<version>.jar

java -jar flai-cli.jar run .flai/code-review.flai.yaml --input file_path=src/Main.kt
java -jar flai-cli.jar run .flai/code-review.flai.yaml --inputs-json inputs.json --format json --quiet
```

- **Same YAML, same gates.** The only IDE-only piece is the PSI symbol search tool.
- **CI-friendly.** Final outputs on stdout (`text` or `json`), event log on stderr, meaningful exit codes.
- **Credentials via env vars.** No PasswordSafe in the terminal — `credentialId: anthropic-key` resolves from `FLAI_CREDENTIAL_ANTHROPIC_KEY`.

Full reference (options, exit codes, GitHub Actions example): [`docs/cli.md`](docs/cli.md).

## MCP server

Connect an MCP host to flai to discover and run pipelines, inspect gate schemas, and build, edit, validate, and save pipeline definitions.
The standalone `:mcp` module shares the core execution runtime with the CLI and requires Java 21+.

```bash
./gradlew buildMcp       # or ./gradlew :mcp:fatJar
java -jar mcp/build/libs/flai-mcp-<version>.jar --project /absolute/path/to/project
```

The host launches this command and communicates over stdio. Pipeline files live in the project's `.flai/` directory.
See [`docs/mcp.md`](docs/mcp.md) for host configuration, tools, building examples, credentials, and execution options.

## Agent plugins

### Use this repository as a plugin marketplace

Register `CrazyApple888/flai` directly from GitHub. Both Codex and Claude Code list the marketplace
as `flai`, which is the name after `@` in the install commands. No local clone or ZIP is required.

Run the first command for your agent once. Then install `flai-cli` to run existing pipelines,
`flai-mcp` to build and run pipelines through MCP, or both. The last command lists the plugins.

Both require Java 21+ and Bash. For Git installs, also install `curl` and either `sha256sum` or `shasum`.
For MCP, set the project directory in the environment that starts your agent.

```bash
export FLAI_PROJECT_ROOT="/absolute/path/to/your-project"
```

#### Codex

```bash
codex plugin marketplace add CrazyApple888/flai
codex plugin add flai-cli@flai
codex plugin add flai-mcp@flai
codex plugin list --marketplace flai --json
```

#### Claude Code

```bash
claude plugin marketplace add CrazyApple888/flai
claude plugin install flai-cli@flai
claude plugin install flai-mcp@flai
claude plugin list
```

### Try the installed plugins

Start a new session in your project and try one of these prompts.

| Task | Codex | Claude Code |
|---|---|---|
| List pipelines | `$flai-mcp:flai-mcp List pipelines in this project` | `/flai-mcp:flai-mcp List pipelines in this project` |
| Run the quick start example | `$flai-cli:flai-cli Run .flai/code-review.flai.yaml with file_path=src/Main.kt` | `/flai-cli:flai-cli Run .flai/code-review.flai.yaml with file_path=src/Main.kt` |

On first use, each plugin downloads its matching JAR from
[GitHub Releases](https://github.com/CrazyApple888/flai/releases), verifies its SHA-256 checksum,
and caches it under `${XDG_CACHE_HOME:-$HOME/.cache}/flai/<version>/`. Later runs verify the cached JAR locally.

For offline use, extract `flai-marketplace.zip` from Releases and replace `CrazyApple888/flai` in the
marketplace command with the extracted directory's absolute path. The ZIP includes both JARs.
See [agent plugin setup](docs/agent-plugins.md) for credentials and local JAR overrides.

## Architecture

Hexagonal — pure-Kotlin domain, IntelliJ-aware infrastructure, Swing UI.

```
domain/         Pipeline, Gate (sealed), ExecutionContext, ports
usecase/        ListPipelines, LoadPipeline, RunPipeline
infrastructure/ executors per gate, HttpLlmClient, YAML parser, IDE tools
ui/             tool window, gutter marker, FlaiPipelineUiService (StateFlows)
```

Adding a new gate type: sealed subclass in `Gate.kt` → `DefaultXxxGateExecutor` → wire in `FlaiPipelineUiService` → parser branch in `YamlPipelineParser.parseGate()`. See [`CLAUDE.md`](CLAUDE.md) for full conventions.

## Development

```bash
./gradlew runIde         # launch sandbox IDE with the plugin
./gradlew test           # run tests
./gradlew buildPlugin    # produce distributable ZIP
./gradlew verifyPlugin   # check IDE compatibility
./gradlew :cli:fatJar    # build the CLI fat JAR
./gradlew buildMcp       # build the MCP server fat JAR (:mcp:fatJar)
./gradlew buildAgentMarketplace  # build the offline Codex and Claude Code marketplace
```

## Roadmap

- [x] **CLI tool** — run YAML, YML, or `.flai` pipelines from the terminal, outside the IDE. Same schema, same gate types, no IntelliJ required. CI-friendly. See [`docs/cli.md`](docs/cli.md).
- [x] **Tool calling** — let LLM gates call registered tools (function calling): the model decides which tool to invoke, the executor runs it and feeds results back until a final answer.
- [x] **MCP server** — discover and run flai pipelines from MCP-compatible hosts, with tools to build, edit, validate, and save pipelines. See [`docs/mcp.md`](docs/mcp.md).
- [ ] **HTTP gate** — make arbitrary HTTP requests (GET/POST/etc.) from a pipeline; response body and status stored in context.
- [ ] **Vector/RAG gate** — embed text and query a vector store; inject retrieved chunks into context for downstream LLM gates.
- [ ] **Parallel gate** — fan-out execution across multiple branches concurrently; collect results before continuing.

## Documentation

- [Pipeline YAML specification](docs/pipeline-yaml-spec.md) — every gate, every field, every example.
- [CLI reference](docs/cli.md) — options, inputs, credentials, exit codes, CI usage.
- [MCP server reference](docs/mcp.md) — build target, host configuration, execution, and pipeline-building tools.
- [Agent plugins and marketplace](docs/agent-plugins.md) — install the CLI and MCP skills in Codex and Claude Code.
