/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.run

import org.azora.lang.idea.project.findAzoraCompiler
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.util.concurrent.TimeUnit

class AzoraRunTest {
    @TempDir lateinit var root: File
    private val source get() = root.resolve("Joe's demo/main.az").apply { parentFile.mkdirs() }
    private fun args(target: String, watch: Boolean = false) =
        AzoraCommand.create(source, MODE_RUN, target, watch = watch).arguments

    @Test fun standaloneTargets() {
        assertEquals(listOf("run", source.path), args("interpret"))
        assertEquals(listOf("run", source.path, "--watch"), args("interpret", true))
        assertEquals(listOf("run", source.path, "--watch", "--llvm"), args("native"))
        assertEquals(listOf("run", source.path, "--watch", "--wasm"), args("web-wasm"))
    }

    @Test fun projectModeResolvesNearestEntryOnly() {
        source.createNewFile()
        root.resolve("azora.azon").writeText("""project: {name: "app" src: "Joe's demo"}""")
        assertEquals(listOf("run", "--project", root.path), args("native"))
        assertEquals(listOf("run", "--project", root.path, "--watch", "--llvm"), args("native", true))
        assertEquals(listOf("run", source.path), args("interpret"))
        val other = source.resolveSibling("other.az")
        assertEquals(other.path, AzoraCommand.create(other, MODE_RUN, "native").arguments[1])
    }

    @ParameterizedTest @ValueSource(strings = ["web-js", "kmp", "python", "csharp", "unknown"])
    fun unsupportedTargetsAreRejected(target: String) {
        assertThrows(IllegalArgumentException::class.java) { args(target) }
    }

    @ParameterizedTest @ValueSource(strings = ["interpret", "native", "web-wasm"])
    fun testFlags(target: String) {
        val filter = "--a name's contents"
        val command = AzoraCommand.create(source, MODE_TEST, target, filter, true)
        val flags = mapOf("native" to listOf("--llvm"), "web-wasm" to listOf("--wasm"))
        assertEquals(listOf("test", source.path, "--strict", "--filter=$filter") + flags[target].orEmpty(), command.arguments)
    }

    @Test fun mixedFileChoosesEnclosingTestOnly() {
        val text = """
            async func main() {}
            test "first" { }
            test "second case" { if true { println("}") } }
        """.trimIndent()
        assertEquals(AzoraRunContext(true, null), AzoraRunContext.at(text, text.indexOf("main")))
        assertEquals(AzoraRunContext(false, "first"), AzoraRunContext.at(text, text.indexOf("test")))
        assertEquals(AzoraRunContext(false, "second case"), AzoraRunContext.at(text, text.indexOf("println")))
        assertEquals("", AzoraRunContext.at(text, -1).test)
    }

    @ParameterizedTest @ValueSource(strings = ["// func main() {}", "/* test \"fake\" {} */", "func test() {}", "value.test()", "impl Demo { func main() {} }"])
    fun commentsAndMembersAreNotEntryPoints(text: String) {
        assertEquals(AzoraRunContext(false, null), AzoraRunContext.at(text, 0))
    }

    @Test fun sdkDiscoveryPrefersInstalledCompiler() {
        val name = if (File.separatorChar == '\\') "azora.exe" else "azora"
        assertNull(findAzoraCompiler(""))
        assertNull(findAzoraCompiler(root.path))
        for (dir in listOf("build/debug", "build/release", "bin")) {
            val tool = root.resolve("$dir/$name")
            tool.parentFile.mkdirs()
            tool.createNewFile()
            tool.setExecutable(true)
            assertEquals(tool, findAzoraCompiler(root.path))
        }
    }

    @Test fun realFilterSkipsFailingSibling() {
        val compiler = System.getProperty("azora.test.native")
        assumeTrue(compiler != null)
        source.writeText("""
            test "passes now" { assert true panic "good" }
            test "fails" { assert false panic "bad" }
        """.trimIndent())
        val command = AzoraCommand.create(source, MODE_TEST, "interpret", "passes now")
        val process = ProcessBuilder(listOf(compiler) + command.arguments)
            .directory(command.directory).redirectErrorStream(true).start()
        assertTrue(process.waitFor(30, TimeUnit.SECONDS))
        val log = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.exitValue(), log)
        assertTrue(log.contains("passes now"), log)
    }
}
