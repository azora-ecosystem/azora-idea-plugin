plugins {
    id("java")
    kotlin("jvm") version "2.3.10"
    id("org.jetbrains.intellij.platform") version "2.13.1"
}

group = "org.azora.lang"
version = providers.gradleProperty("azoraPluginVersion").getOrElse("0.1.3")

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

val localIde = providers.gradleProperty("azoraIdePath").orNull
    ?: "/Applications/Android Studio.app".takeIf { System.getenv("CI") == null && file(it).exists() }

dependencies {
    intellijPlatform {
        if (localIde != null) {
            local(localIde)
        } else {
            intellijIdea("2025.3")
        }
        testFramework(org.jetbrains.intellij.platform.gradle.TestFrameworkType.Bundled)
    }
    // Own the transport dependency on both IntelliJ IDEA and Android Studio.
    implementation("org.eclipse.lsp4j:org.eclipse.lsp4j:0.21.2") {
        // The IntelliJ platform supplies Gson.
        exclude(group = "com.google.code.gson")
    }
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine:5.11.4")
}

kotlin {
    jvmToolchain(21)
}

intellijPlatform {
    buildSearchableOptions = false
    pluginConfiguration {
        name = "Azora Language"
        version = project.version.toString()
        // `description` is deliberately not set here: setting it makes
        // patchPluginXml replace the rich <description> in plugin.xml, and that
        // block is what the Marketplace renders as the plugin's page.
        ideaVersion {
            sinceBuild = "253"
        }
        changeNotes = """
            <ul>
                <li>Use native SDK diagnostics on local source snapshots and restore open files after AZLS restarts.</li>
                <li>Run filtered tests, use LLVM and WebAssembly hot reload, and select the SDK in Settings.</li>
                <li>Generate native projects and workspaces, recognize receiver methods, and expand current live templates.</li>
                <li>Read braced AZON objects, hash comments and Unicode escapes.</li>
                <li>The new Azora mark: plugin icon and file icons, drawn as vectors for light and dark themes.</li>
                <li>Bundled AZLS understands <code>.Start, else -&gt;</code> arms, <code>try then</code> / <code>catch then</code>, <code>inline for &hellip; then</code>, <code>return for</code>, <code>::name</code> statics of the expected type, and comma-free values one per line in calls and collection literals.</li>
            </ul>
        """.trimIndent()
    }

    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }
}

tasks {
    test {
        useJUnitPlatform()
    }
}

// Release CI builds this artifact from the pinned compiler checkout before Gradle runs.
val compilerDir = file(providers.environmentVariable("AZORA_COMPILER_DIR").orElse(".azora-compiler").get())
val azlsJar = compilerDir.resolve("azls/build/libs/azls-all.jar")

tasks.withType<org.jetbrains.intellij.platform.gradle.tasks.PrepareSandboxTask>().configureEach {
    from(listOf(azlsJar, compilerDir.resolve("LICENSE"))) { into("${project.name}/azls") }
    from(compilerDir.resolve("std")) {
        include("**/*.az")
        includeEmptyDirs = false
        into("${project.name}/azls/std/src")
    }
    from("src/main/azls/package.azon") { into("${project.name}/azls/std") }
}

tasks.buildPlugin {
    doFirst {
        check(azlsJar.isFile) { "Build :azls:fatJar in $compilerDir before packaging Azora." }
    }
}

tasks.test {
    inputs.file(azlsJar)
    systemProperty("azora.test.azlsJar", azlsJar.absolutePath)

    // CI supplies the native compiler independently from the JVM AZLS checkout.
    val native = providers.environmentVariable("AZORA_NATIVE_BIN").orNull?.let { file(it) }
        ?: file("../azora-lang/build/release/azora").takeIf { it.isFile }
    if (native != null) {
        inputs.file(native)
        systemProperty("azora.test.native", native.absolutePath)
    }
}
