/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class NativeOfflineTest {
    @TempDir lateinit var root: File
    private val compiler get() = File(System.getProperty("azora.test.native").also { assumeTrue(it != null) })
    private val cache get() = root.resolve("cache")
    private val app get() = root.resolve("app")
    private val source get() = app.resolve("src/main.az")
    private val lock get() = app.resolve("azora.lock")

    private fun command(dir: File, vararg args: String) {
        val process = ProcessBuilder(*args).directory(dir).redirectErrorStream(true).apply {
            environment()["AZORA_HOME"] = cache.path
        }.start()
        assertTrue(process.waitFor(45, TimeUnit.SECONDS))
        assertEquals(0, process.exitValue(), process.inputStream.bufferedReader().readText())
    }

    private fun createProject(git: Boolean) {
        val lib = root.resolve("my lib")
        lib.resolve("pkg/src").mkdirs()
        lib.resolve("workspace.azon").writeText("""workspace: {name: "library"} members: ["pkg"]""")
        lib.resolve("pkg/package.azon").writeText("""package: {name: "sample" version: "1" module: "sample"}""")
        lib.resolve("pkg/src/sample.az").writeText("module sample\nexposed func answer(): Int = 42\n")
        if (git) {
            command(lib, "git", "init", "-q")
            command(lib, "git", "add", ".")
            command(lib, "git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "commit", "--no-gpg-sign", "-qm", "snapshot")
            command(lib, "git", "tag", "v1")
        }
        val dep = if (git) """git: "${lib.canonicalPath}" tag: "v1"""" else """path: "../my lib/pkg""""
        source.parentFile.mkdirs()
        app.resolve("azora.azon").writeText("""project: {name: "app"} dependencies: {sample: {$dep}}""")
        source.writeText("import sample\nfunc probe(): Int = answer()\nfunc main() {}\n")
        command(app, compiler.path, "fetch")
    }

    private fun analyze() = AzoraNativeAnalysis.analyze(compiler, source, source.readText(), 2,
        NativeInputs(cacheHomes = listOf(cache))) { true }

    @Test fun resolvesRealGitCheckoutWithoutOriginalRepository() {
        createProject(true)
        val before = lock.readText()
        assertTrue(root.resolve("my lib").renameTo(root.resolve("away")))
        assertEquals(emptyList<Any>(), analyze())
        assertEquals(before, lock.readText())
    }

    @Test fun workspaceLockIsUsedForListedMembers() {
        createProject(true)
        root.resolve("workspace.azon").writeText("""workspace: {name: "ws"} members: ["app"]""")
        assertTrue(lock.renameTo(root.resolve("azora.lock")))
        assertEquals(emptyList<Any>(), analyze())
    }

    @Test fun localVendorSurvivesUnavailablePath() {
        createProject(false)
        command(app, compiler.path, "vendor", "--locked")
        assertTrue(root.resolve("my lib").renameTo(root.resolve("away")))
        assertEquals(emptyList<Any>(), analyze())
        app.resolve("vendor/azora.lock").appendText("changed")
        assertNull(analyze())
    }

    @Test fun vendoredGitUsesMatchingReferenceOnly() {
        createProject(true)
        command(app, compiler.path, "vendor", "--locked")
        assertTrue(cache.renameTo(root.resolve("away")))
        assertEquals(emptyList<Any>(), analyze())
        val manifest = app.resolve("azora.azon")
        manifest.writeText(manifest.readText().replace("v1", "v2"))
        assertNull(analyze())
    }

    @Test fun lockedGitPathCannotLeaveCheckout() {
        createProject(true)
        lock.writeText(lock.readText().replace("path: \"pkg\"", "path: \"../../outside\""))
        assertThrows(IOException::class.java) {
            AzoraNativeSources(root.resolve("scratch"), NativeInputs(cacheHomes = listOf(cache))) { true }
                .prepare(source, source.readText())
        }
    }
}
