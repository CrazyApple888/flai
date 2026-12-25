package me.drew.flai.usecase

import kotlinx.coroutines.CancellationException
import me.drew.flai.domain.model.Pipeline
import me.drew.flai.domain.port.PipelineCodec
import me.drew.flai.domain.port.PipelineWorkspace
import me.drew.flai.domain.service.PipelineValidator
import me.drew.flai.domain.service.ValidationIssue

data class PipelineInspection(
    val pipelineFile: String,
    val revision: String? = null,
    val yaml: String? = null,
    val pipeline: Pipeline? = null,
    val issues: List<ValidationIssue> = emptyList(),
    val error: String? = null,
)

class InspectPipelinesUseCase(
    private val workspace: PipelineWorkspace,
    private val codec: PipelineCodec,
    private val validator: PipelineValidator,
) {
    suspend fun load(pipelineFile: String): PipelineInspection {
        val snapshot = workspace.read(pipelineFile)
        val pipeline = codec.parse(snapshot.content)
        return PipelineInspection(pipelineFile, snapshot.revision, snapshot.content, pipeline, validator.collectIssues(pipeline))
    }

    suspend fun list(): List<PipelineInspection> = workspace.listFiles().map { pipelineFile ->
        try {
            load(pipelineFile)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            PipelineInspection(pipelineFile, error = exception.message ?: "Cannot load pipeline")
        }
    }
}
