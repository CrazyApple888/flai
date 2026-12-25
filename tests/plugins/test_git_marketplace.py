"""Run Git-installed plugins against local release assets, without publishing or using the network."""

import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from zipfile import ZipFile


REPOSITORY_ROOT = Path(__file__).resolve().parents[2]
ARCHIVE = Path("build/agent-plugins/flai-marketplace.zip")
VERSION = next(
    line.partition("=")[2].strip()
    for line in (REPOSITORY_ROOT / "gradle.properties").read_text().splitlines()
    if line.partition("=")[0].strip() == "version"
)


class GitMarketplaceTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory(prefix="flai Git installation ")
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()
        self.cache = self.root / "user cache"
        self.release = self.root / "release"
        self.release.mkdir()
        self.requests = self.root / "requests"
        self.environment = {
            **os.environ,
            "PATH": f"{self.root}{os.pathsep}{os.environ['PATH']}",
            "XDG_CACHE_HOME": str(self.cache),
            "FLAI_PROJECT_ROOT": str(self.root),
            "FLAI_CLI_JAR": "",
            "FLAI_MCP_JAR": "",
            "RELEASE_DIRECTORY": str(self.release),
            "REQUEST_LOG": str(self.requests),
        }
        # The real launchers must request the expected GitHub URLs and use curl's output file.
        self.install_command("curl", r'''
while [[ $# -gt 1 ]]
do
    if [[ "$1" == --output ]]
    then
        destination="$2"
        shift
    fi
    shift
done
echo "$1" >> "$REQUEST_LOG"
cp "$RELEASE_DIRECTORY/${1##*/}" "$destination"
''')
        with ZipFile(REPOSITORY_ROOT / ARCHIVE) as archive:
            for module in ("cli", "mcp"):
                plugin = f"flai-{module}"
                shutil.copytree(REPOSITORY_ROOT / "plugins" / plugin, self.root / plugin)
                runtime = self.release / f"{plugin}-{VERSION}.jar"
                runtime.write_bytes(archive.read(f"flai-marketplace/plugins/{plugin}/lib/{plugin}.jar"))
                self.checksum(runtime).write_text(hashlib.sha256(runtime.read_bytes()).hexdigest() + "\n")

    def install_command(self, name, script):
        executable = self.root / name
        executable.write_text("#!/usr/bin/env bash\nset -euo pipefail\n" + script)
        executable.chmod(0o700)

    @staticmethod
    def checksum(runtime):
        return runtime.with_suffix(".jar.sha256")

    def launch(self, module):
        script = "run-cli.sh" if module == "cli" else "start-mcp.sh"
        launcher = self.root / f"flai-{module}" / "scripts" / script
        return subprocess.run(
            ["bash", str(launcher)], cwd=self.root, env=self.environment,
            input="", text=True, capture_output=True, timeout=15,
        )

    def test_git_manifests_and_download_scripts_are_in_sync(self):
        for plugin in ("flai-cli", "flai-mcp"):
            for host in ("codex", "claude"):
                manifest = self.root / plugin / f".{host}-plugin/plugin.json"
                self.assertEqual(VERSION, json.loads(manifest.read_text())["version"], "Run ./gradlew syncAgentPlugins")
        self.assertEqual(
            (self.root / "flai-cli/scripts/download-runtime.sh").read_bytes(),
            (self.root / "flai-mcp/scripts/download-runtime.sh").read_bytes(),
            "Run ./gradlew syncAgentPlugins",
        )

    def test_both_runtimes_download_once_and_start_offline(self):
        for module in ("cli", "mcp"):
            with self.subTest(module=module):
                filename = f"flai-{module}-{VERSION}.jar"
                url = f"https://github.com/CrazyApple888/flai/releases/download/{VERSION}/{filename}"
                self.requests.write_text("")
                first = self.launch(module)
                self.assertEqual(2 if module == "cli" else 0, first.returncode, first.stderr)
                if module == "cli":
                    self.assertIn("usage", first.stderr.lower())
                self.assertEqual("", first.stdout)
                cached = self.cache / "flai" / VERSION / filename
                self.assertEqual((self.release / filename).read_bytes(), cached.read_bytes())
                (self.release / filename).unlink()
                offline = self.launch(module)
                self.assertEqual(first.returncode, offline.returncode, offline.stderr)
                self.assertEqual(first.stderr, offline.stderr)
                self.assertEqual([url + ".sha256", url], self.requests.read_text().splitlines())

    def test_invalid_downloads_never_reach_java_or_the_cache(self):
        runtime = self.release / f"flai-mcp-{VERSION}.jar"
        for checksum in ("0" * 64, "malformed", None):
            with self.subTest(checksum=checksum):
                if checksum is None:
                    self.checksum(runtime).unlink()
                else:
                    self.checksum(runtime).write_text(checksum)
                result = self.launch("mcp")
                self.assertEqual(2, result.returncode, result.stderr)
                self.assertIn("SHA-256" if checksum else "Cannot download", result.stderr)
                self.assertEqual("", result.stdout)
                self.assertEqual([], list((self.cache / "flai" / VERSION).iterdir()))

    def test_corrupted_cache_is_replaced_before_starting_java(self):
        self.assertEqual(0, self.launch("mcp").returncode)
        runtime = self.release / f"flai-mcp-{VERSION}.jar"
        cached = self.cache / "flai" / VERSION / runtime.name
        cached.write_text("corrupted")
        result = self.launch("mcp")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(runtime.read_bytes(), cached.read_bytes())

    def test_missing_jar_does_not_leave_a_partial_cache_entry(self):
        (self.release / f"flai-mcp-{VERSION}.jar").unlink()
        result = self.launch("mcp")
        self.assertEqual(2, result.returncode, result.stderr)
        self.assertIn("Cannot download", result.stderr)
        self.assertEqual("", result.stdout)
        self.assertEqual([], list((self.cache / "flai" / VERSION).iterdir()))

    def test_release_upload_includes_matching_checksums(self):
        self.install_command("gh", r'''printf '%s\n' "$@" > "$REQUEST_LOG"''')
        assets = [str(ARCHIVE)]
        for module in ("cli", "mcp"):
            runtime = Path(module) / "build/libs" / f"flai-{module}-{VERSION}.jar"
            (self.root / runtime.parent).mkdir(parents=True)
            shutil.copyfile(self.release / runtime.name, self.root / runtime)
            assets.extend([str(runtime), str(self.checksum(runtime))])
        subprocess.run(
            ["bash", str(REPOSITORY_ROOT / ".github/scripts/upload-agent-assets.sh"), VERSION, "--clobber"],
            env=self.environment, cwd=self.root, check=True, timeout=10,
        )
        self.assertEqual(["release", "upload", VERSION, *assets, "--clobber"], self.requests.read_text().splitlines())
        for checksum in self.release.glob("*.sha256"):
            self.assertEqual(checksum.read_text(), next(self.root.glob("*/build/libs/" + checksum.name)).read_text())
