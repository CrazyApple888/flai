package me.drew.flai.infrastructure.pipeline

import com.google.gson.GsonBuilder
import me.drew.flai.domain.model.BashGate
import me.drew.flai.domain.model.GateId
import me.drew.flai.domain.model.LlmEndpointConfig
import me.drew.flai.domain.model.LlmGate
import me.drew.flai.domain.model.Pipeline
import me.drew.flai.domain.model.PipelineId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.yaml.snakeyaml.resolver.Resolver

class YamlPipelineDraftRoundTripTest {
    private val codec = YamlPipelineCodec(
        parserFactory = ::YamlPipelineParser,
        serializer = YamlPipelineSerializer(
            scalarResolver = Resolver(),
            jsonSerializer = GsonBuilder().serializeNulls().create(),
        ),
    )

    @Test
    fun `preserves empty draft collections`() {
        val pipeline = Pipeline(PipelineId("draft"), "Draft", gates = emptyMap(), edges = emptyList(), entryGateId = GateId("start"))
        assertEquals(pipeline, codec.parse(codec.serialize(pipeline)))
    }

    @Test
    fun `preserves exact multiline content and YAML-sensitive text`() {
        val contents = listOf("first\nsecond", "first\nsecond\n", "first\nsecond\n\n", "  indented\nend", "tab\tvalue", "first\r\nsecond", "*alias", "2026-11-29", "0x10", "1_000", "]bracket")
        for (content in contents) {
            val gate = BashGate(GateId("command"), content, content)
            val pipeline = Pipeline(PipelineId("draft"), content, gates = mapOf(gate.id to gate), edges = emptyList(), entryGateId = gate.id)
            assertEquals(content, pipeline, codec.parse(codec.serialize(pipeline)))
        }
    }

    @Test
    fun `preserves nested LLM parameters and explicit null values`() {
        val gate = LlmGate(
            GateId("model"), "Model", "Answer",
            endpointConfig = LlmEndpointConfig("https://example.com", "key", "model", params = mapOf(
                "response_format" to mapOf("type" to "json_schema", "schema" to mapOf("required" to listOf("answer"), "default" to null)),
            )),
        )
        val pipeline = Pipeline(PipelineId("nested"), "Nested", gates = mapOf(gate.id to gate), edges = emptyList(), entryGateId = gate.id)
        assertEquals(pipeline, codec.parse(codec.serialize(pipeline)))
    }
}
