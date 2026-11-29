package me.drew.flai.mcp.adapter

import kotlinx.coroutines.runBlocking
import me.drew.flai.domain.port.PipelineConflictException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class FilePipelineWorkspaceTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun `creates complete files and requires matching revision to replace`(): Unit = runBlocking {
        val workspace = FilePipelineWorkspace(temporary.root.toPath())
        assertTrue(workspace.listFiles().isEmpty())
        assertFalse(temporary.root.resolve(".flai").exists())
        val created = workspace.write("review.flai.yaml", "original", null)
        assertEquals(listOf("review.flai.yaml"), workspace.listFiles())
        assertEquals(created, workspace.read("review.flai.yaml"))
        assertThrows(PipelineConflictException::class.java) {
            runBlocking { workspace.write("review.flai.yaml", "accidental overwrite", null) }
        }
        temporary.root.resolve(".flai/review.flai.yaml").writeText("external change")
        assertThrows(PipelineConflictException::class.java) {
            runBlocking { workspace.write("review.flai.yaml", "stale", created.revision) }
        }
        val current = workspace.read("review.flai.yaml")
        assertEquals("updated", workspace.write("review.flai.yaml", "updated", current.revision).content)
        assertEquals(listOf("review.flai.yaml"), temporary.root.resolve(".flai").list()?.sorted())
    }

    @Test
    fun `rejects traversal and symbolic links`(): Unit = runBlocking {
        val workspace = FilePipelineWorkspace(temporary.root.toPath())
        for (filename in listOf("../outside.yaml", "/outside.yaml", "nested/file.yaml", "file.txt")) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { workspace.write(filename, "unsafe", null) }
            }
        }
        val outside = temporary.newFolder("outside").toPath()
        Files.createSymbolicLink(temporary.root.toPath().resolve(".flai"), outside)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { workspace.listFiles() } }
        Files.delete(temporary.root.toPath().resolve(".flai"))
        Files.createDirectory(temporary.root.toPath().resolve(".flai"))
        val externalFile = Files.writeString(outside.resolve("external.yaml"), "external")
        Files.createSymbolicLink(temporary.root.toPath().resolve(".flai/link.yaml"), externalFile)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { workspace.read("link.yaml") } }
        assertEquals("external", Files.readString(externalFile))
    }
}
