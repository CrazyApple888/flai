# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build & Run

```bash
# Build plugin
./gradlew build

# Run plugin in sandboxed IDE
./gradlew runIde

# Run tests
./gradlew test

# Run single test class
./gradlew test --tests "me.drew.flai.MyPluginTest"

# Build distributable ZIP
./gradlew buildPlugin

# Verify plugin against IDE compatibility
./gradlew verifyPlugin

# Run core/cli module tests
./gradlew :core:test :cli:test

# Build the CLI fat JAR (-> cli/build/libs/flai-cli-<version>.jar)
./gradlew :cli:fatJar

# Build the MCP server fat JAR (-> mcp/build/libs/flai-mcp-<version>.jar)
./gradlew buildMcp
# Equivalent module target
./gradlew :mcp:fatJar

# Sync Git marketplace manifests and launchers after version or downloader changes
./gradlew syncAgentPlugins

# Package and test Codex and Claude Code plugins (-> build/agent-plugins/flai-marketplace.zip)
./gradlew buildAgentMarketplace
python3 -B -m unittest discover -s tests/plugins -v

# Run all standalone module tests
./gradlew :core:test :cli:test :mcp:test
```

Target IDE: IntelliJ IDEA 2025.2.6.1 (via `intellijPlatform` block in `build.gradle.kts`).

## Modules

Four Gradle modules:

- **`core/`** — plain Kotlin JVM, zero IntelliJ deps: `domain/`, `usecase/`, and pure infrastructure (parser, serializer, validator, gate executors, `SimpleTemplateRenderer`, `SkillLoader`, `HttpLlmClient`, `DefaultToolRegistry`). Explicit deps: coroutines, snakeyaml, gson.
- **root** — the IntelliJ plugin: `ui/`, `startup/`, IntelliJ adapters. Depends on `:core` with coroutines/gson/snakeyaml/stdlib excluded (the platform provides them).
- **`cli/`** — non-interactive CLI runner (`flai-cli` fat JAR); see [`docs/cli.md`](docs/cli.md). CLI adapters live in `me.drew.flai.cli.adapter`.
- **`mcp/`** — standalone stdio MCP server (`flai-mcp` fat JAR); see [`docs/mcp.md`](docs/mcp.md). Protocol schemas and delivery code live here; filesystem and project runtime adapters implement core ports. Depends only on `:core`, never the plugin or CLI.

## Architecture

Clean architecture / hexagonal (ports & adapters). Non-negotiable:

- **Dependency rule** — dependencies point inwards only: `domain` ← `usecase` ← `infrastructure`/`ui`/`cli`. Inner layers never import outer ones.
- `domain/` stays pure Kotlin: no IntelliJ, no framework, no IO, no Swing, no coroutine dispatchers.
- Outer layers talk to inner ones only through `domain/port/` interfaces; every IO or platform dependency enters as an injected port implementation.
- `usecase/` is thin orchestration — no business rules inlined there, no direct IO.
- `ui/`, `cli/` and IntelliJ adapters are delivery mechanisms: wiring and presentation only, never domain logic.

Layers:

**`core/.../domain/`** — pure Kotlin, no IntelliJ deps
- `model/` — `Pipeline`, `Gate` (sealed: Input/Output/Llm/Logic/Tool), `ExecutionContext`, `GateResult`
- `model/GatePorts.kt` — `Gate.inputPorts()` / `Gate.outputPorts()`; `Gate.withId()` / `Gate.withLabel()` on the sealed class
- `port/` — interfaces: `LlmClient`, `PipelineRepository` (incl. `watchChanges(): Flow<Unit>` — emits when pipeline files may have changed; consumers reload), `TemplateRenderer`, `ToolRegistry`, `CredentialResolver`
- `executor/GateExecutor<G>` — typed interface: `canHandle()` + `execute()`
- `service/PipelineExecutor` — emits `Flow<ExecutionEvent>`
- `service/PipelineValidator` — the single pipeline validator: `collectIssues()` returns all `ValidationIssue`s (id/entry/gate fields/ports/edges/cycles); `validate()` throws `PipelineValidationException(issues)`. Used by use cases, CLI and the visual editor
- `service/PipelineBuilder` and `model/PipelineEdit` — immutable graph editing and atomic edit batches, reused through `BuildPipelineUseCase`; validation remains in `PipelineValidator`
- `port/PipelineCodec`, `PipelineWorkspace`, `StandaloneRuntime` — document conversion, revision-checked persistence, and standalone execution/tool discovery

**`core/.../infrastructure/`** — pure IO implementations
- `executor/` — one `DefaultXxxGateExecutor` per gate type; `CoroutinePipelineExecutor` walks the graph via `channelFlow`, dispatches to matching executor
- `llm/HttpLlmClient` — supports both Anthropic and OpenAI response shapes; API keys via injected `CredentialResolver`
- `pipeline/YamlPipelineParser` — pipelines live in `<project>/.flai/*.flai.yaml`
- `pipeline/PipelineFileNames` — single source of truth for pipeline file extensions, `stripExtension()` and `defaultPipelineIdFor()`
- `tool/DefaultToolRegistry` — plain tool registry
- `runtime/DefaultStandaloneRuntime` — shared CLI/MCP gate wiring, using `WorkspaceFileReadTool`, `WorkspaceRunCommandTool`, and an injected credential resolver; SDK dependencies stay in `:mcp`

**root `infrastructure/`** — IntelliJ adapters
- `pipeline/YamlPipelineRepository` — VFS-backed repository; `watchChanges()` bridges `VFS_CHANGES` into a `Flow<Unit>`
- `pipeline/PipelineFileEventFilter` — pure path check: does a VFS event path affect the `.flai` directory?
- `credential/PasswordSafeCredentialResolver` — `CredentialResolver` over IntelliJ `PasswordSafe`
- `tool/` — `PsiSymbolSearchTool`, `FileReadTool`, `RunCommandTool` registered at startup
- `layout/FileLayoutStore` + `LayoutSidecarLocator` — visual-editor node positions in a per-project sidecar JSON (implements `ui/visual/LayoutStore`)
- `preferences/VisualEditorPreferences` — project-level `PropertiesComponent` flags (normalize-warning accepted per file)

**`cli/`** adapters — `FilePipelineRepository`, `EnvCredentialResolver` (`FLAI_CREDENTIAL_<ID>` env vars), `CliFileReadTool`, `CliRunCommandTool`

**`ui/`** — Swing + coroutines, all state managed in `FlaiPipelineUiService` (project-level `@Service`)
- `toolwindow/` — `PipelineToolWindowFactory` → `PipelinePanel` (splits list + detail + log); the list auto-refreshes from `repository.watchChanges()` and shows unparseable files as error rows, see [`docs/tool-window.md`](docs/tool-window.md)
- `editor/FlaiRunLineMarkerContributor` — gutter run icon on `*.flai.yaml` files
- `editor/FlaiPipelineFileEditor` — the Visual tab: Swing wiring only; observes `VisualPipelineDocumentSync` state and shows dialogs
- `service/VisualPipelineDocumentSync` — one per open visual editor (created by `FlaiPipelineUiService.createDocumentSync`); owns model↔document sync: debounce, reload on external change, parse guard, structural check, normalize policy, serialize + round-trip parse guard + write (gate-field validation runs after the write, via `validateFully()`, and never blocks it), layout persistence. `SyncPolicy` is the pure decision function
- `visual/VisualPipelineValidator` — model-only checks (blank/duplicate gate ids, entry seq, edge seqs); delegates everything else to core `PipelineValidator`
- `FlaiPipelineUiService` — owns `StateFlow`s for pipelines, selection, execution state, log rows; calls use cases

**`core/.../usecase/`** — thin orchestration: `ListPipelinesUseCase`, `LoadPipelineUseCase`, `RunPipelineUseCase`

**`startup/FlaiStartupActivity`** — registers tools into the tool registry then calls `uiService.refresh()`

## Pipeline YAML schema

Full spec: [`docs/pipeline-yaml-spec.md`](docs/pipeline-yaml-spec.md)

Files must end in `.flai.yaml` and live in `<project root>/.flai/`. Required top-level keys: `id`, `name`, `entry`, `gates`, `edges`.

Gate types: `input` | `output` | `llm` | `logic` | `tool`

`LlmGate` endpoint credentials are stored in IntelliJ `PasswordSafe` under service name `"flai/<credentialId>"`; the CLI resolves the same `credentialId` from `FLAI_CREDENTIAL_<ID>` env vars instead.

## Documentation

Docs live in `docs/`. After any task that adds or changes features, gates, tools, or YAML schema:
- Update the relevant existing doc if it covers the changed area.
- Create a new doc in `docs/` if the topic is not yet covered.
- Keep `docs/pipeline-yaml-spec.md` in sync with any gate or schema changes.

## Code style

- **Full words in every name** — no abbreviations, no truncations, no single letters. Write `button` not `btn`, `configuration` not `cfg`, `index` not `idx`, `message` not `msg`, `repository` not `repo`, `pipelineExecutor` not `pe`. Applies to classes, functions, properties, parameters, locals, loop variables, test names, file names, YAML keys and UI component names alike. The only exceptions: established domain acronyms and prefixes already used across the codebase (`id`, `url`, `yaml`, `llm`, `ui`, `api`, `psi`, `vfs`, `cli`, `env`) and the implicit `it` in short lambdas. Existing names are not renamed retroactively; the rule binds new code.
- Always use braces for `if`/`else`/`for`/`while` bodies, even single-line; every statement inside braces must be on its own line
- Never use semicolons (`;`) to separate statements — use newlines instead
- No unused imports, fields, or functions — remove dead code immediately
- Catch `CancellationException` before `Exception` in `suspend` functions and rethrow it; never swallow it
- Use `?: throw IllegalStateException(...)` instead of `!!` for nullable platform values (e.g. `project.basePath`)
- Track `Job` references for coroutines launched on repeated calls (e.g. panel rebuilds) and cancel the previous job before launching a new one
- Services that own a `CoroutineScope` must implement `Disposable` and cancel the scope in `override fun dispose()`

## Key conventions

- New gate type → add sealed subclass in `Gate.kt`, a `DefaultXxxGateExecutor`, add parsing in `YamlPipelineParser.parseGate()` (all in `:core`), wire it in `FlaiPipelineUiService` AND `DefaultStandaloneRuntime`
- Standalone gate wiring lives in `DefaultStandaloneRuntime`, shared by CLI and MCP. New gate types also need MCP JSON schemas/examples in `mcp/.../schema/PipelineSchemas`.
- New IDE tool → implement in root `infrastructure/tool/`, register in `FlaiStartupActivity`; CLI counterpart (if applicable) goes in `cli/.../adapter/` and is registered in `CliRunner`
- UI state changes go through `FlaiPipelineUiService` / `VisualPipelineDocumentSync` `StateFlow`s — panels and editors observe, never orchestrate IO themselves
- Pipeline validation rules live only in core `PipelineValidator`; UI validators may add model-only checks but never duplicate gate/edge rules
- Pipeline file extensions and default ids come only from core `PipelineFileNames`
- `ExecutionContext.applyOutputs()` handles both explicit `outputMapping` and pass-through (empty mapping stores outputs directly)
