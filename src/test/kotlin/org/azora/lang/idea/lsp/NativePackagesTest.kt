/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import org.eclipse.lsp4j.Position
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class NativePackagesTest {
    @TempDir lateinit var root: File
    private val app get() = root.resolve("app")
    private val target get() = app.resolve("code/deep/current.az")
    private val source = "import lib.api\nfunc testCall(): Int = answer()\n"
    private val compiler get() = File(System.getProperty("azora.test.native").also { assumeTrue(it != null) })

    private fun graph() {
        root.resolve("workspace.azon").writeText("""workspace: {name: "ws"} members: ["app" "api" "base"]""")
        target.parentFile.mkdirs()
        target.writeText("old")
        app.resolve("azora.azon").writeText("""
            project: {name: "app" src: "code" entry: "start.az"}
            dependencies: {api: {path: "../api"}}
        """)
        app.resolve("code/start.az").writeText("broken entry point")
        root.resolve("base/custom").mkdirs()
        root.resolve("base/package.azon").writeText("""package: {name: "base" module: "lib.base" src: "custom"}""")
        root.resolve("base/custom/value.az").writeText("module lib.base\nexposed func value(): Int = 42\n")
        root.resolve("api/src").mkdirs()
        root.resolve("api/package.azon").writeText("""
            package: {name: "api" module: "lib.api"}
            dependencies: {base: {path: "../base"}}
        """)
        root.resolve("api/src/api.az").writeText("module lib.api\nimport lib.base\nexposed func answer(): Int = value()\n")
    }

    private fun prepare(inputs: NativeInputs = NativeInputs()) =
        AzoraNativeSources(root.resolve("snapshot"), inputs) { true }.prepare(target, source)

    @Test fun nestedUnsavedBufferResolvesDirectAndTransitivePackages() {
        graph()
        val result = AzoraNativeAnalysis.analyze(compiler, target, source, 5) { true }
        assertEquals(emptyList<Any>(), result)
        val invalid = "// 🐈\n" + source.replace("answer()", "unknown()")
        val problem = AzoraNativeAnalysis.analyze(compiler, target, invalid, 6) { true }!!.first()
        assertEquals("AZ-SYM-0001", problem.code.left)
        assertEquals(Position(2, 23), problem.range.start)
        assertEquals("old", target.readText())
        assertFalse(root.resolve("azora.lock").exists())
    }

    @Test fun updatedDependencyBufferIsVisibleWithoutSaving() {
        graph()
        val api = root.resolve("api/src/api.az")
        val before = api.readText()
        val inputs = NativeInputs(mapOf(api.canonicalFile to before.replace("answer", "updated")))
        assertEquals(emptyList<Any>(), AzoraNativeAnalysis.analyze(
            compiler, target, source.replace("answer", "updated"), 7, inputs,
        ) { true })
        assertEquals(before, api.readText())
    }

    @Test fun diamondDependenciesAreCopiedOnlyOnce() {
        graph()
        val path = app.resolve("azora.azon")
        path.writeText(path.readText().replace("api: {", "base: {path: \"../base\"} api: {"))
        val dest = prepare().parentFile
        assertTrue(dest.resolve("lib/base/value.az").isFile)
        assertFalse(dest.resolve("start.az").exists())
        assertEquals(3, dest.walk().count { it.extension == "az" })
    }

    @Test fun cyclesDoNotRunPartialAnalysis() {
        graph()
        root.resolve("base/package.azon").appendText("\ndependencies: {api: {path: \"../api\"}}")
        assertThrows(IOException::class.java) { prepare() }
    }

    @Test fun wrongPackageNameIsRejected() {
        graph()
        root.resolve("base/package.azon").writeText("""package: {name: "another"}""")
        assertThrows(IOException::class.java) { prepare() }
    }

    @Test fun invalidModuleCannotEscapeTheSnapshot() {
        graph()
        root.resolve("base/package.azon").writeText("""package: {name: "base" module: "../escape" src: "custom"}""")
        assertThrows(IOException::class.java) { prepare() }
        assertFalse(root.resolve("escape").exists())
    }

    @Test fun libraryMainFileIsVisibleToTheAnalyzer() {
        graph()
        root.resolve("api/src/api.az").renameTo(root.resolve("api/src/main.az"))
        assertEquals(emptyList<Any>(), AzoraNativeAnalysis.analyze(compiler, target, source, 1) { true })
    }

    @Test fun libraryDiagnosticsDoNotHideTheRootError() {
        val problem = """{"source":"a.az","start":0,"end":1,"code":"AZ-T","message":"bad","severity":"error"}"""
        val mixed = """{"protocol":1,"version":1,"completeness":"partial","diagnostics":[${problem.replace("a.az","b.az")},$problem]}"""
        assertEquals(1, AzoraNativeAnalysis.decode(mixed, "a.az", "x", 1)!!.size)
    }
}
