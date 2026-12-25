---
name: flai-mcp
description: "Discover, create, edit, validate, save, and run flai pipelines through its MCP tools. Use when working with a connected flai server or building flai pipeline graphs with structured tool calls."
---

# flai MCP

Use the connected flai MCP server for pipeline discovery, structured graph editing, and execution. This skill works in Codex and Claude Code; tool names may have a host/plugin namespace prefix.

## Connection

Discover the tools exposed by the connected `flai` server instead of guessing their host-qualified names. If they are unavailable, check that the plugin is enabled and the host has `FLAI_PROJECT_ROOT` set to the absolute target project directory. Check any explicit `FLAI_MCP_JAR` override for a valid absolute path. Git installs download the matching release on first use with `curl` and verify it using `sha256sum` or `shasum`. If the release is unavailable, suggest the bundled marketplace ZIP or a local override. The server requires Java 21+ and Bash. Credentials use the existing `FLAI_CREDENTIAL_<ID>` environment variables, not IntelliJ PasswordSafe.

The packaged server starts automatically through the plugin's MCP configuration. Do not launch a second interactive stdio server through a shell command as a substitute for a missing host connection. Report a missing connection and the required configuration; continue with independent work the user authorized.

## Select tools

| Tool suffix | Use |
|-------------|-----|
| `flai_list_pipelines` | Discover files, names, entry inputs, revisions, and validation/load errors |
| `flai_get_pipeline` | Load a file's JSON definition, original YAML, revision, and issues |
| `flai_describe_gate_types` | Get schemas, examples, and port names for all eight gate types; optionally filter by `type` |
| `flai_list_tools` | Discover tools available to tool gates and LLM tool allowlists |
| `flai_create_pipeline` | Create an unsaved input → output starter with `id`, `name`, and optional `description` |
| `flai_edit_pipeline` | Apply `operations` to the supplied JSON `pipeline`; returns a new unsaved definition |
| `flai_validate_pipeline` | Return `valid` and validation issues for a supplied JSON pipeline |
| `flai_save_pipeline` | Validate and save `pipelineFile` plus `pipeline`; replacements require `expectedRevision` |
| `flai_run_pipeline` | Execute a saved file with `inputs`, optional `workingDirectory`, `timeoutSeconds`, and `includeTrace` |

`pipelineFile` is a filename inside the configured project's `.flai/`, such as `review.flai.yaml`, not `.flai/review.flai.yaml` or an absolute path. Select by filename; pipeline IDs need not be unique across files.

## Build and edit

1. Load an existing pipeline, or create a starter. Inspect the needed gate schemas and available runtime tools.
2. Pass the latest returned `pipeline` object into each edit. Drafts are stateless; there is no draft ID to pass instead.
3. Use the operations and example in [references/building.md](references/building.md). `replace_gate` replaces the whole gate, so retain configuration fields you intend to keep.
4. Repair returned validation issues. Intermediate drafts may be invalid; saving and execution require full validation.
5. Save only when the user requested a persistent pipeline change. Saving canonicalizes YAML and removes comments; inspect the original YAML before replacing a commented file.

For new files, omit `expectedRevision`. For replacement, pass the revision from `flai_get_pipeline`. On `conflict`, reload and reconcile the new contents rather than retrying with a fabricated revision or silently overwriting external edits. Keep unsaved definitions in the conversation until persistence is requested.

Configure output-gate `outputMapping` explicitly to return the desired context values. For LLM and tool output mappings, use each gate's published schema/examples; do not reverse the mapping direction.

## Run and interpret

Call `flai_run_pipeline` with a saved filename and a JSON `inputs` object. Values keep their JSON types; top-level null inputs are rejected. `workingDirectory` defaults to the project root and must stay inside it. The timeout defaults to 600 seconds (range 1–86400).

Execution may run shell commands, write files, or call paid LLM endpoints. Run the pipeline requested by the user, preserving its tool allowlist and credentials. Validation success alone is not execution success.

- `status: completed` returns final `outputs` and duration.
- `failed` and `timed_out` set `isError`; check the gate/error summary and repair the cause before retrying. Do not rerun potentially non-idempotent operations automatically.
- Optional trace contains gate IDs, status, and durations, capped at 1000 entries with `traceTruncated`; it is not the full context or a raw LLM transcript.
- Host cancellation uses MCP cancellation for the outstanding request; there is no `flai_cancel_pipeline` tool. Cancellation stops active work but does not undo completed effects.

Report whether the pipeline was drafted, saved, or executed, and summarize the requested outputs or actionable validation errors. Do not expose environment credentials or confuse an empty outputs object with a failed run.
