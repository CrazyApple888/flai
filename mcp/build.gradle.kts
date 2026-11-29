plugins {
    kotlin("jvm")
}

version = rootProject.version

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(kotlin("stdlib"))
    implementation(project(":core"))
    // Compatible with the project's Kotlin compiler; protocol dependencies stay out of the IDE plugin.
    implementation("io.modelcontextprotocol:kotlin-sdk-server:0.7.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.yaml:snakeyaml:2.4")
    implementation("com.google.code.gson:gson:2.13.1")
    implementation("org.slf4j:slf4j-nop:2.0.17")

    testImplementation("junit:junit:4.13.2")
}

tasks.register<Jar>("fatJar") {
    group = "build"
    description = "Build the standalone flai MCP server executable JAR"
    archiveBaseName.set("flai-mcp")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes["Main-Class"] = "me.drew.flai.mcp.MainKt"
        attributes["Implementation-Version"] = project.version.toString()
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

tasks.test {
    dependsOn(tasks.named("fatJar"))
    systemProperty(
        "flai.mcp.jar",
        layout.buildDirectory.file("libs/flai-mcp-${project.version}.jar").get().asFile.absolutePath,
    )
}
