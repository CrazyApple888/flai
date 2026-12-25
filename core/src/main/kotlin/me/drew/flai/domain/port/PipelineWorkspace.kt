package me.drew.flai.domain.port

data class PipelineFileSnapshot(val pipelineFile: String, val content: String, val revision: String)

interface PipelineWorkspace {
    suspend fun listFiles(): List<String>
    suspend fun read(pipelineFile: String): PipelineFileSnapshot
    /** A null revision means create-only; replacements require the current revision. */
    suspend fun write(pipelineFile: String, content: String, expectedRevision: String?): PipelineFileSnapshot
}

class PipelineConflictException(message: String) : Exception(message)
