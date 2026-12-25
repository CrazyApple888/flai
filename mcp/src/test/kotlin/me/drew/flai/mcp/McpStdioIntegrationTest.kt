package me.drew.flai.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.drew.flai.mcp.schema.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.Closeable
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class McpStdioIntegrationTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun `executable negotiates protocol discovers tools builds saves and executes through stdio`() {
        Connection(temporary.root).use { connection ->
            val initialization = connection.initialize()
            assertEquals(JsonPrimitive("flai"), initialization["serverInfo"]?.jsonObject?.get("name"))
            assertEquals(setOf("tools"), initialization["capabilities"]?.jsonObject?.keys)
            val listed = connection.request("tools/list")
            assertEquals(9, listed["result"]?.jsonObject?.get("tools")?.jsonArray?.size)
            val created = connection.call("flai_create_pipeline", jsonObject("id" to "echo", "name" to "Echo"))
            val edited = connection.call("flai_edit_pipeline", jsonObject(
                "pipeline" to created["pipeline"], "operations" to listOf(jsonObject(
                    "operation" to "replace_gate", "gateId" to "finish",
                    "gate" to mapOf("type" to "output", "outputMapping" to mapOf("answer" to "query")),
                )),
            ))
            val saved = connection.call("flai_save_pipeline", jsonObject("pipelineFile" to "echo.flai.yaml", "pipeline" to edited["pipeline"]))
            assertTrue(saved.containsKey("revision"))
            val result = connection.call("flai_run_pipeline", jsonObject("pipelineFile" to "echo.flai.yaml", "inputs" to mapOf("query" to "hello")), progress = true)
            assertEquals(JsonPrimitive("completed"), result["status"])
            assertEquals(JsonPrimitive("hello"), result["outputs"]?.jsonObject?.get("answer"))
            assertTrue(connection.notifications.any { it["method"] == JsonPrimitive("notifications/progress") })
            val unknown = connection.request("unsupported_method")
            assertEquals(JsonPrimitive(-32601), unknown["error"]?.jsonObject?.get("code"))
        }
    }

    @Test
    fun `cancellation keeps server responsive suppresses cancelled response and terminates shell descendants`() {
        writeSleepingPipeline()
        Connection(temporary.root).use { connection ->
            connection.initialize()
            val requestId = connection.send("tools/call", jsonObject("name" to "flai_run_pipeline", "arguments" to mapOf("pipelineFile" to "sleep.yaml")))
            waitForStarted()
            assertTrue(connection.request("ping").containsKey("result"))
            connection.notify("notifications/cancelled", jsonObject("requestId" to requestId))
            val listed = connection.call("flai_list_pipelines", jsonObject())
            assertEquals(1, listed["pipelines"]?.jsonArray?.size)
            connection.assertNoResponse(requestId)
        }
        assertFalse(temporary.root.resolve("finished").exists())
    }

    @Test
    fun `timeout and input closure stop active executions`() {
        writeSleepingPipeline()
        Connection(temporary.root).use { connection ->
            connection.initialize()
            val result = connection.call("flai_run_pipeline", jsonObject("pipelineFile" to "sleep.yaml", "timeoutSeconds" to 1), expectedError = true)
            assertEquals(JsonPrimitive("timed_out"), result["status"])
            temporary.root.resolve("started").delete()
            connection.send("tools/call", jsonObject("name" to "flai_run_pipeline", "arguments" to mapOf("pipelineFile" to "sleep.yaml")))
            waitForStarted()
            connection.closeInputAndWait()
        }
        assertFalse(temporary.root.resolve("finished").exists())
    }

    private fun writeSleepingPipeline() {
        temporary.newFolder(".flai").resolve("sleep.yaml").writeText("""
            id: sleep
            name: Sleep
            entry: command
            gates:
              command:
                type: bash
                command: "printf started > started; sleep 30; printf finished > finished"
            edges: []
        """.trimIndent())
    }

    private fun waitForStarted() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!temporary.root.resolve("started").exists() && System.nanoTime() < deadline) {
            Thread.sleep(20)
        }
        assertTrue("Shell did not start", temporary.root.resolve("started").exists())
    }

    private class Connection(projectRoot: File) : Closeable {
        private val errorFile = File(projectRoot, "mcp-stderr.log")
        private val process = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").absolutePath,
            "-jar", System.getProperty("flai.mcp.jar"), "--project", projectRoot.absolutePath,
        ).redirectError(errorFile).start()
        private val writer = process.outputStream.bufferedWriter()
        private val messages = LinkedBlockingQueue<JsonObject>()
        private val pending = mutableMapOf<String, JsonObject>()
        val notifications = mutableListOf<JsonObject>()
        private var requestCount = 0

        init {
            Thread({
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line -> messages.put(Json.parseToJsonElement(line).jsonObject) }
                }
            }, "mcp-test-reader").apply { isDaemon = true }.start()
        }

        fun initialize(): JsonObject {
            val response = request("initialize", jsonObject(
                "protocolVersion" to "2025-03-26", "capabilities" to emptyMap<String, Any>(), "clientInfo" to mapOf("name" to "test", "version" to "1"),
            ))
            notify("notifications/initialized")
            return response["result"]?.jsonObject ?: error("Missing initialize result")
        }

        fun send(method: String, parameters: JsonObject = jsonObject()): String {
            val requestId = "request-${++requestCount}"
            writer.write(jsonObject("jsonrpc" to "2.0", "id" to requestId, "method" to method, "params" to parameters).toString())
            writer.newLine()
            writer.flush()
            return requestId
        }

        fun notify(method: String, parameters: JsonObject = jsonObject()) {
            writer.write(jsonObject("jsonrpc" to "2.0", "method" to method, "params" to parameters).toString())
            writer.newLine()
            writer.flush()
        }

        fun request(method: String, parameters: JsonObject = jsonObject()): JsonObject = receive(send(method, parameters))

        fun call(name: String, arguments: JsonObject, progress: Boolean = false, expectedError: Boolean = false): JsonObject {
            val parameters = mutableMapOf<String, Any?>("name" to name, "arguments" to arguments)
            if (progress) {
                parameters["_meta"] = mapOf("progressToken" to "test-progress")
            }
            val response = request("tools/call", me.drew.flai.mcp.schema.jsonValue(parameters) as JsonObject)
            val result = response["result"]?.jsonObject ?: error("Tool response failed: $response")
            assertEquals("$response", JsonPrimitive(expectedError), result["isError"])
            val content = result["structuredContent"]?.jsonObject ?: error("Missing structured content")
            assertEquals(content, Json.parseToJsonElement(result["content"]?.jsonArray?.first()?.jsonObject?.get("text")?.jsonPrimitive?.content ?: error("Missing text")))
            return content
        }

        private fun receive(requestId: String): JsonObject {
            pending.remove(requestId)?.let { return it }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (System.nanoTime() < deadline) {
                val message = messages.poll(100, TimeUnit.MILLISECONDS) ?: continue
                val responseId = message["id"]?.jsonPrimitive?.content
                if (responseId == requestId) {
                    return message
                }
                if (responseId == null) {
                    notifications += message
                } else {
                    pending[responseId] = message
                }
            }
            error("No response for $requestId. stderr: ${errorFile.readText()}")
        }

        fun assertNoResponse(requestId: String) {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(300)
            while (System.nanoTime() < deadline) {
                val message = messages.poll(30, TimeUnit.MILLISECONDS) ?: continue
                assertFalse("Cancelled request returned $message", message["id"]?.jsonPrimitive?.content == requestId)
            }
            assertFalse(pending.containsKey(requestId))
        }

        fun closeInputAndWait() {
            writer.close()
            assertTrue("Server did not exit after stdin closed", process.waitFor(5, TimeUnit.SECONDS))
            assertEquals(errorFile.readText(), 0, process.exitValue())
        }

        override fun close() {
            try {
                if (process.isAlive) {
                    closeInputAndWait()
                }
            } finally {
                process.destroyForcibly()
            }
        }
    }
}
