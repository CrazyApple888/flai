package me.drew.flai.domain.model

sealed interface PipelineEdit {
    data class AddGate(val gate: Gate) : PipelineEdit
    data class ReplaceGate(val gate: Gate) : PipelineEdit
    data class RemoveGate(val gateId: GateId, val removeEdges: Boolean = false) : PipelineEdit
    data class RenameGate(val gateId: GateId, val newGateId: GateId) : PipelineEdit
    data class Connect(val edge: PipelineEdge) : PipelineEdit
    data class Disconnect(val edge: PipelineEdge) : PipelineEdit
    data class SetEntry(val gateId: GateId) : PipelineEdit
    data class SetMetadata(val id: PipelineId? = null, val name: String? = null, val description: String? = null) : PipelineEdit
}
