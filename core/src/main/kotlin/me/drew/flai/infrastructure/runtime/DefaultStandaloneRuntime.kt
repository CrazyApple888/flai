package me.drew.flai.infrastructure.runtime

import me.drew.flai.domain.port.CredentialResolver
import me.drew.flai.domain.port.StandaloneRuntime
import me.drew.flai.domain.port.Tool
import me.drew.flai.domain.service.PipelineExecutor
import me.drew.flai.infrastructure.executor.CoroutinePipelineExecutor
import me.drew.flai.infrastructure.executor.DefaultBashGateExecutor
import me.drew.flai.infrastructure.executor.DefaultInputGateExecutor
import me.drew.flai.infrastructure.executor.DefaultLlmGateExecutor
import me.drew.flai.infrastructure.executor.DefaultLogicGateExecutor
import me.drew.flai.infrastructure.executor.DefaultOutputGateExecutor
import me.drew.flai.infrastructure.executor.DefaultReadFileGateExecutor
import me.drew.flai.infrastructure.executor.DefaultToolGateExecutor
import me.drew.flai.infrastructure.executor.DefaultWriteFileGateExecutor
import me.drew.flai.infrastructure.executor.SkillLoader
import me.drew.flai.infrastructure.llm.HttpLlmClient
import me.drew.flai.infrastructure.template.SimpleTemplateRenderer
import me.drew.flai.infrastructure.tool.DefaultToolRegistry
import me.drew.flai.infrastructure.tool.WorkspaceFileReadTool
import me.drew.flai.infrastructure.tool.WorkspaceRunCommandTool
import java.io.File

class DefaultStandaloneRuntime(private val credentialResolver: CredentialResolver) : StandaloneRuntime {
    override fun tools(workingDirectory: String): List<Tool> = listOf(
        WorkspaceFileReadTool(File(workingDirectory)),
        WorkspaceRunCommandTool(File(workingDirectory)),
    )

    override fun executor(workingDirectory: String): PipelineExecutor {
        val toolRegistry = DefaultToolRegistry()
        tools(workingDirectory).forEach { toolRegistry.register(it) }
        val renderer = SimpleTemplateRenderer()
        return CoroutinePipelineExecutor(
            listOf(
                DefaultInputGateExecutor(),
                DefaultOutputGateExecutor(),
                DefaultLlmGateExecutor(HttpLlmClient(credentialResolver), toolRegistry, renderer, SkillLoader(workingDirectory)),
                DefaultLogicGateExecutor(),
                DefaultToolGateExecutor(toolRegistry),
                DefaultBashGateExecutor(workingDirectory, renderer),
                DefaultReadFileGateExecutor(workingDirectory, renderer),
                DefaultWriteFileGateExecutor(workingDirectory, renderer),
            ),
        )
    }
}
