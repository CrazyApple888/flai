package me.drew.flai.usecase

import me.drew.flai.domain.model.Pipeline
import me.drew.flai.domain.port.PipelineCodec
import me.drew.flai.domain.port.PipelineFileSnapshot
import me.drew.flai.domain.port.PipelineWorkspace
import me.drew.flai.domain.service.PipelineValidator

class SavePipelineUseCase(
    private val workspace: PipelineWorkspace,
    private val codec: PipelineCodec,
    private val validator: PipelineValidator,
) {
    suspend fun invoke(pipelineFile: String, pipeline: Pipeline, expectedRevision: String?): PipelineFileSnapshot {
        validator.validate(pipeline)
        val content = codec.serialize(pipeline)
        check(codec.parse(content) == pipeline) { "Pipeline serialization changed its meaning; save refused" }
        return workspace.write(pipelineFile, content, expectedRevision)
    }
}
