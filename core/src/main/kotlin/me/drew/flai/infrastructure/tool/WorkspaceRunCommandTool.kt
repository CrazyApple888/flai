package me.drew.flai.infrastructure.tool

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.drew.flai.domain.model.BuiltInToolNames
import me.drew.flai.domain.model.ExecutionContext
import me.drew.flai.domain.port.Tool
import me.drew.flai.domain.port.ToolInputSchema
import me.drew.flai.domain.port.ToolResult
import me.drew.flai.domain.port.ToolSchemaProperty
import me.drew.flai.domain.port.ToolSchemaType
import java.io.File

class WorkspaceRunCommandTool(private val workingDirectory: File) : Tool {
    override val name = BuiltInToolNames.RUN_COMMAND
    override val description = "Run a shell command in the working directory"
    override val inputSchema = ToolInputSchema(
        properties = mapOf(
            "command" to ToolSchemaProperty(ToolSchemaType.STRING, "Shell command"),
            "workDir" to ToolSchemaProperty(ToolSchemaType.STRING, "Working directory"),
        ),
        required = listOf("command"),
    )

    override suspend fun invoke(inputs: Map<String, Any?>, context: ExecutionContext): ToolResult {
        val command = inputs["command"]?.toString()
            ?: return ToolResult(mapOf("error" to "Missing 'command' input"), isError = true)
        val directory = inputs["workDir"]?.toString()?.let { File(it) } ?: workingDirectory
        return withContext(Dispatchers.IO) {
            try {
                val process = ProcessBuilder("/bin/sh", "-c", command)
                    .directory(directory)
                    .redirectErrorStream(true)
                    .start()
                coroutineScope {
                    try {
                        val output = async(Dispatchers.IO) { process.inputStream.bufferedReader().use { it.readText() } }
                        val exitCode = runInterruptible { process.waitFor() }
                        ToolResult(
                            mapOf("output" to output.await(), "exitCode" to exitCode, "success" to (exitCode == 0)),
                            isError = exitCode != 0,
                        )
                    } finally {
                        process.descendants().use { descendants -> descendants.forEach { it.destroyForcibly() } }
                        process.destroyForcibly()
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                ToolResult(mapOf("error" to (exception.message ?: "Unknown error"), "success" to false), isError = true)
            }
        }
    }
}
