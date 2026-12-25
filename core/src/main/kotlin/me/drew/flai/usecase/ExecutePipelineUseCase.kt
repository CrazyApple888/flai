package me.drew.flai.usecase

import kotlinx.coroutines.flow.Flow
import me.drew.flai.domain.model.Pipeline
import me.drew.flai.domain.port.StandaloneRuntime
import me.drew.flai.domain.service.ExecutionEvent
import me.drew.flai.domain.service.PipelineValidator

class ExecutePipelineUseCase(private val runtime: StandaloneRuntime, private val validator: PipelineValidator) {
    fun invoke(pipeline: Pipeline, inputs: Map<String, Any?>, workingDirectory: String): Flow<ExecutionEvent> {
        validator.validate(pipeline)
        return runtime.executor(workingDirectory).execute(pipeline, inputs)
    }
}
