package me.drew.flai.mcp.schema

import kotlinx.serialization.json.JsonObject

object PipelineSchemas {
    val string = jsonObject("type" to "string")
    val boolean = jsonObject("type" to "boolean")
    val stringMap = jsonObject("type" to "object", "additionalProperties" to string)
    val stringArray = array(string)

    fun array(items: JsonObject): JsonObject = jsonObject("type" to "array", "items" to items)

    fun choices(vararg values: String): JsonObject = jsonObject("type" to "string", "enum" to values.toList())

    fun fields(properties: Map<String, JsonObject>, required: List<String> = emptyList()): JsonObject = jsonObject(
        "type" to "object", "properties" to properties, "required" to required, "additionalProperties" to false,
    )

    private fun gate(type: String, properties: Map<String, JsonObject>, required: List<String> = emptyList()): JsonObject = fields(
        linkedMapOf("type" to choices(type), "label" to string, "faultTolerant" to boolean) + properties,
        listOf("type") + required,
    )

    private val inputField = fields(
        mapOf("name" to string, "type" to choices("STRING", "NUMBER", "BOOLEAN", "JSON"), "required" to boolean, "default" to string),
        listOf("name", "type"),
    )
    private val endpoint = fields(
        mapOf(
            "url" to string, "model" to string, "credentialId" to string, "apiKeyVar" to string,
            "provider" to choices("openai", "anthropic"), "params" to jsonObject("type" to "object"),
        ), listOf("url", "model"),
    )
    private val condition = jsonObject("oneOf" to listOf(
        fields(mapOf("type" to choices("always")), listOf("type")),
        fields(mapOf(
            "type" to choices("comparison"), "variable" to string,
            "op" to choices("EQ", "NEQ", "GT", "GTE", "LT", "LTE", "CONTAINS", "STARTS_WITH"), "value" to string,
        ), listOf("type", "variable", "op", "value")),
        fields(mapOf("type" to choices("switch"), "variable" to string, "values" to stringArray), listOf("type", "variable", "values")),
    ))
    private val positiveInteger = jsonObject("type" to "integer", "minimum" to 1, "maximum" to Int.MAX_VALUE)

    val gateTypes: Map<String, JsonObject> = linkedMapOf(
        "input" to gate("input", mapOf("schema" to array(inputField))),
        "output" to gate("output", mapOf("outputMapping" to stringMap)),
        "llm" to gate("llm", mapOf(
            "promptTemplate" to string, "skills" to stringArray, "inputMapping" to stringMap, "outputMapping" to stringMap,
            "endpoint" to endpoint, "tools" to stringArray, "maxToolRounds" to positiveInteger,
        ), listOf("promptTemplate", "endpoint")),
        "logic" to gate("logic", mapOf(
            "branches" to array(fields(mapOf("port" to string, "condition" to condition), listOf("port", "condition"))),
            "defaultPort" to string,
        )),
        "tool" to gate("tool", mapOf("tool" to string, "inputMapping" to stringMap, "outputMapping" to stringMap), listOf("tool")),
        "bash" to gate("bash", mapOf(
            "command" to string, "workingDirectory" to string, "environment" to stringMap,
            "timeoutSeconds" to positiveInteger, "failOnNonZeroExit" to boolean, "outputMapping" to stringMap,
        ), listOf("command")),
        "read-file" to gate("read-file", mapOf("path" to string, "outputKey" to string), listOf("path")),
        "write-file" to gate("write-file", mapOf(
            "path" to string, "contentKey" to string, "mode" to choices("overwrite", "append", "fail-if-exists"),
        ), listOf("path", "contentKey")),
    )
    val gateDefinition = jsonObject("oneOf" to gateTypes.values.toList())
    val edge = fields(mapOf("from" to string, "to" to string, "fromPort" to string, "toPort" to string), listOf("from", "to"))
    val pipeline = fields(mapOf(
        "id" to string, "name" to string, "description" to string, "entry" to string,
        "gates" to jsonObject("type" to "object", "additionalProperties" to gateDefinition), "edges" to array(edge),
    ), listOf("id", "name", "entry", "gates", "edges"))

    val operation = jsonObject("oneOf" to listOf(
        fields(mapOf("operation" to choices("add_gate", "replace_gate"), "gateId" to string, "gate" to gateDefinition), listOf("operation", "gateId", "gate")),
        fields(mapOf("operation" to choices("remove_gate"), "gateId" to string, "removeEdges" to boolean), listOf("operation", "gateId")),
        fields(mapOf("operation" to choices("rename_gate"), "gateId" to string, "newGateId" to string), listOf("operation", "gateId", "newGateId")),
        fields(mapOf("operation" to choices("connect", "disconnect"), "edge" to edge), listOf("operation", "edge")),
        fields(mapOf("operation" to choices("set_entry"), "gateId" to string), listOf("operation", "gateId")),
        fields(mapOf("operation" to choices("set_metadata"), "id" to string, "name" to string, "description" to string), listOf("operation")),
    ))

    val examples: Map<String, JsonObject> = linkedMapOf(
        "input" to jsonObject("type" to "input", "schema" to listOf(mapOf("name" to "query", "type" to "STRING", "required" to true))),
        "output" to jsonObject("type" to "output", "outputMapping" to mapOf("answer" to "answer")),
        "llm" to jsonObject("type" to "llm", "promptTemplate" to "Answer: {{query}}", "endpoint" to mapOf(
            "url" to "https://api.openai.com/v1/chat/completions", "model" to "your-model", "credentialId" to "openai",
        ), "outputMapping" to mapOf("response" to "answer")),
        "logic" to jsonObject("type" to "logic", "branches" to listOf(mapOf("port" to "yes", "condition" to mapOf("type" to "always")))),
        "tool" to jsonObject("type" to "tool", "tool" to "ide.readFile", "inputMapping" to mapOf("path" to "file")),
        "bash" to jsonObject("type" to "bash", "command" to "printf 'hello'", "outputMapping" to mapOf("stdout" to "answer")),
        "read-file" to jsonObject("type" to "read-file", "path" to "README.md", "outputKey" to "content"),
        "write-file" to jsonObject("type" to "write-file", "path" to "result.txt", "contentKey" to "answer", "mode" to "overwrite"),
    )
}
