package me.drew.flai.infrastructure.pipeline

import com.google.gson.GsonBuilder
import me.drew.flai.domain.model.*
import me.drew.flai.domain.port.PipelineLoadException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.yaml.snakeyaml.resolver.Resolver

class YamlPipelineSerializerTest {

    private val parser = YamlPipelineParser()
    private val serializer = YamlPipelineSerializer(
        scalarResolver = Resolver(),
        jsonSerializer = GsonBuilder().serializeNulls().create(),
    )

    private fun roundTrip(pipeline: Pipeline): Pipeline {
        val yaml = serializer.serialize(pipeline)
        return parser.parse(yaml)
    }

    private fun minimalPipeline(
        gates: Map<GateId, Gate>,
        edges: List<PipelineEdge> = emptyList(),
        entryGateId: GateId = gates.keys.first(),
    ) = Pipeline(
        id = PipelineId("test-pipeline"),
        name = "Test Pipeline",
        description = "",
        gates = gates,
        edges = edges,
        entryGateId = entryGateId,
    )

    @Test
    fun `round-trip InputGate with inputSchema`() {
        val gate = InputGate(
            id = GateId("start"),
            label = "Start",
            inputSchema = listOf(
                InputField("query", FieldType.STRING, required = true),
                InputField("count", FieldType.NUMBER, required = false, default = "10"),
            ),
        )
        val pipeline = minimalPipeline(mapOf(GateId("start") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("start")] as InputGate
        assertEquals(gate.inputSchema, parsed.inputSchema)
    }

    @Test
    fun `round-trip OutputGate with outputMapping`() {
        val gate = OutputGate(
            id = GateId("end"),
            label = "End",
            outputMapping = mapOf("result" to "ctx_result"),
        )
        val pipeline = minimalPipeline(mapOf(GateId("end") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("end")] as OutputGate
        assertEquals(gate.outputMapping, parsed.outputMapping)
    }

    @Test
    fun `round-trip LlmGate with single-line promptTemplate`() {
        val gate = LlmGate(
            id = GateId("llm1"),
            label = "LLM",
            promptTemplate = "Answer this: {{question}}",
            endpointConfig = LlmEndpointConfig(
                url = "https://api.anthropic.com/v1/messages",
                credentialId = "my-key",
                model = "claude-sonnet-4-6",
            ),
        )
        val pipeline = minimalPipeline(mapOf(GateId("llm1") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("llm1")] as LlmGate
        assertEquals(gate.promptTemplate, parsed.promptTemplate)
        assertEquals(gate.endpointConfig, parsed.endpointConfig)
    }

    @Test
    fun `round-trip LlmGate with multi-line promptTemplate preserved as literal block`() {
        val multilinePrompt = "You are an assistant.\n\nAnswer the question:\n{{question}}"
        val gate = LlmGate(
            id = GateId("llm1"),
            label = "LLM",
            promptTemplate = multilinePrompt,
            endpointConfig = LlmEndpointConfig(
                url = "https://api.anthropic.com/v1/messages",
                credentialId = "my-key",
                model = "claude-sonnet-4-6",
            ),
        )
        val pipeline = minimalPipeline(mapOf(GateId("llm1") to gate))
        val yaml = serializer.serialize(pipeline)
        assertTrue("YAML should contain literal block indicator '|'", yaml.contains("promptTemplate: |"))
        val result = parser.parse(yaml)
        val parsed = result.gates[GateId("llm1")] as LlmGate
        assertEquals(multilinePrompt, parsed.promptTemplate.trimEnd('\n'))
    }

    @Test
    fun `round-trip LlmGate with skills and inputMapping and custom outputMapping`() {
        val gate = LlmGate(
            id = GateId("llm1"),
            label = "LLM",
            promptTemplate = "Do it",
            skills = listOf(".flai/skills/persona.md"),
            inputMapping = mapOf("q" to "query"),
            outputMapping = mapOf("ans" to "answer"),
            endpointConfig = LlmEndpointConfig(
                url = "https://api.example.com",
                credentialId = "cred",
                model = "model-x",
                params = mapOf("temperature" to 0.7),
            ),
        )
        val pipeline = minimalPipeline(mapOf(GateId("llm1") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("llm1")] as LlmGate
        assertEquals(gate.skills, parsed.skills)
        assertEquals(gate.inputMapping, parsed.inputMapping)
        assertEquals(gate.outputMapping, parsed.outputMapping)
        assertEquals(gate.endpointConfig.params["temperature"].toString(), parsed.endpointConfig.params["temperature"].toString())
    }

    @Test
    fun `round-trip LlmGate preserves non-default tool settings`() {
        val gate = LlmGate(
            id = GateId("llm1"),
            label = "LLM",
            promptTemplate = "Do it",
            endpointConfig = LlmEndpointConfig(
                url = "https://api.anthropic.com/v1/messages",
                credentialId = "cred",
                model = "claude",
                provider = LlmProvider.ANTHROPIC,
            ),
            tools = listOf("ide.readFile"),
            maxToolRounds = 3,
        )
        val parsed = roundTrip(minimalPipeline(mapOf(GateId("llm1") to gate))).gates[GateId("llm1")] as LlmGate

        assertEquals(gate.endpointConfig.provider, parsed.endpointConfig.provider)
        assertEquals(gate.tools, parsed.tools)
        assertEquals(gate.maxToolRounds, parsed.maxToolRounds)
    }

    @Test
    fun `legacy Anthropic endpoint without provider infers Anthropic`() {
        val yaml = """
            id: test
            name: Test
            entry: llm
            gates:
              llm:
                type: llm
                promptTemplate: hello
                endpoint:
                  url: https://api.anthropic.com/v1/messages
                  credentialId: key
                  model: claude
            edges: []
        """.trimIndent()

        val parsed = parser.parse(yaml).gates[GateId("llm")] as LlmGate

        assertEquals(LlmProvider.ANTHROPIC, parsed.endpointConfig.provider)
    }

    @Test
    fun `round-trip LlmGate default outputMapping omitted in YAML`() {
        val gate = LlmGate(
            id = GateId("llm1"),
            label = "LLM",
            promptTemplate = "Do it",
            outputMapping = mapOf("response" to "response"),
            endpointConfig = LlmEndpointConfig(
                url = "https://api.example.com",
                credentialId = "cred",
                model = "model",
            ),
        )
        val pipeline = minimalPipeline(mapOf(GateId("llm1") to gate))
        val yaml = serializer.serialize(pipeline)
        // The default outputMapping should not be written to YAML
        assertTrue("Default outputMapping should not appear in YAML", !yaml.contains("outputMapping"))
        val result = parser.parse(yaml)
        val parsed = result.gates[GateId("llm1")] as LlmGate
        assertEquals(gate.outputMapping, parsed.outputMapping)
    }

    @Test
    fun `round-trip LogicGate with comparison branch`() {
        val gate = LogicGate(
            id = GateId("branch"),
            label = "Branch",
            branches = listOf(
                Branch(
                    port = "high",
                    condition = BranchCondition.Comparison("score", ComparisonOp.GTE, "80"),
                ),
            ),
            defaultPort = "default",
        )
        val pipeline = minimalPipeline(mapOf(GateId("branch") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("branch")] as LogicGate
        assertEquals(gate.branches, parsed.branches)
        assertEquals(gate.defaultPort, parsed.defaultPort)
    }

    @Test
    fun `round-trip LogicGate with switch branch`() {
        val gate = LogicGate(
            id = GateId("branch"),
            label = "Branch",
            branches = listOf(
                Branch(
                    port = "case-a",
                    condition = BranchCondition.SwitchCase("env", listOf("prod", "staging")),
                ),
            ),
            defaultPort = "other",
        )
        val pipeline = minimalPipeline(mapOf(GateId("branch") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("branch")] as LogicGate
        assertEquals(gate.branches, parsed.branches)
    }

    @Test
    fun `round-trip LogicGate with always branch`() {
        val gate = LogicGate(
            id = GateId("branch"),
            label = "Branch",
            branches = listOf(
                Branch(port = "always-out", condition = BranchCondition.Always),
            ),
            defaultPort = "default",
        )
        val pipeline = minimalPipeline(mapOf(GateId("branch") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("branch")] as LogicGate
        assertEquals("always-out", parsed.branches[0].port)
        assertEquals(BranchCondition.Always, parsed.branches[0].condition)
    }

    @Test
    fun `round-trip ToolGate`() {
        val gate = ToolGate(
            id = GateId("tool1"),
            label = "Tool",
            toolName = "FileReadTool",
            inputMapping = mapOf("p" to "path"),
            outputMapping = mapOf("out" to "content"),
        )
        val pipeline = minimalPipeline(mapOf(GateId("tool1") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("tool1")] as ToolGate
        assertEquals(gate.toolName, parsed.toolName)
        assertEquals(gate.inputMapping, parsed.inputMapping)
        assertEquals(gate.outputMapping, parsed.outputMapping)
    }

    @Test
    fun `parse minimal BashGate with defaults`() {
        val yaml = """
            id: bash-pipeline
            name: Bash Pipeline
            entry: run
            gates:
              run:
                type: bash
                command: printf hello
            edges: []
        """.trimIndent()

        val pipeline = parser.parse(yaml)
        val gate = pipeline.gates[GateId("run")] as BashGate
        assertEquals("run", gate.label)
        assertEquals("printf hello", gate.command)
        assertEquals(".", gate.workingDirectory)
        assertEquals(emptyMap<String, String>(), gate.environment)
        assertEquals(120, gate.timeoutSeconds)
        assertEquals(true, gate.failOnNonZeroExit)
        assertEquals(emptyMap<String, String>(), gate.outputMapping)
    }

    @Test
    fun `round-trip BashGate with all optional fields`() {
        val gate = BashGate(
            id = GateId("bash1"),
            label = "Run Tests",
            command = "./gradlew test --tests {{test_class}}",
            workingDirectory = "app",
            environment = mapOf("FLAI_RUN_ID" to "{{run_id}}"),
            timeoutSeconds = 300,
            failOnNonZeroExit = false,
            outputMapping = mapOf("stdout" to "test_stdout", "exitCode" to "test_exit_code"),
        )
        val pipeline = minimalPipeline(mapOf(GateId("bash1") to gate))

        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("bash1")] as BashGate
        assertEquals(gate, parsed)
    }

    @Test
    fun `round-trip BashGate omits default fields`() {
        val gate = BashGate(
            id = GateId("bash1"),
            label = "Bash",
            command = "printf hello",
        )
        val pipeline = minimalPipeline(mapOf(GateId("bash1") to gate))

        val yaml = serializer.serialize(pipeline)
        assertTrue(!yaml.contains("workingDirectory"))
        assertTrue(!yaml.contains("environment"))
        assertTrue(!yaml.contains("timeoutSeconds"))
        assertTrue(!yaml.contains("failOnNonZeroExit"))
        assertTrue(!yaml.contains("outputMapping"))
        val parsed = parser.parse(yaml).gates[GateId("bash1")] as BashGate
        assertEquals(gate, parsed)
    }

    @Test
    fun `parse BashGate rejects missing command`() {
        assertPipelineLoadFails(
            """
            id: p
            name: P
            entry: run
            gates:
              run:
                type: bash
            edges: []
            """.trimIndent(),
            "command",
        )
    }

    @Test
    fun `parse BashGate rejects invalid field types`() {
        assertPipelineLoadFails(bashYaml("command: 123"), "command")
        assertPipelineLoadFails(bashYaml("command: 'printf ok'\nenvironment:\n  FOO: 123"), "environment.FOO")
        assertPipelineLoadFails(bashYaml("command: 'printf ok'\nenvironment: 'FOO=bar'"), "environment")
        assertPipelineLoadFails(bashYaml("command: 'printf ok'\ntimeoutSeconds: 0"), "timeoutSeconds")
        assertPipelineLoadFails(bashYaml("command: 'printf ok'\nfailOnNonZeroExit: 1"), "failOnNonZeroExit")
    }

    @Test
    fun `round-trip ReadFileGate with default outputKey omitted`() {
        val gate = ReadFileGate(
            id = GateId("read1"),
            label = "Read",
            path = "/some/file.txt",
            outputKey = "content",
        )
        val pipeline = minimalPipeline(mapOf(GateId("read1") to gate))
        val yaml = serializer.serialize(pipeline)
        assertTrue("Default outputKey should not appear in YAML", !yaml.contains("outputKey"))
        val result = parser.parse(yaml)
        val parsed = result.gates[GateId("read1")] as ReadFileGate
        assertEquals(gate.path, parsed.path)
        assertEquals(gate.outputKey, parsed.outputKey)
    }

    @Test
    fun `round-trip ReadFileGate with non-default outputKey`() {
        val gate = ReadFileGate(
            id = GateId("read1"),
            label = "Read",
            path = "/some/file.txt",
            outputKey = "file_body",
        )
        val pipeline = minimalPipeline(mapOf(GateId("read1") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("read1")] as ReadFileGate
        assertEquals("file_body", parsed.outputKey)
    }

    @Test
    fun `round-trip WriteFileGate with default mode omitted`() {
        val gate = WriteFileGate(
            id = GateId("write1"),
            label = "Write",
            path = "/out/file.txt",
            contentKey = "content",
            mode = WriteMode.OVERWRITE,
        )
        val pipeline = minimalPipeline(mapOf(GateId("write1") to gate))
        val yaml = serializer.serialize(pipeline)
        assertTrue("Default mode should not appear in YAML", !yaml.contains("mode:"))
        val result = parser.parse(yaml)
        val parsed = result.gates[GateId("write1")] as WriteFileGate
        assertEquals(WriteMode.OVERWRITE, parsed.mode)
    }

    @Test
    fun `round-trip WriteFileGate with append mode`() {
        val gate = WriteFileGate(
            id = GateId("write1"),
            label = "Write",
            path = "/out/file.txt",
            contentKey = "content",
            mode = WriteMode.APPEND,
        )
        val pipeline = minimalPipeline(mapOf(GateId("write1") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("write1")] as WriteFileGate
        assertEquals(WriteMode.APPEND, parsed.mode)
    }

    @Test
    fun `round-trip WriteFileGate with fail-if-exists mode`() {
        val gate = WriteFileGate(
            id = GateId("write1"),
            label = "Write",
            path = "/out/file.txt",
            contentKey = "content",
            mode = WriteMode.FAIL_IF_EXISTS,
        )
        val pipeline = minimalPipeline(mapOf(GateId("write1") to gate))
        val result = roundTrip(pipeline)
        val parsed = result.gates[GateId("write1")] as WriteFileGate
        assertEquals(WriteMode.FAIL_IF_EXISTS, parsed.mode)
    }

    @Test
    fun `edge with default ports omits fromPort and toPort`() {
        val g1 = InputGate(id = GateId("g1"), label = "G1")
        val g2 = OutputGate(id = GateId("g2"), label = "G2")
        val edge = PipelineEdge(from = GateId("g1"), to = GateId("g2"))
        val pipeline = Pipeline(
            id = PipelineId("p"),
            name = "P",
            gates = mapOf(GateId("g1") to g1, GateId("g2") to g2),
            edges = listOf(edge),
            entryGateId = GateId("g1"),
        )
        val yaml = serializer.serialize(pipeline)
        assertTrue("fromPort should not appear for default 'out'", !yaml.contains("fromPort"))
        assertTrue("toPort should not appear for default 'in'", !yaml.contains("toPort"))
        val result = parser.parse(yaml)
        assertEquals("out", result.edges[0].fromPort)
        assertEquals("in", result.edges[0].toPort)
    }

    @Test
    fun `edge with non-default ports includes fromPort and toPort`() {
        val g1 = LogicGate(
            id = GateId("g1"),
            label = "G1",
            branches = listOf(Branch("yes", BranchCondition.Always)),
            defaultPort = "no",
        )
        val g2 = OutputGate(id = GateId("g2"), label = "G2")
        val edge = PipelineEdge(from = GateId("g1"), fromPort = "yes", to = GateId("g2"), toPort = "in")
        val pipeline = Pipeline(
            id = PipelineId("p"),
            name = "P",
            gates = mapOf(GateId("g1") to g1, GateId("g2") to g2),
            edges = listOf(edge),
            entryGateId = GateId("g1"),
        )
        val yaml = serializer.serialize(pipeline)
        assertTrue("fromPort should appear in YAML", yaml.contains("fromPort:"))
        val result = parser.parse(yaml)
        assertEquals("yes", result.edges[0].fromPort)
    }

    @Test
    fun `full round-trip with all 8 gate types`() {
        val inputGate = InputGate(
            id = GateId("start"),
            label = "Start",
            inputSchema = listOf(InputField("q", FieldType.STRING)),
        )
        val llmGate = LlmGate(
            id = GateId("llm1"),
            label = "LLM",
            promptTemplate = "Answer: {{q}}",
            endpointConfig = LlmEndpointConfig("https://api.example.com", "key", "model"),
        )
        val logicGate = LogicGate(
            id = GateId("logic1"),
            label = "Logic",
            branches = listOf(Branch("yes", BranchCondition.Comparison("score", ComparisonOp.GTE, "5"))),
            defaultPort = "no",
        )
        val toolGate = ToolGate(
            id = GateId("tool1"),
            label = "Tool",
            toolName = "FileReadTool",
        )
        val readGate = ReadFileGate(
            id = GateId("read1"),
            label = "Read",
            path = "/data.txt",
        )
        val bashGate = BashGate(
            id = GateId("bash1"),
            label = "Bash",
            command = "printf hello",
        )
        val writeGate = WriteFileGate(
            id = GateId("write1"),
            label = "Write",
            path = "/out.txt",
            contentKey = "content",
        )
        val outputGate = OutputGate(
            id = GateId("end"),
            label = "End",
        )
        val gates = mapOf(
            GateId("start") to inputGate,
            GateId("llm1") to llmGate,
            GateId("logic1") to logicGate,
            GateId("tool1") to toolGate,
            GateId("read1") to readGate,
            GateId("bash1") to bashGate,
            GateId("write1") to writeGate,
            GateId("end") to outputGate,
        )
        val pipeline = Pipeline(
            id = PipelineId("all-gates"),
            name = "All Gates",
            description = "A pipeline with all gate types",
            gates = gates,
            edges = emptyList(),
            entryGateId = GateId("start"),
        )
        val result = roundTrip(pipeline)
        assertEquals(pipeline.id, result.id)
        assertEquals(pipeline.name, result.name)
        assertEquals(pipeline.description, result.description)
        assertEquals(8, result.gates.size)
        assertTrue(result.gates[GateId("start")] is InputGate)
        assertTrue(result.gates[GateId("llm1")] is LlmGate)
        assertTrue(result.gates[GateId("logic1")] is LogicGate)
        assertTrue(result.gates[GateId("tool1")] is ToolGate)
        assertTrue(result.gates[GateId("read1")] is ReadFileGate)
        assertTrue(result.gates[GateId("bash1")] is BashGate)
        assertTrue(result.gates[GateId("write1")] is WriteFileGate)
        assertTrue(result.gates[GateId("end")] is OutputGate)
    }

    @Test
    fun `round-trip preserves faultTolerant true across all 8 gate types`() {
        val gates = mapOf(
            GateId("start") to InputGate(GateId("start"), "Start", faultTolerant = true),
            GateId("out") to OutputGate(GateId("out"), "Out", faultTolerant = true),
            GateId("llm") to LlmGate(
                GateId("llm"), "LLM", promptTemplate = "x",
                endpointConfig = LlmEndpointConfig("https://api.example.com", "key", "model"),
                faultTolerant = true,
            ),
            GateId("logic") to LogicGate(
                GateId("logic"), "Logic",
                branches = listOf(Branch("yes", BranchCondition.Always)),
                faultTolerant = true,
            ),
            GateId("tool") to ToolGate(GateId("tool"), "Tool", toolName = "T", faultTolerant = true),
            GateId("bash") to BashGate(GateId("bash"), "Bash", command = "printf hi", faultTolerant = true),
            GateId("read") to ReadFileGate(GateId("read"), "Read", path = "/f.txt", faultTolerant = true),
            GateId("write") to WriteFileGate(
                GateId("write"), "Write", path = "/o.txt", contentKey = "content", faultTolerant = true,
            ),
        )
        val pipeline = minimalPipeline(gates, entryGateId = GateId("start"))
        val result = roundTrip(pipeline)
        for ((id, _) in gates) {
            assertTrue("Gate '${id.value}' should be fault tolerant after round-trip", result.gates[id]!!.faultTolerant)
        }
    }

    @Test
    fun `faultTolerant false omits the key`() {
        val gate = BashGate(GateId("bash1"), "Bash", command = "printf hello", faultTolerant = false)
        val pipeline = minimalPipeline(mapOf(GateId("bash1") to gate))
        val yaml = serializer.serialize(pipeline)
        assertTrue("Default faultTolerant should not appear in YAML", !yaml.contains("faultTolerant"))
        val parsed = parser.parse(yaml).gates[GateId("bash1")] as BashGate
        assertEquals(false, parsed.faultTolerant)
    }

    @Test
    fun `description omitted when empty`() {
        val gate = InputGate(id = GateId("g1"), label = "G1")
        val pipeline = minimalPipeline(mapOf(GateId("g1") to gate))
        val yaml = serializer.serialize(pipeline)
        assertTrue("Empty description should not appear in YAML", !yaml.contains("description:"))
    }

    @Test
    fun `description included when non-empty`() {
        val gate = InputGate(id = GateId("g1"), label = "G1")
        val pipeline = Pipeline(
            id = PipelineId("p"),
            name = "P",
            description = "A description",
            gates = mapOf(GateId("g1") to gate),
            edges = emptyList(),
            entryGateId = GateId("g1"),
        )
        val yaml = serializer.serialize(pipeline)
        assertTrue("Non-empty description should appear in YAML", yaml.contains("description: A description"))
        val result = parser.parse(yaml)
        assertEquals("A description", result.description)
    }

    private fun bashYaml(body: String): String {
        return buildString {
            appendLine("id: p")
            appendLine("name: P")
            appendLine("entry: run")
            appendLine("gates:")
            appendLine("  run:")
            appendLine("    type: bash")
            appendLine(body.lines().joinToString("\n") { "    $it" })
            appendLine("edges: []")
        }
    }

    private fun assertPipelineLoadFails(yaml: String, expectedMessagePart: String) {
        try {
            parser.parse(yaml)
            fail("Expected PipelineLoadException")
        } catch (e: PipelineLoadException) {
            assertTrue(
                "Expected message to contain '$expectedMessagePart', got '${e.message}'",
                e.message?.contains(expectedMessagePart) == true,
            )
        }
    }

    @Test
    fun `round-trip gate ids that YAML would otherwise treat as non-strings`() {
        val gates = mapOf<GateId, Gate>(
            GateId("123") to InputGate(id = GateId("123"), label = "Start"),
            GateId("true") to OutputGate(id = GateId("true"), label = "End"),
        )
        val pipeline = minimalPipeline(
            gates = gates,
            edges = listOf(PipelineEdge(from = GateId("123"), to = GateId("true"))),
            entryGateId = GateId("123"),
        )
        val yaml = serializer.serialize(pipeline)
        assertTrue(yaml.contains("  '123':"))
        assertTrue(yaml.contains("  'true':"))
        val result = roundTrip(pipeline)
        assertEquals(gates.keys, result.gates.keys)
        assertEquals(GateId("123"), result.entryGateId)
        assertEquals(pipeline.edges, result.edges)
    }
}
