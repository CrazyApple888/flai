package me.drew.flai.domain.service

import me.drew.flai.domain.model.GateId
import me.drew.flai.domain.model.InputGate
import me.drew.flai.domain.model.OutputGate
import me.drew.flai.domain.model.Pipeline
import me.drew.flai.domain.model.PipelineEdge
import me.drew.flai.domain.model.PipelineEdit
import me.drew.flai.domain.model.PipelineId

/** Immutable editing: a failed batch never mutates the caller's pipeline. Validation remains in PipelineValidator. */
class PipelineBuilder {
    fun create(id: PipelineId, name: String, description: String = ""): Pipeline {
        val input = InputGate(GateId("start"), "Inputs")
        val output = OutputGate(GateId("finish"), "Outputs")
        return Pipeline(
            id, name, description,
            linkedMapOf(input.id to input, output.id to output),
            listOf(PipelineEdge(input.id, to = output.id)), input.id,
        )
    }

    fun edit(pipeline: Pipeline, edits: List<PipelineEdit>): Pipeline = edits.fold(pipeline, ::applyEdit)

    private fun applyEdit(pipeline: Pipeline, edit: PipelineEdit): Pipeline = when (edit) {
        is PipelineEdit.AddGate -> {
            require(edit.gate.id !in pipeline.gates) { "Gate '${edit.gate.id.value}' already exists" }
            pipeline.copy(gates = pipeline.gates + (edit.gate.id to edit.gate))
        }
        is PipelineEdit.ReplaceGate -> {
            require(edit.gate.id in pipeline.gates) { "Gate '${edit.gate.id.value}' does not exist" }
            pipeline.copy(gates = pipeline.gates + (edit.gate.id to edit.gate))
        }
        is PipelineEdit.RemoveGate -> {
            require(edit.gateId in pipeline.gates) { "Gate '${edit.gateId.value}' does not exist" }
            val incidentEdges = pipeline.edges.filter { it.from == edit.gateId || it.to == edit.gateId }
            require(edit.removeEdges || incidentEdges.isEmpty()) { "Gate has connected edges; set removeEdges to true" }
            pipeline.copy(gates = pipeline.gates - edit.gateId, edges = pipeline.edges - incidentEdges.toSet())
        }
        is PipelineEdit.RenameGate -> {
            require(edit.gateId in pipeline.gates) { "Gate '${edit.gateId.value}' does not exist" }
            require(edit.newGateId !in pipeline.gates) { "Gate '${edit.newGateId.value}' already exists" }
            pipeline.copy(
                gates = pipeline.gates.entries.associate { (gateId, gate) ->
                    if (gateId == edit.gateId) {
                        edit.newGateId to gate.withId(edit.newGateId)
                    } else {
                        gateId to gate
                    }
                },
                entryGateId = if (pipeline.entryGateId == edit.gateId) {
                    edit.newGateId
                } else {
                    pipeline.entryGateId
                },
                edges = pipeline.edges.map { edge ->
                    edge.copy(
                        from = if (edge.from == edit.gateId) {
                            edit.newGateId
                        } else {
                            edge.from
                        },
                        to = if (edge.to == edit.gateId) {
                            edit.newGateId
                        } else {
                            edge.to
                        },
                    )
                },
            )
        }
        is PipelineEdit.Connect -> pipeline.copy(edges = pipeline.edges + edit.edge)
        is PipelineEdit.Disconnect -> {
            require(edit.edge in pipeline.edges) { "Connection does not exist" }
            pipeline.copy(edges = pipeline.edges - edit.edge)
        }
        is PipelineEdit.SetEntry -> pipeline.copy(entryGateId = edit.gateId)
        is PipelineEdit.SetMetadata -> pipeline.copy(
            id = edit.id ?: pipeline.id,
            name = edit.name ?: pipeline.name,
            description = edit.description ?: pipeline.description,
        )
    }
}
