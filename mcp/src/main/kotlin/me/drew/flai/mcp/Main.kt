package me.drew.flai.mcp

import com.google.gson.GsonBuilder
import io.modelcontextprotocol.kotlin.sdk.Implementation
import io.modelcontextprotocol.kotlin.sdk.ProgressNotification
import io.modelcontextprotocol.kotlin.sdk.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import java.nio.file.Path
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import me.drew.flai.domain.service.PipelineBuilder
import me.drew.flai.domain.service.PipelineValidator
import me.drew.flai.infrastructure.credential.EnvironmentCredentialResolver
import me.drew.flai.infrastructure.pipeline.YamlPipelineCodec
import me.drew.flai.infrastructure.pipeline.YamlPipelineParser
import me.drew.flai.infrastructure.pipeline.YamlPipelineSerializer
import me.drew.flai.infrastructure.runtime.DefaultStandaloneRuntime
import me.drew.flai.mcp.adapter.FilePipelineWorkspace
import me.drew.flai.mcp.adapter.PipelineDefinitionCodec
import me.drew.flai.mcp.adapter.ProjectStandaloneRuntime
import me.drew.flai.mcp.transport.ConcurrentToolTransport
import me.drew.flai.mcp.transport.requestIdOrNull
import me.drew.flai.usecase.BuildPipelineUseCase
import me.drew.flai.usecase.ExecutePipelineUseCase
import me.drew.flai.usecase.InspectPipelinesUseCase
import me.drew.flai.usecase.SavePipelineUseCase
import org.yaml.snakeyaml.resolver.Resolver

fun main(arguments: Array<String>) {
    if (arguments.contentEquals(arrayOf("--help"))) {
        System.err.println("Usage: java -jar flai-mcp.jar --project <project-root>\nTransport: MCP stdio (stdout is reserved for protocol messages)")
        return
    }
    if (arguments.size != 2 || arguments[0] != "--project" || arguments[1].isBlank()) {
        System.err.println("Usage: java -jar flai-mcp.jar --project <project-root>")
        exitProcess(2)
    }
    try {
        runBlocking { serve(Path.of(arguments[1])) }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        System.err.println("MCP server failed: ${exception.message}")
        exitProcess(1)
    }
}

private suspend fun serve(projectRoot: Path) {
    val workspace = FilePipelineWorkspace(projectRoot)
    val codec = YamlPipelineCodec(
        parserFactory = ::YamlPipelineParser,
        serializer = YamlPipelineSerializer(
            scalarResolver = Resolver(),
            jsonSerializer = GsonBuilder().serializeNulls().create(),
        ),
    )
    val validator = PipelineValidator()
    val runtime = ProjectStandaloneRuntime(projectRoot, DefaultStandaloneRuntime(EnvironmentCredentialResolver()))
    val tools = McpTools(
        inspect = InspectPipelinesUseCase(workspace, codec, validator),
        build = BuildPipelineUseCase(PipelineBuilder()),
        save = SavePipelineUseCase(workspace, codec, validator),
        execute = ExecutePipelineUseCase(runtime, validator),
        definitions = PipelineDefinitionCodec(codec),
        validator = validator,
        runtime = runtime,
    )
    val version = McpTools::class.java.`package`.implementationVersion ?: "development"
    val server = Server(
        Implementation("flai", version), ServerOptions(capabilities = ServerCapabilities(
            experimental = null, sampling = null, logging = null, tools = ServerCapabilities.Tools(listChanged = false),
        )),
    )
    tools.register(server) { metadata, count, message ->
        val token = metadata["progressToken"]?.requestIdOrNull()
        if (token != null) {
            server.notification(ProgressNotification(ProgressNotification.Params(count.toDouble(), token, message = message)))
        }
    }
    val transport = ConcurrentToolTransport(StdioServerTransport(System.`in`.asSource().buffered(), System.out.asSink().buffered()))
    val closed = CompletableDeferred<Unit>()
    server.onClose { closed.complete(Unit) }
    val shutdownHook = Thread({ runBlocking { transport.stopRequests() } }, "flai-mcp-shutdown")
    Runtime.getRuntime().addShutdownHook(shutdownHook)
    try {
        server.connect(transport)
        closed.await()
    } finally {
        transport.close()
        Runtime.getRuntime().removeShutdownHook(shutdownHook)
    }
}
