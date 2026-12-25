import org.jetbrains.changelog.Changelog
import org.jetbrains.changelog.markdownToHTML
import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    kotlin("jvm") version "2.1.21"
    id("org.jetbrains.intellij.platform") version "2.18.0"
    id("org.jetbrains.changelog") version "2.5.0"
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    implementation(project(":core")) {
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "org.jetbrains.kotlinx")
        exclude(group = "com.google.code.gson")
        exclude(group = "org.yaml")
    }

    testImplementation("junit:junit:4.13.2")

    // IntelliJ Platform Gradle Plugin Dependencies Extension - read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin-dependencies-extension.html
    intellijPlatform {
        intellijIdea("2025.2.6.1")
        testFramework(TestFrameworkType.Platform)
        bundledPlugin("org.jetbrains.plugins.yaml")
    }
}

// Configure IntelliJ Platform Gradle Plugin - read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin-extension.html
intellijPlatform {
    pluginConfiguration {
        // Extract the <!-- Plugin description --> section from README.md and provide for the plugin's manifest
        description = providers.fileContents(layout.projectDirectory.file("README.md")).asText.map {
            val start = "<!-- Plugin description -->"
            val end = "<!-- Plugin description end -->"

            with(it.lines()) {
                if (!containsAll(listOf(start, end))) {
                    throw GradleException("Plugin description section not found in README.md:\n$start ... $end")
                }
                subList(indexOf(start) + 1, indexOf(end)).joinToString("\n").let(::markdownToHTML)
            }
        }

        val changelog = project.changelog // local variable for configuration cache compatibility
        // Get the latest available change notes from the changelog file
        changeNotes = version.map { pluginVersion ->
            with(changelog) {
                renderItem(
                    (getOrNull(pluginVersion) ?: getUnreleased())
                        .withHeader(false)
                        .withEmptySections(false),
                    Changelog.OutputType.HTML,
                )
            }
        }
    }

    pluginVerification {
        ides {
            create(IntelliJPlatformType.IntellijIdeaUltimate, "2025.2.6.1")
        }
    }
}

// Configure Gradle Changelog Plugin - read more: https://github.com/JetBrains/gradle-changelog-plugin
changelog {
    groups.empty()
    repositoryUrl = providers.gradleProperty("pluginRepositoryUrl")
    versionPrefix = ""
}

tasks {
    register("buildMcp") {
        group = "build"
        description = "Build the standalone MCP server executable JAR"
        dependsOn(":mcp:fatJar")
    }

    register("syncAgentPlugins") {
        group = "build setup"
        description = "Refresh the checked-in Git marketplace manifests and standalone download scripts"
        val releaseVersion = project.version.toString()
        val pluginsDirectory = layout.projectDirectory.dir("plugins").asFile
        doLast {
            for (module in listOf("cli", "mcp")) {
                for (host in listOf("codex", "claude")) {
                    val manifest = pluginsDirectory.resolve("flai-$module/.$host-plugin/plugin.json")
                    val updated = manifest.readText().replace(
                        Regex(""""version"\s*:\s*"[^"]+""""), """"version": "$releaseVersion"""",
                    )
                    manifest.writeText(updated)
                }
            }
            // A Git install only copies the selected plugin, so both need the helper.
            pluginsDirectory.resolve("flai-cli/scripts/download-runtime.sh").copyTo(
                pluginsDirectory.resolve("flai-mcp/scripts/download-runtime.sh"), overwrite = true,
            )
        }
    }

    register<Zip>("buildAgentMarketplace") {
        group = "build"
        description = "Package the Codex and Claude Code marketplace with both standalone runtimes"
        archiveFileName.set("flai-marketplace.zip")
        destinationDirectory.set(layout.buildDirectory.dir("agent-plugins"))
        duplicatesStrategy = DuplicatesStrategy.FAIL
        val releaseVersion = project.version.toString()
        inputs.property("releaseVersion", releaseVersion)
        into("flai-marketplace") {
            from(layout.projectDirectory) {
                include(".agents/plugins/marketplace.json", ".claude-plugin/marketplace.json")
            }
            for (module in listOf("cli", "mcp")) {
                val pluginDirectory = "plugins/flai-$module"
                into(pluginDirectory) {
                    from(pluginDirectory) {
                        include(".codex-plugin/plugin.json", ".claude-plugin/plugin.json", ".mcp*.json")
                        include("LICENSE", "README.md", "scripts/*.sh", "skills/**/*.md", "skills/**/agents/openai.yaml")
                        // Version the installed plugin cache together with its bundled runtime.
                        filesMatching("*/plugin.json") {
                            filter { line ->
                                line.replace(Regex(""""version"\s*:\s*"[^"]+""""), """"version": "$releaseVersion"""")
                            }
                        }
                    }
                    from(project(":$module").tasks.named<Jar>("fatJar").flatMap { it.archiveFile }) {
                        into("lib")
                        rename { "flai-$module.jar" }
                    }
                }
            }
        }
    }

    publishPlugin {
        dependsOn(patchChangelog)
    }
}
