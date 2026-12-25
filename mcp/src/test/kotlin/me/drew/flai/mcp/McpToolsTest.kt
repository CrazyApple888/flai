package me.drew.flai.mcp

import com.google.gson.GsonBuilder
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import me.drew.flai.mcp.schema.PipelineSchemas
import me.drew.flai.mcp.schema.SchemaValidator
import me.drew.flai.mcp.schema.jsonObject
import me.drew.flai.usecase.BuildPipelineUseCase
import me.drew.flai.usecase.ExecutePipelineUseCase
import me.drew.flai.usecase.InspectPipelinesUseCase
import me.drew.flai.usecase.SavePipelineUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.yaml.snakeyaml.resolver.Resolver

class McpToolsTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun tools(): McpTools {
        val codec = YamlPipelineCodec(
            parserFactory = ::YamlPipelineParser,
            serializer = YamlPipelineSerializer(
                scalarResolver = Resolver(),
                jsonSerializer = GsonBuilder().serializeNulls().create(),
            ),
        )
        val validator = PipelineValidator()
        val workspace = FilePipelineWorkspace(temporary.root.toPath())
        val runtime = ProjectStandaloneRuntime(temporary.root.toPath(), DefaultStandaloneRuntime(EnvironmentCredentialResolver { null }))
        return McpTools(
            inspect = InspectPipelinesUseCase(workspace, codec, validator),
            build = BuildPipelineUseCase(PipelineBuilder()),
            save = SavePipelineUseCase(workspace, codec, validator),
            execute = ExecutePipelineUseCase(runtime, validator),
            definitions = PipelineDefinitionCodec(codec),
            validator = validator,
            runtime = runtime,
        )
    }

    @Test
    fun `all gate schemas examples and empty drafts remain editable and saveable`(): Unit = runBlocking {
        val tools = tools()
        val description = tools.call("flai_describe_gate_types", jsonObject())
        assertFalse(description.isError == true)
        assertEquals(8, description.structuredContent?.get("gateTypes")?.jsonArray?.size)
        val definitions = PipelineDefinitionCodec(
            YamlPipelineCodec(
                parserFactory = ::YamlPipelineParser,
                serializer = YamlPipelineSerializer(
                    scalarResolver = Resolver(),
                    jsonSerializer = GsonBuilder().serializeNulls().create(),
                ),
            ),
        )
        for ((type, example) in PipelineSchemas.examples) {
            SchemaValidator.validate(example, PipelineSchemas.gateTypes.getValue(type))
            val pipeline = jsonObject("id" to type, "name" to type, "entry" to "gate", "gates" to mapOf("gate" to example), "edges" to emptyList<Any>())
            val parsed = definitions.parse(pipeline)
            val returned = definitions.definition(parsed)
            SchemaValidator.validate(returned, PipelineSchemas.pipeline)
            assertEquals(parsed, definitions.parse(returned))
            val saved = tools.call("flai_save_pipeline", jsonObject("pipelineFile" to "$type.yaml", "pipeline" to returned))
            assertFalse("$type: ${saved.structuredContent}", saved.isError == true)
        }
        val empty = jsonObject("id" to "draft", "name" to "Draft", "entry" to "missing", "gates" to emptyMap<String, Any>(), "edges" to emptyList<Any>())
        val edited = tools.call("flai_edit_pipeline", jsonObject("pipeline" to empty, "operations" to emptyList<Any>()))
        assertFalse(edited.isError == true)
        SchemaValidator.validate(edited.structuredContent?.get("pipeline") ?: error("Missing pipeline"), PipelineSchemas.pipeline)
        assertEquals(JsonPrimitive(false), edited.structuredContent?.get("valid"))
    }

    @Test
    fun `builds saves loads and runs pipeline with typed inputs and explicit output mapping`(): Unit = runBlocking {
        val tools = tools()
        val created = tools.call("flai_create_pipeline", jsonObject("id" to "review", "name" to "Review"))
        val edits = listOf(
            jsonObject("operation" to "replace_gate", "gateId" to "finish", "gate" to jsonObject(
                "type" to "output", "outputMapping" to mapOf("answer" to "query", "count" to "count", "enabled" to "enabled", "details" to "details"),
            )),
            jsonObject("operation" to "rename_gate", "gateId" to "start", "newGateId" to "inputs"),
        )
        val edited = tools.call("flai_edit_pipeline", jsonObject("pipeline" to created.structuredContent?.get("pipeline"), "operations" to edits))
        assertFalse("${edited.structuredContent}", edited.isError == true)
        val pipeline = edited.structuredContent?.get("pipeline") ?: error("Missing pipeline")
        assertEquals("inputs", pipeline.jsonObject["entry"]?.jsonPrimitive?.content)
        val saved = tools.call("flai_save_pipeline", jsonObject("pipelineFile" to "review.flai.yaml", "pipeline" to pipeline))
        assertFalse("${saved.structuredContent}", saved.isError == true)
        assertTrue(temporary.root.resolve(".flai/review.flai.yaml").isFile)
        val loaded = tools.call("flai_get_pipeline", jsonObject("pipelineFile" to "review.flai.yaml"))
        assertEquals(saved.structuredContent?.get("revision"), loaded.structuredContent?.get("revision"))
        val progress = mutableListOf<Int>()
        val result = tools.call("flai_run_pipeline", jsonObject(
            "pipelineFile" to "review.flai.yaml", "inputs" to mapOf("query" to "hello", "count" to 3, "enabled" to true, "details" to mapOf("value" to 2)), "includeTrace" to true,
        )) { count, _ -> progress.add(count) }
        assertFalse("${result.structuredContent}", result.isError == true)
        assertEquals(JsonPrimitive("hello"), result.structuredContent?.get("outputs")?.jsonObject?.get("answer"))
        assertEquals(JsonPrimitive(3), result.structuredContent?.get("outputs")?.jsonObject?.get("count"))
        assertEquals(JsonPrimitive(true), result.structuredContent?.get("outputs")?.jsonObject?.get("enabled"))
        assertEquals(listOf(1, 2), progress)
        assertEquals(2, result.structuredContent?.get("trace")?.jsonArray?.size)
    }

    @Test
    fun `reports malformed files invalid graphs unknown fields and conflicts without writing`(): Unit = runBlocking {
        val tools = tools()
        temporary.newFolder(".flai").resolve("broken.yaml").writeText("not: [valid")
        val listed = tools.call("flai_list_pipelines", jsonObject())
        assertTrue(listed.structuredContent?.get("pipelines")?.jsonArray?.single()?.jsonObject?.containsKey("error") == true)
        assertTrue(tools.call("flai_create_pipeline", jsonObject("id" to "test", "name" to "Test", "typo" to true)).isError == true)
        val invalid = jsonObject("id" to "test", "name" to "Test", "entry" to "missing", "gates" to mapOf("finish" to mapOf("type" to "output")), "edges" to emptyList<Any>())
        val saved = tools.call("flai_save_pipeline", jsonObject("pipelineFile" to "invalid.yaml", "pipeline" to invalid))
        assertEquals(JsonPrimitive("validation_failed"), saved.structuredContent?.get("error"))
        assertFalse(temporary.root.resolve(".flai/invalid.yaml").exists())
        assertThrows(IllegalArgumentException::class.java) {
            SchemaValidator.validate(jsonObject("type" to "bash", "command" to "hello", "timeoutSeconds" to 1.5), PipelineSchemas.gateDefinition)
        }
    }
}
