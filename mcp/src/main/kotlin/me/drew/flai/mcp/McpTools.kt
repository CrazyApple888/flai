package me.drew.flai.mcp

import io.modelcontextprotocol.kotlin.sdk.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.TextContent
import io.modelcontextprotocol.kotlin.sdk.Tool
import io.modelcontextprotocol.kotlin.sdk.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.drew.flai.domain.model.InputGate
import me.drew.flai.domain.model.Pipeline
import me.drew.flai.domain.model.PipelineId
import me.drew.flai.domain.model.inputPorts
import me.drew.flai.domain.model.outputPorts
import me.drew.flai.domain.port.PipelineConflictException
import me.drew.flai.domain.port.StandaloneRuntime
import me.drew.flai.domain.port.ToolSchemaProperty
import me.drew.flai.domain.service.ExecutionEvent
import me.drew.flai.domain.service.PipelineValidationException
import me.drew.flai.domain.service.PipelineValidator
import me.drew.flai.domain.service.ValidationIssue
import me.drew.flai.mcp.adapter.PipelineDefinitionCodec
import me.drew.flai.mcp.schema.PipelineSchemas
import me.drew.flai.mcp.schema.SchemaValidator
import me.drew.flai.mcp.schema.jsonObject
import me.drew.flai.mcp.schema.optionalString
import me.drew.flai.mcp.schema.string
import me.drew.flai.mcp.schema.toValue
import me.drew.flai.usecase.BuildPipelineUseCase
import me.drew.flai.usecase.ExecutePipelineUseCase
import me.drew.flai.usecase.InspectPipelinesUseCase
import me.drew.flai.usecase.PipelineInspection
import me.drew.flai.usecase.SavePipelineUseCase

class McpTools(
    private val inspect: InspectPipelinesUseCase,
    private val build: BuildPipelineUseCase,
    private val save: SavePipelineUseCase,
    private val execute: ExecutePipelineUseCase,
    private val definitions: PipelineDefinitionCodec,
    private val validator: PipelineValidator,
    private val runtime: StandaloneRuntime,
) {
    data class Descriptor(val name: String, val description: String, val schema: JsonObject, val readOnly: Boolean = true)

    val descriptors: List<Descriptor> = listOf(
        Descriptor("flai_list_pipelines", "List .flai pipeline files, input schemas, and validation/load errors.", fields()),
        Descriptor("flai_get_pipeline", "Read a pipeline's JSON definition, original YAML, revision, and validation issues.", fields(
            mapOf("pipelineFile" to PipelineSchemas.string), listOf("pipelineFile"),
        )),
        Descriptor("flai_describe_gate_types", "Get gate JSON schemas, examples and port names. Use before building pipelines.", fields(
            mapOf("type" to PipelineSchemas.choices(*PipelineSchemas.gateTypes.keys.toTypedArray())),
        )),
        Descriptor("flai_list_tools", "Describe tools available to tool/LLM gates in this standalone runtime.", fields()),
        Descriptor("flai_create_pipeline", "Build an unsaved input-to-output pipeline. Returns a definition for edit/validate/save.", fields(
            mapOf("id" to PipelineSchemas.string, "name" to PipelineSchemas.string, "description" to PipelineSchemas.string), listOf("id", "name"),
        )),
        Descriptor("flai_edit_pipeline", "Apply an atomic batch of graph edits to a JSON pipeline. Returns an unsaved definition and issues; incomplete drafts are allowed. replace_gate replaces the whole gate.", fields(
            mapOf("pipeline" to PipelineSchemas.pipeline, "operations" to PipelineSchemas.array(PipelineSchemas.operation)), listOf("pipeline", "operations"),
        )),
        Descriptor("flai_validate_pipeline", "Validate an unsaved JSON pipeline using flai's core validator.", fields(
            mapOf("pipeline" to PipelineSchemas.pipeline), listOf("pipeline"),
        )),
        Descriptor("flai_save_pipeline", "Validate and save a pipeline in .flai. New files are create-only. Replacements require expectedRevision from get_pipeline. Normalizes YAML formatting.", fields(
            mapOf("pipeline" to PipelineSchemas.pipeline, "pipelineFile" to PipelineSchemas.string, "expectedRevision" to PipelineSchemas.string),
            listOf("pipeline", "pipelineFile"),
        ), readOnly = false),
        Descriptor("flai_run_pipeline", "Run a saved pipeline. May execute shell commands, write files, or call external LLMs. Returns outputs and status; cancellation stops execution.", fields(
            mapOf(
                "pipelineFile" to PipelineSchemas.string, "inputs" to jsonObject("type" to "object"),
                "workingDirectory" to PipelineSchemas.string,
                "timeoutSeconds" to jsonObject("type" to "integer", "minimum" to 1, "maximum" to 86400, "default" to 600),
                "includeTrace" to PipelineSchemas.boolean,
            ), listOf("pipelineFile"),
        ), readOnly = false),
    )

    fun register(server: Server, progress: suspend (JsonObject, Int, String) -> Unit) {
        descriptors.forEach { descriptor ->
            val properties = descriptor.schema["properties"] as JsonObject
            val required = (descriptor.schema["required"] as? JsonArray)?.map { it.jsonPrimitive.content }
            server.addTool(
                name = descriptor.name, description = descriptor.description,
                inputSchema = Tool.Input(properties = properties, required = required),
                toolAnnotations = ToolAnnotations(
                    title = descriptor.name,
                    readOnlyHint = descriptor.readOnly, destructiveHint = !descriptor.readOnly,
                    idempotentHint = descriptor.readOnly, openWorldHint = descriptor.name == "flai_run_pipeline",
                ),
            ) { request ->
                call(request.name, request.arguments) { count, message -> progress(request._meta, count, message) }
            }
        }
    }

    suspend fun call(
        name: String,
        arguments: JsonObject,
        progress: suspend (Int, String) -> Unit = { _, _ -> },
    ): CallToolResult {
        return try {
            val descriptor = descriptors.firstOrNull { it.name == name }
                ?: throw IllegalArgumentException("Unknown tool '$name'")
            SchemaValidator.validate(arguments, descriptor.schema)
            val result = when (name) {
                "flai_list_pipelines" -> jsonObject("pipelines" to inspect.list().map { inspection(it, includeDefinition = false) })
                "flai_get_pipeline" -> inspection(inspect.load(arguments.string("pipelineFile")), includeDefinition = true)
                "flai_describe_gate_types" -> describeGates(arguments.optionalString("type"))
                "flai_list_tools" -> describeTools()
                "flai_create_pipeline" -> document(build.create(
                    PipelineId(arguments.string("id")), arguments.string("name"), arguments.optionalString("description") ?: "",
                ))
                "flai_edit_pipeline" -> document(build.edit(
                    definitions.parse(arguments["pipeline"] as JsonObject), definitions.operations(arguments["operations"] as JsonArray),
                ))
                "flai_validate_pipeline" -> {
                    val issues = validator.collectIssues(definitions.parse(arguments["pipeline"] as JsonObject))
                    jsonObject("valid" to issues.isEmpty(), "issues" to issues.map(::issue))
                }
                "flai_save_pipeline" -> {
                    val snapshot = save.invoke(
                        arguments.string("pipelineFile"), definitions.parse(arguments["pipeline"] as JsonObject), arguments.optionalString("expectedRevision"),
                    )
                    jsonObject("pipelineFile" to snapshot.pipelineFile, "revision" to snapshot.revision, "yaml" to snapshot.content)
                }
                "flai_run_pipeline" -> run(arguments, progress)
                else -> throw IllegalArgumentException("Unknown tool '$name'")
            }
            response(result, result["status"]?.jsonPrimitive?.content in listOf("failed", "timed_out"))
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: PipelineValidationException) {
            response(jsonObject("error" to "validation_failed", "issues" to exception.issues.map(::issue)), true)
        } catch (exception: PipelineConflictException) {
            response(jsonObject("error" to "conflict", "message" to exception.message), true)
        } catch (exception: IllegalArgumentException) {
            response(jsonObject("error" to "invalid_arguments", "message" to exception.message), true)
        } catch (exception: Exception) {
            response(jsonObject("error" to "operation_failed", "message" to (exception.message ?: "Operation failed")), true)
        }
    }

    private fun document(pipeline: Pipeline): JsonObject {
        val issues = validator.collectIssues(pipeline)
        return jsonObject(
            "pipeline" to definitions.definition(pipeline), "yaml" to definitions.yaml(pipeline),
            "valid" to issues.isEmpty(), "issues" to issues.map(::issue),
        )
    }

    private fun inspection(inspection: PipelineInspection, includeDefinition: Boolean): JsonObject {
        val pipeline = inspection.pipeline
        val properties = linkedMapOf<String, Any?>(
            "pipelineFile" to inspection.pipelineFile, "revision" to inspection.revision,
            "valid" to (inspection.error == null && inspection.issues.isEmpty()), "issues" to inspection.issues.map(::issue),
        )
        if (inspection.error != null) {
            properties["error"] = inspection.error
        }
        if (pipeline != null) {
            properties["id"] = pipeline.id.value
            properties["name"] = pipeline.name
            properties["description"] = pipeline.description
            properties["inputs"] = (pipeline.gates[pipeline.entryGateId] as? InputGate)?.inputSchema?.map { field ->
                mapOf("name" to field.name, "type" to field.type.name, "required" to field.required, "default" to field.default)
            } ?: emptyList<Any>()
            if (includeDefinition) {
                properties["pipeline"] = definitions.definition(pipeline)
                properties["yaml"] = inspection.yaml
            }
        }
        return me.drew.flai.mcp.schema.jsonValue(properties) as JsonObject
    }

    private fun describeGates(type: String?): JsonObject = jsonObject("gateTypes" to PipelineSchemas.gateTypes
        .filterKeys { type == null || it == type }.map { (name, schema) ->
            val example = PipelineSchemas.examples.getValue(name)
            val gate = definitions.gate("example", example)
            jsonObject("type" to name, "schema" to schema, "example" to example, "inputPorts" to gate.inputPorts(), "outputPorts" to gate.outputPorts())
        })

    private fun describeTools(): JsonObject = jsonObject("tools" to runtime.tools(".").map { tool ->
        jsonObject("name" to tool.name, "description" to tool.description, "inputSchema" to jsonObject(
            "type" to "object", "properties" to tool.inputSchema.properties.mapValues { propertySchema(it.value) }, "required" to tool.inputSchema.required,
        ))
    })

    private fun propertySchema(property: ToolSchemaProperty): JsonObject {
        val properties = mutableMapOf<String, Any?>("type" to property.type.name.lowercase(), "description" to property.description)
        property.items?.let { properties["items"] = propertySchema(it) }
        return me.drew.flai.mcp.schema.jsonValue(properties) as JsonObject
    }

    private suspend fun run(arguments: JsonObject, progress: suspend (Int, String) -> Unit): JsonObject {
        val inspection = inspect.load(arguments.string("pipelineFile"))
        val pipeline = inspection.pipeline ?: throw IllegalStateException("Pipeline could not be loaded")
        val inputs = (arguments["inputs"] as? JsonObject)?.mapValues { it.value.toValue() } ?: emptyMap()
        require(inputs.values.none { it == null }) { "Top-level pipeline inputs cannot be null" }
        val timeoutSeconds = arguments["timeoutSeconds"]?.jsonPrimitive?.intOrNull ?: 600
        val includeTrace = arguments["includeTrace"]?.jsonPrimitive?.booleanOrNull ?: false
        val trace = mutableListOf<JsonObject>()
        var completedGates = 0
        var currentGateId: String? = null
        var outcome = jsonObject("status" to "failed", "error" to "Pipeline produced no result")
        val started = System.nanoTime()
        val finished = withTimeoutOrNull(timeoutSeconds * 1000L) {
            execute.invoke(pipeline, inputs, arguments.optionalString("workingDirectory") ?: ".").collect { event ->
                when (event) {
                    is ExecutionEvent.GateStarted -> {
                        currentGateId = event.gateId
                    }
                    is ExecutionEvent.GateCompleted -> {
                        completedGates += 1
                        if (includeTrace && trace.size < 1000) {
                            trace += jsonObject(
                                "gateId" to event.entry.gateId.value, "status" to event.entry.status.name.lowercase(), "durationMilliseconds" to event.entry.durationMs,
                            )
                        }
                        progress(completedGates, "Gate ${event.entry.gateId.value}: ${event.entry.status.name.lowercase()}")
                    }
                    is ExecutionEvent.ToolCompleted -> Unit
                    is ExecutionEvent.PipelineCompleted -> {
                        outcome = jsonObject("status" to "completed", "outputs" to event.outputs)
                    }
                    is ExecutionEvent.PipelineFailed -> {
                        // Execution errors may contain rendered commands or credential-bearing context. Return a safe summary.
                        outcome = jsonObject("status" to "failed", "error" to "Pipeline execution failed", "errorType" to event.error::class.simpleName, "gateId" to currentGateId)
                    }
                }
            }
            true
        }
        if (finished == null) {
            outcome = jsonObject("status" to "timed_out", "error" to "Pipeline exceeded $timeoutSeconds seconds", "gateId" to currentGateId)
        }
        val properties = outcome.toMutableMap()
        properties["durationMilliseconds"] = me.drew.flai.mcp.schema.jsonValue((System.nanoTime() - started) / 1_000_000)
        if (includeTrace) {
            properties["trace"] = JsonArray(trace)
            properties["traceTruncated"] = me.drew.flai.mcp.schema.jsonValue(completedGates > trace.size)
        }
        return JsonObject(properties)
    }

    private fun issue(issue: ValidationIssue): JsonObject = jsonObject(
        "scope" to issue.scope.name.lowercase(), "gateId" to issue.gateId, "field" to issue.field, "message" to issue.message,
    )

    private fun response(result: JsonObject, isError: Boolean): CallToolResult = CallToolResult(
        content = listOf(TextContent(result.toString())), structuredContent = result, isError = isError,
    )

    private fun fields(properties: Map<String, JsonObject> = emptyMap(), required: List<String> = emptyList()): JsonObject =
        PipelineSchemas.fields(properties, required)
}
