"""Exercise packaged launch paths without installing plugins into the user's agent configuration."""

import json
import os
from pathlib import Path
import select
import shutil
import subprocess
import tempfile
import unittest
from zipfile import ZipFile


REPOSITORY_ROOT = Path(__file__).resolve().parents[2]
ARCHIVE = REPOSITORY_ROOT / "build/agent-plugins/flai-marketplace.zip"


class PluginLauncherTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if not ARCHIVE.is_file():
            raise FileNotFoundError("Run ./gradlew buildAgentMarketplace before the plugin tests")
        directory = tempfile.TemporaryDirectory(prefix="flai release ")
        cls.addClassCleanup(directory.cleanup)
        with ZipFile(ARCHIVE) as archive:
            archive.extractall(directory.name)
        cls.marketplace = Path(directory.name).resolve() / "flai-marketplace"
        cls.plugins = cls.marketplace / "plugins"

    def setUp(self):
        self.environment = dict(os.environ)
        for name in ("FLAI_CLI_JAR", "FLAI_MCP_JAR", "FLAI_PROJECT_ROOT"):
            self.environment.pop(name, None)

    def test_both_marketplaces_reference_the_same_self_contained_packages(self):
        catalogs = [
            json.loads((self.marketplace / ".agents/plugins/marketplace.json").read_text()),
            json.loads((self.marketplace / ".claude-plugin/marketplace.json").read_text()),
        ]
        version = next(
            value.strip()
            for line in (REPOSITORY_ROOT / "gradle.properties").read_text().splitlines()
            for key, _, value in [line.partition("=")]
            if key.strip() == "version"
        )
        destinations = []
        for catalog in catalogs:
            plugins = {}
            for entry in catalog["plugins"]:
                source = entry["source"]
                relative = source["path"] if isinstance(source, dict) else source
                root = (self.marketplace / relative).resolve()
                self.assertTrue(root.is_relative_to(self.marketplace))
                manifests = [json.loads((root / folder / "plugin.json").read_text()) for folder in (".codex-plugin", ".claude-plugin")]
                self.assertEqual(manifests[0]["name"], manifests[1]["name"])
                self.assertEqual(entry["name"], manifests[0]["name"])
                self.assertEqual(manifests[0]["version"], manifests[1]["version"])
                self.assertEqual(version, manifests[0]["version"])
                self.assertTrue((root / "skills" / entry["name"] / "SKILL.md").is_file())
                self.assertEqual([root / "lib" / f"{entry['name']}.jar"], list(root.rglob("*.jar")))
                for manifest in manifests:
                    if "mcpServers" in manifest:
                        configuration = (root / manifest["mcpServers"]).resolve()
                        self.assertTrue(configuration.is_relative_to(root))
                        self.assertTrue(configuration.is_file())
                plugins[entry["name"]] = root
            destinations.append(plugins)
        self.assertEqual({"flai-cli", "flai-mcp"}, set(destinations[0]))
        self.assertEqual(destinations[0], destinations[1])

    def test_codex_default_prompts_use_the_installed_skill_names(self):
        for plugin in self.plugins.iterdir():
            with self.subTest(plugin=plugin.name):
                manifest = json.loads((plugin / ".codex-plugin/plugin.json").read_text())
                skill, = (plugin / "skills").glob("*/SKILL.md")
                mention = f"${manifest['name']}:{skill.parent.name}"
                for prompt in manifest["interface"]["defaultPrompt"]:
                    self.assertIn(mention, prompt.split())

    def test_invalid_overrides_do_not_silently_use_the_bundled_runtime(self):
        for module, script in [("cli", "run-cli.sh"), ("mcp", "start-mcp.sh")]:
            with self.subTest(module=module):
                variable = f"FLAI_{module.upper()}_JAR"
                result = subprocess.run(
                    ["bash", str(self.plugins / f"flai-{module}" / "scripts" / script)],
                    env={**self.environment, variable: "relative.jar", "FLAI_PROJECT_ROOT": str(self.marketplace)},
                    capture_output=True, text=True, timeout=5,
                )
                self.assertEqual(2, result.returncode)
                self.assertEqual("", result.stdout)
                self.assertIn(variable, result.stderr)

    def test_source_launchers_accept_absolute_jar_overrides(self):
        for module, script in [("cli", "run-cli.sh"), ("mcp", "start-mcp.sh")]:
            with self.subTest(module=module), tempfile.TemporaryDirectory(prefix="flai development ") as directory:
                root = Path(directory)
                launcher = root / "scripts" / script
                launcher.parent.mkdir()
                shutil.copyfile(self.plugins / f"flai-{module}" / "scripts" / script, launcher)
                jar = self.plugins / f"flai-{module}" / "lib" / f"flai-{module}.jar"
                environment = {
                    **self.environment,
                    f"FLAI_{module.upper()}_JAR": str(jar),
                    "FLAI_PROJECT_ROOT": str(root),
                }
                result = subprocess.run(
                    ["bash", str(launcher)], env=environment, input="", capture_output=True, text=True, timeout=10,
                )
                if module == "cli":
                    self.assertEqual(2, result.returncode)
                    self.assertIn("usage", result.stderr.lower())
                else:
                    self.assertEqual(0, result.returncode, result.stderr)

    def test_missing_project_is_reported_before_starting_java(self):
        result = subprocess.run(
            ["bash", str(self.plugins / "flai-mcp/scripts/start-mcp.sh")],
            env=self.environment, capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(2, result.returncode)
        self.assertEqual("", result.stdout)
        self.assertIn("FLAI_PROJECT_ROOT", result.stderr)

    def test_codex_and_claude_cached_launch_configs_build_save_and_run_pipeline(self):
        for host, manifest_folder in [("codex", ".codex-plugin"), ("claude", ".claude-plugin")]:
            with self.subTest(host=host), tempfile.TemporaryDirectory(prefix="flai plugin cache ") as directory:
                cached = Path(directory) / "installed plugin"
                project = Path(directory) / "target project"
                project.mkdir()
                shutil.copytree(self.plugins / "flai-mcp", cached)
                manifest = json.loads((cached / manifest_folder / "plugin.json").read_text())
                configuration = json.loads((cached / manifest["mcpServers"]).read_text())["mcpServers"]["flai"]
                arguments = [argument.replace("${CLAUDE_PLUGIN_ROOT}", str(cached)) for argument in configuration["args"]]
                working_directory = cached / configuration["cwd"] if "cwd" in configuration else project
                environment = {**self.environment, "FLAI_PROJECT_ROOT": str(project)}
                process = subprocess.Popen(
                    [configuration["command"], *arguments], cwd=working_directory, env=environment,
                    stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True,
                )
                try:
                    initialized = self.request(process, 1, "initialize", {
                        "protocolVersion": "2025-03-26", "capabilities": {},
                        "clientInfo": {"name": "plugin-launch-test", "version": "1"},
                    })
                    self.assertEqual("flai", initialized["result"]["serverInfo"]["name"])
                    process.stdin.write(json.dumps({"jsonrpc": "2.0", "method": "notifications/initialized"}) + "\n")
                    process.stdin.flush()
                    discovered = self.request(process, 2, "tools/list", {})
                    self.assertIn("flai_run_pipeline", {tool["name"] for tool in discovered["result"]["tools"]})
                    created = self.call(process, 3, "flai_create_pipeline", {"id": "echo", "name": "Echo"})
                    edited = self.call(process, 4, "flai_edit_pipeline", {
                        "pipeline": created["pipeline"], "operations": [{
                            "operation": "replace_gate", "gateId": "finish",
                            "gate": {"type": "output", "outputMapping": {"answer": "query"}},
                        }],
                    })
                    self.call(process, 5, "flai_save_pipeline", {"pipelineFile": "echo.flai.yaml", "pipeline": edited["pipeline"]})
                    completed = self.call(process, 6, "flai_run_pipeline", {"pipelineFile": "echo.flai.yaml", "inputs": {"query": "Hello"}})
                    self.assertEqual("completed", completed["status"])
                    self.assertEqual({"answer": "Hello"}, completed["outputs"])
                    self.assertTrue((project / ".flai" / "echo.flai.yaml").is_file())
                    process.stdin.close()
                    self.assertEqual(0, process.wait(timeout=5), process.stderr.read())
                finally:
                    if process.poll() is None:
                        process.kill()
                        process.wait(timeout=5)
                    for stream in (process.stdin, process.stdout, process.stderr):
                        stream.close()

    def test_cli_skill_command_preserves_typed_inputs_and_json_outputs(self):
        with tempfile.TemporaryDirectory(prefix="flai cli skill ") as directory:
            project = Path(directory)
            pipelines = project / ".flai"
            pipelines.mkdir()
            pipeline = pipelines / "echo.flai.yaml"
            pipeline.write_text("""id: echo
name: Echo
entry: start
gates:
  start:
    type: input
  finish:
    type: output
    outputMapping:
      count: count
      enabled: enabled
edges:
  - from: start
    to: finish
""")
            inputs = project / "inputs.json"
            inputs.write_text(json.dumps({"count": 3, "enabled": True}))
            launcher = self.plugins / "flai-cli/scripts/run-cli.sh"
            completed = subprocess.run(
                ["bash", str(launcher), "run", ".flai/echo.flai.yaml", "--inputs-json", "inputs.json", "--format", "json", "--quiet"],
                cwd=project, env=self.environment, capture_output=True, text=True, timeout=10,
            )
            self.assertEqual(0, completed.returncode, completed.stderr)
            self.assertEqual({"count": 3, "enabled": True}, json.loads(completed.stdout))

    def call(self, process, identifier, name, arguments):
        response = self.request(process, identifier, "tools/call", {"name": name, "arguments": arguments})
        result = response["result"]
        self.assertFalse(result.get("isError"), result)
        return result["structuredContent"]

    def request(self, process, identifier, method, parameters):
        process.stdin.write(json.dumps({"jsonrpc": "2.0", "id": identifier, "method": method, "params": parameters}) + "\n")
        process.stdin.flush()
        if not select.select([process.stdout], [], [], 10)[0]:
            process.kill()
            process.wait(timeout=5)
            self.fail(f"No MCP response; stderr: {process.stderr.read()}")
        response = json.loads(process.stdout.readline())
        self.assertEqual(identifier, response.get("id"), response)
        self.assertNotIn("error", response, response)
        return response


if __name__ == "__main__":
    unittest.main()
