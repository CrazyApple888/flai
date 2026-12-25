# Structured pipeline edits

The `pipeline` object uses the YAML field names: `id`, `name`, optional `description`, `entry`,
`gates` keyed by gate ID, and an `edges` array. Supported gate types are `input`, `output`,
`llm`, `logic`, `tool`, `bash`, `read-file`, and `write-file`.
Call `flai_describe_gate_types` for configuration schemas and examples instead of inventing fields.

| Operation | Fields |
|-----------|--------|
| `add_gate` | `gateId`, complete `gate` definition; existing IDs are rejected |
| `replace_gate` | `gateId`, complete replacement `gate`; target must exist |
| `remove_gate` | `gateId`, optional `removeEdges`; connected gates require `removeEdges: true` |
| `rename_gate` | `gateId`, `newGateId`; entry and edge references are updated |
| `connect` | `edge: {from, to, fromPort?, toPort?}`; default ports are `out` / `in` |
| `disconnect` | Exact `edge` to remove; target must exist |
| `set_entry` | `gateId` |
| `set_metadata` | Optional `id`, `name`, `description` |

Operations run in order as an immutable batch. A failed operation does not modify the supplied
definition or a saved file. Multiple connections from the same output port are invalid; disconnect
an existing connection before inserting a new gate into its path.

After `flai_create_pipeline` with `id: echo`, `name: Echo`, pass the returned pipeline to
`flai_edit_pipeline` along with these operations:

```json
[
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
```

Validate the returned definition. If the user requested a saved pipeline, save it with
`pipelineFile: echo.flai.yaml`, then run it with `inputs: {"query":"Hello"}`.
The completed outputs are `{"answer":"Hello"}`. New files are create-only; editing an existing
file requires its current `expectedRevision` at save time.
