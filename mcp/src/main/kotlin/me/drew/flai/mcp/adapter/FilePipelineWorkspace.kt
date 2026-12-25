package me.drew.flai.mcp.adapter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.drew.flai.domain.port.PipelineConflictException
import me.drew.flai.domain.port.PipelineFileSnapshot
import me.drew.flai.domain.port.PipelineWorkspace
import me.drew.flai.infrastructure.pipeline.PipelineFileNames
import java.nio.charset.StandardCharsets
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class FilePipelineWorkspace(projectRoot: Path) : PipelineWorkspace {
    private val projectRoot = projectRoot.toRealPath()
    private val directory = this.projectRoot.resolve(".flai")
    private val writeMutex = Mutex()

    init {
        require(Files.isDirectory(this.projectRoot)) { "Project root must be a directory" }
    }

    override suspend fun listFiles(): List<String> = withContext(Dispatchers.IO) {
        checkDirectory()
        if (!Files.exists(directory)) {
            return@withContext emptyList()
        }
        Files.list(directory).use { paths ->
            paths.filter { PipelineFileNames.isPipelineFileName(it.fileName.toString()) }
                .map { it.fileName.toString() }.sorted().toList()
        }
    }

    override suspend fun read(pipelineFile: String): PipelineFileSnapshot = withContext(Dispatchers.IO) {
        val path = resolve(pipelineFile)
        snapshot(pipelineFile, Files.readAllBytes(path))
    }

    override suspend fun write(
        pipelineFile: String,
        content: String,
        expectedRevision: String?,
    ): PipelineFileSnapshot = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val destination = resolve(pipelineFile)
            Files.createDirectories(directory)
            checkDirectory()
            val temporary = Files.createTempFile(directory, ".mcp-", ".tmp")
            try {
                val contentBytes = content.toByteArray(StandardCharsets.UTF_8)
                Files.write(temporary, contentBytes)
                checkRevision(destination, expectedRevision)
                if (expectedRevision == null) {
                    // A hard link publishes a complete file with create-only semantics, including against other processes.
                    try {
                        Files.createLink(destination, temporary)
                    } catch (exception: FileAlreadyExistsException) {
                        throw PipelineConflictException("Pipeline already exists; load its revision before replacing it")
                    }
                } else {
                    Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                }
                snapshot(pipelineFile, contentBytes)
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
    }

    private fun resolve(pipelineFile: String): Path {
        require(pipelineFile.isNotBlank() && Path.of(pipelineFile).fileName.toString() == pipelineFile) {
            "pipelineFile must be a filename inside .flai"
        }
        require(PipelineFileNames.isPipelineFileName(pipelineFile)) { "Unsupported pipeline extension" }
        checkDirectory()
        val path = directory.resolve(pipelineFile)
        require(!Files.isSymbolicLink(path)) { "Pipeline symlinks are not supported" }
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { "Pipeline must be a regular file" }
        }
        return path
    }

    private fun checkDirectory() {
        require(!Files.isSymbolicLink(directory)) { ".flai must be a real directory inside the project" }
        if (Files.exists(directory)) {
            require(Files.isDirectory(directory) && directory.toRealPath().startsWith(projectRoot)) { "Invalid .flai directory" }
        }
    }

    private fun checkRevision(destination: Path, expectedRevision: String?) {
        require(!Files.isSymbolicLink(destination)) { "Pipeline symlinks are not supported" }
        val exists = Files.exists(destination, LinkOption.NOFOLLOW_LINKS)
        if (expectedRevision == null && exists) {
            throw PipelineConflictException("Pipeline already exists; load its revision before replacing it")
        }
        if (expectedRevision != null && (!exists || revision(Files.readAllBytes(destination)) != expectedRevision)) {
            throw PipelineConflictException("Pipeline changed or was deleted; reload before saving")
        }
    }

    private fun snapshot(pipelineFile: String, content: ByteArray): PipelineFileSnapshot =
        PipelineFileSnapshot(pipelineFile, content.toString(StandardCharsets.UTF_8), revision(content))

    private fun revision(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content).joinToString("") { "%02x".format(it) }
}
