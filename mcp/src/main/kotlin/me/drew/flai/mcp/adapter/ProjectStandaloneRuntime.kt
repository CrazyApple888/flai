package me.drew.flai.mcp.adapter

import me.drew.flai.domain.port.StandaloneRuntime
import me.drew.flai.domain.port.Tool
import me.drew.flai.domain.service.PipelineExecutor
import java.nio.file.Files
import java.nio.file.Path

class ProjectStandaloneRuntime(projectRoot: Path, private val delegate: StandaloneRuntime) : StandaloneRuntime {
    private val projectRoot = projectRoot.toRealPath()

    override fun executor(workingDirectory: String): PipelineExecutor = delegate.executor(resolve(workingDirectory))
    override fun tools(workingDirectory: String): List<Tool> = delegate.tools(resolve(workingDirectory))

    private fun resolve(workingDirectory: String): String {
        val directory = projectRoot.resolve(workingDirectory).toRealPath()
        require(directory.startsWith(projectRoot) && Files.isDirectory(directory)) {
            "Working directory must be inside the project"
        }
        return directory.toString()
    }
}
