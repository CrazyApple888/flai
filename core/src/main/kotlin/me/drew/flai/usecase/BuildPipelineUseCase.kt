package me.drew.flai.usecase

import me.drew.flai.domain.model.Pipeline
import me.drew.flai.domain.model.PipelineEdit
import me.drew.flai.domain.model.PipelineId
import me.drew.flai.domain.service.PipelineBuilder

class BuildPipelineUseCase(private val builder: PipelineBuilder) {
    fun create(id: PipelineId, name: String, description: String = ""): Pipeline = builder.create(id, name, description)
    fun edit(pipeline: Pipeline, edits: List<PipelineEdit>): Pipeline = builder.edit(pipeline, edits)
}
