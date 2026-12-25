package me.drew.flai.mcp.adapter

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.drew.flai.domain.model.Gate
import me.drew.flai.domain.model.GateId
import me.drew.flai.domain.model.Pipeline
import me.drew.flai.domain.model.PipelineEdge
import me.drew.flai.domain.model.PipelineEdit
import me.drew.flai.domain.model.PipelineId
import me.drew.flai.domain.port.PipelineCodec
import me.drew.flai.mcp.schema.PipelineSchemas
import me.drew.flai.mcp.schema.SchemaValidator
import me.drew.flai.mcp.schema.jsonObject
import me.drew.flai.mcp.schema.jsonValue
import me.drew.flai.mcp.schema.optionalString
import me.drew.flai.mcp.schema.string
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

class PipelineDefinitionCodec(private val codec: PipelineCodec) {
    fun parse(definition: JsonObject): Pipeline {
        SchemaValidator.validate(definition, PipelineSchemas.pipeline, "pipeline")
        // JSON is a YAML subset. The existing parser owns defaults and gate decoding.
        return codec.parse(definition.toString())
    }

    fun definition(pipeline: Pipeline): JsonObject {
        val yaml = codec.serialize(pipeline)
        check(codec.parse(yaml) == pipeline) { "Pipeline serialization changed its meaning; conversion refused" }
        val value = Yaml(SafeConstructor(LoaderOptions())).load<Any>(yaml)
        return jsonValue(value) as JsonObject
    }

    fun yaml(pipeline: Pipeline): String = codec.serialize(pipeline)

    fun gate(gateId: String, definition: JsonObject): Gate {
        val pipeline = parse(jsonObject(
            "id" to "draft", "name" to "Draft", "entry" to gateId,
            "gates" to mapOf(gateId to definition), "edges" to emptyList<Any>(),
        ))
        return pipeline.gates.getValue(GateId(gateId))
    }

    fun operations(operations: JsonArray): List<PipelineEdit> = operations.map { value ->
        val operation = value as JsonObject
        when (operation.string("operation")) {
            "add_gate" -> PipelineEdit.AddGate(gate(operation.string("gateId"), operation["gate"] as JsonObject))
            "replace_gate" -> PipelineEdit.ReplaceGate(gate(operation.string("gateId"), operation["gate"] as JsonObject))
            "remove_gate" -> PipelineEdit.RemoveGate(GateId(operation.string("gateId")), operation["removeEdges"]?.jsonPrimitive?.booleanOrNull ?: false)
            "rename_gate" -> PipelineEdit.RenameGate(GateId(operation.string("gateId")), GateId(operation.string("newGateId")))
            "set_entry" -> PipelineEdit.SetEntry(GateId(operation.string("gateId")))
            "set_metadata" -> PipelineEdit.SetMetadata(
                operation.optionalString("id")?.let(::PipelineId), operation.optionalString("name"), operation.optionalString("description"),
            )
            "connect" -> PipelineEdit.Connect(edge(operation["edge"] as JsonObject))
            "disconnect" -> PipelineEdit.Disconnect(edge(operation["edge"] as JsonObject))
            else -> throw IllegalArgumentException("Unknown edit operation")
        }
    }

    private fun edge(definition: JsonObject): PipelineEdge = PipelineEdge(
        GateId(definition.string("from")), definition.optionalString("fromPort") ?: "out",
        GateId(definition.string("to")), definition.optionalString("toPort") ?: "in",
    )
}
