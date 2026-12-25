package me.drew.flai.domain.service

import me.drew.flai.domain.model.BashGate
import me.drew.flai.domain.model.GateId
import me.drew.flai.domain.model.PipelineEdge
import me.drew.flai.domain.model.PipelineEdit
import me.drew.flai.domain.model.PipelineId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class PipelineBuilderTest {
    private val builder = PipelineBuilder()
    private val pipeline = builder.create(PipelineId("review"), "Review")

    @Test
    fun `creates valid pipeline and rewires entry and edges when renaming`() {
        assertTrue(PipelineValidator().collectIssues(pipeline).isEmpty())
        val renamed = builder.edit(pipeline, listOf(PipelineEdit.RenameGate(GateId("start"), GateId("inputs"))))
        assertEquals(GateId("inputs"), renamed.entryGateId)
        assertEquals(GateId("inputs"), renamed.edges.single().from)
        assertTrue(PipelineValidator().collectIssues(renamed).isEmpty())
        assertEquals(GateId("start"), pipeline.entryGateId)
    }

    @Test
    fun `failed batch leaves original untouched and connected removal requires explicit cascade`() {
        assertThrows(IllegalArgumentException::class.java) {
            builder.edit(pipeline, listOf(
                PipelineEdit.AddGate(BashGate(GateId("command"), "Command", "printf hello")),
                PipelineEdit.RemoveGate(GateId("start")),
            ))
        }
        assertEquals(2, pipeline.gates.size)
        assertEquals(1, pipeline.edges.size)
        val removed = builder.edit(pipeline, listOf(PipelineEdit.RemoveGate(GateId("start"), removeEdges = true)))
        assertTrue(removed.edges.isEmpty())
        assertFalse(PipelineValidator().collectIssues(removed).isEmpty())
    }

    @Test
    fun `edits graph and metadata without duplicating validator rules`() {
        val command = BashGate(GateId("command"), "Command", "printf hello")
        val edited = builder.edit(pipeline, listOf(
            PipelineEdit.AddGate(command),
            PipelineEdit.ReplaceGate(command.copy(command = "printf changed")),
            PipelineEdit.Disconnect(pipeline.edges.single()),
            PipelineEdit.Connect(PipelineEdge(GateId("start"), to = command.id)),
            PipelineEdit.Connect(PipelineEdge(command.id, to = GateId("finish"))),
            PipelineEdit.SetMetadata(name = "Changed", description = "Description"),
        ))
        assertEquals("Changed", edited.name)
        assertEquals(2, edited.edges.size)
        assertTrue(PipelineValidator().collectIssues(edited).isEmpty())
        val invalid = builder.edit(edited, listOf(PipelineEdit.SetEntry(GateId("missing"))))
        assertTrue(PipelineValidator().collectIssues(invalid).any { it.field == "entry" })
    }
}
