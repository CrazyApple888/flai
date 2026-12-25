package me.drew.flai.domain.port

import me.drew.flai.domain.service.PipelineExecutor

interface StandaloneRuntime {
    fun executor(workingDirectory: String): PipelineExecutor
    fun tools(workingDirectory: String): List<Tool>
}
