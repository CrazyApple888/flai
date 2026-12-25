# flai MCP server

The standalone `:mcp` module exposes project pipelines and pipeline-building functions to an MCP host.
It uses the same core gates, validator, skills, tools, and environment credentials as the CLI.
Java 21+ is required; IntelliJ does not need to be running.

The `flai-mcp` plugin includes host configuration and a pipeline-building skill for Codex and Claude Code.
Git installs download the matching server JAR on first use. The offline marketplace ZIP includes the JAR.
See [agent plugins and marketplace setup](agent-plugins.md).

## Build and launch

```bash
./gradlew buildMcp
# Equivalent: ./gradlew :mcp:fatJar
# Output: mcp/build/libs/flai-mcp-<version>.jar

java -jar /absolute/path/flai-mcp-<version>.jar --project /absolute/path/to/project
java -jar /absolute/path/flai-mcp-<version>.jar --help
```

The host starts the executable and exchanges newline-delimited JSON-RPC over stdin/stdout.
Stdout is reserved for MCP messages. The server exits when stdin closes and cancels active runs.
Startup/usage errors go to stderr (exit 1 for startup failure, 2 for invalid arguments).

The server uses the official Kotlin SDK 0.7.2 to retain compatibility with this project's Kotlin compiler.
Its negotiated protocol version is `2025-03-26`, with SDK fallback support for `2024-11-05`.
It advertises tools, supports initialization and ping, and returns tool results as both JSON text and
`structuredContent`. The fixed tool catalog has no list-change notifications.
This version uses stdio; HTTP hosting and IDE-only PSI tools are outside its scope.

## Host configuration

For hosts that accept an `mcpServers` configuration:

```json
{
  "mcpServers": {
    "flai": {
      "command": "java",
      "args": [
        "-jar",
        "/absolute/path/flai-mcp-<version>.jar",
        "--project",
        "/absolute/path/to/project"
      ],
      "env": {
        "FLAI_CREDENTIAL_MODEL_API": "your-api-key"
      }
    }
  }
}
```

The host must be able to find Java; use its absolute executable path if necessary.
Credentials follow the CLI rule: `credentialId: model-api` resolves from
`FLAI_CREDENTIAL_MODEL_API`. Credentials can also come from a context variable referenced by `apiKeyVar`.
IntelliJ PasswordSafe is not available to this standalone process.

## Tools

Tool arguments and pipeline fields use the existing YAML names. Pipeline definitions are JSON objects
with `id`, `name`, optional `description`, `entry`, a `gates` object keyed by gate ID, and an `edges` array.
See [the YAML specification](pipeline-yaml-spec.md) for all gate fields and execution semantics.

| Tool | Arguments | Result |
|------|-----------|--------|
| `flai_list_pipelines` | None | Files, IDs, names, descriptions, entry input schemas, revisions, validation issues, and per-file load errors |
| `flai_get_pipeline` | `pipelineFile` | JSON pipeline, original YAML, revision, inputs, and issues |
| `flai_describe_gate_types` | Optional `type` | Schemas, examples, and ports for all eight gate types, or the selected type |
| `flai_list_tools` | None | Schemas for `ide.readFile` and `ide.runCommand`, usable by tool/LLM gates |
| `flai_create_pipeline` | `id`, `name`, optional `description` | Unsaved pipeline containing `start` input, `finish` output, and their connection |
| `flai_edit_pipeline` | `pipeline`, `operations` | New unsaved pipeline, canonical YAML, and issues |
| `flai_validate_pipeline` | `pipeline` | `valid` and all core validation issues |
| `flai_save_pipeline` | `pipelineFile`, `pipeline`, optional `expectedRevision` | Saved filename, SHA-256 revision, canonical YAML |
| `flai_run_pipeline` | `pipelineFile`, optional `inputs`, `workingDirectory`, `timeoutSeconds`, `includeTrace` | Execution status, final outputs, duration, optional trace |

`pipelineFile` is a single filename inside `<project>/.flai/`, including its supported extension:
`.flai.yaml`, `.flai.yml`, `.flai`, `.yaml`, or `.yml`. Files are selected by filename so duplicate IDs
are unambiguous. Discovery reports malformed files without preventing valid pipelines from being listed.
Nested paths, traversal, pipeline symlinks, and a symlinked `.flai` directory are rejected.
Discovery does not create `.flai`; the first save creates it.

## Build a pipeline

Building is stateless: pass the returned `pipeline` object into the next tool call.
Create/edit/validate do not write files. Intermediate drafts may have validation issues.
Saving and running require a fully valid pipeline.

1. Call `flai_describe_gate_types` for the schemas/examples you need.
2. Call `flai_create_pipeline` with `{"id":"echo","name":"Echo"}`.
3. Pass its `pipeline` into `flai_edit_pipeline`, for example:

```json
{
  "pipeline": {
    "id": "echo",
    "name": "Echo",
    "entry": "start",
    "gates": {
      "start": { "type": "input" },
      "finish": { "type": "output" }
    },
    "edges": [{ "from": "start", "to": "finish" }]
  },
  "operations": [
    {
      "operation": "replace_gate",
      "gateId": "start",
      "gate": {
        "type": "input",
        "schema": [{ "name": "query", "type": "STRING", "required": true }]
      }
    },
    {
      "operation": "replace_gate",
      "gateId": "finish",
      "gate": { "type": "output", "outputMapping": { "answer": "query" } }
    }
  ]
}
```

4. Validate the returned pipeline, then save it with `pipelineFile: "echo.flai.yaml"` and `pipeline`.
5. Call `flai_run_pipeline` with `{"pipelineFile":"echo.flai.yaml","inputs":{"query":"Hello"}}`.
   Its outputs contain `{"answer":"Hello"}`.

Edit operations are applied in order as one immutable batch. A malformed operation or failed edit
precondition fails the batch without mutating the original definition.

| Operation | Fields | Behavior |
|-----------|--------|----------|
| `add_gate` | `gateId`, `gate` | Add a new gate; existing IDs are rejected |
| `replace_gate` | `gateId`, `gate` | Replace the complete definition of an existing gate |
| `remove_gate` | `gateId`, optional `removeEdges` | Connected gates require `removeEdges: true`; removes incident edges too |
| `rename_gate` | `gateId`, `newGateId` | Rename a gate and update entry/edge references |
| `connect` | `edge` | Append `{from, to, fromPort?, toPort?}`; ports default to `out` / `in` |
| `disconnect` | `edge` | Remove the exact connection; a missing connection is rejected |
| `set_entry` | `gateId` | Change the entry gate |
| `set_metadata` | Optional `id`, `name`, `description` | Update supplied metadata fields |

Graph edits can temporarily leave missing entry/edge references or invalid gate configuration.
The returned issues come from the core `PipelineValidator`; callers can repair the draft before saving.
JSON schemas reject unknown fields and incorrect types before model conversion.

## Saves and revisions

Omit `expectedRevision` only when creating a new file. Existing destinations cause a `conflict` error.
For replacement, call `flai_get_pipeline` and supply its revision as `expectedRevision`.
If file contents changed or the file was deleted, reload and reconcile before trying again.
Revisions cover the file's original bytes, including comments and whitespace.

Saves validate, serialize, parse again, and compare the model before any write.
The filesystem adapter checks the revision immediately before replacing the file. Writes publish a
complete temporary file: new files use an atomic create-only hard link, replacements use atomic move.
A filesystem without these operations reports an error instead of falling back to a partial write.
Saving normalizes YAML formatting and removes comments. Visual-editor layout sidecars are not changed.

## Execution and cancellation

```json
{
  "pipelineFile": "echo.flai.yaml",
  "inputs": { "query": "Hello", "count": 3, "enabled": true },
  "workingDirectory": ".",
  "timeoutSeconds": 600,
  "includeTrace": true
}
```

The working directory defaults to the project root and must resolve to a directory inside it.
Inputs preserve JSON string, number, boolean, object, and array values. Top-level null context values
are not supported by the existing runtime. Required/default inputs follow the core input gate rules.
Runtime permissions match the CLI: a pipeline can execute shell commands, write files, or call LLMs.
The project setting identifies pipeline files and working directories; it does not sandbox shell commands.

`timeoutSeconds` defaults to 600 and accepts integers from 1 through 86400.
The status is `completed`, `failed`, or `timed_out`; failures/timeouts set the MCP result's `isError` flag.
Completed responses contain final output-gate outputs and `durationMilliseconds`.
Failure summaries include the gate ID and exception type without raw execution messages that could
contain rendered credentials or commands. No full execution context is returned.
Requested trace data contains gate IDs, statuses, and durations, capped at 1000 entries with `traceTruncated`.
Pipeline outputs are explicitly selected by the pipeline and may contain sensitive values.
Input values preserve JSON numbers, booleans, objects, and arrays. Top-level null inputs are rejected;
nested null values inside JSON objects/arrays are preserved.

When the request includes an MCP `_meta.progressToken`, completed gates produce progress notifications.
`notifications/cancelled` cancels the matching active request; cancelled requests do not emit a response.
Discovery and ping remain available during a run. Timeout, cancellation, stdin closure, and process
shutdown stop active coroutines; shell executions terminate their child processes before joining output readers.
Cancellation does not undo effects already performed by a pipeline.

## Architecture and verification

- `:core` domain: `PipelineBuilder`, `PipelineEdit`, `PipelineValidator`, and ports for codec, workspace, and standalone runtime.
- `:core` use cases: building, inspection, saving, and execution orchestration through those ports.
- `:core` infrastructure: existing YAML parser/serializer and the shared CLI/MCP standalone runtime.
- `:mcp`: protocol delivery, JSON schemas/conversion, revision-checked filesystem adapter, project runtime adapter, and executable wiring.

The MCP SDK is isolated to `:mcp`; neither core nor the IDE plugin depends on it.

```bash
./gradlew :core:test :cli:test :mcp:test buildMcp
```

Tests cover model edits and atomic failures, all gate examples, typed inputs, validation/load errors,
revision conflicts, path/symlink checks, and real executable stdio discovery/build/save/run/progress,
cancellation, timeout, and EOF shutdown.
