/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.project

import org.azora.lang.idea.build.AzoraManifestReader
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.util.concurrent.TimeUnit

class AzoraTemplatesTest {
    @TempDir lateinit var root: File

    @ParameterizedTest @EnumSource(AzoraProjectKind::class)
    fun buildAndTestWithNativeSdk(kind: AzoraProjectKind) {
        val binary = System.getProperty("azora.test.native")
        assumeTrue(binary != null)
        AzoraProjectScaffolder.scaffold(root, "42 Demo!", kind)
        val manifest = AzoraManifestReader.read(root)
        assertEquals("app42demo", manifest.name)
        assertEquals(kind == AzoraProjectKind.EXECUTABLE, manifest.isExecutable)
        fun run(vararg args: String): String {
            val log = root.resolve("compiler.log")
            val process = ProcessBuilder(binary, *args).directory(root).redirectErrorStream(true).redirectOutput(log).start()
            if (!process.waitFor(90, TimeUnit.SECONDS)) process.destroyForcibly()
            assertEquals(0, process.exitValue(), log.readText())
            return log.readText()
        }
        run("build", "--offline")
        run("test", "--strict", "--offline")
        if (kind == AzoraProjectKind.LIBRARY) return
        val app = if (manifest.isWorkspace) root.resolve(manifest.members.last()) else root
        assertTrue(AzoraManifestReader.read(app).entryFile!!.isFile)
        assertTrue(run("run", "--project", app.path, "--offline").contains("Hello, Azora!"))
    }

    @ParameterizedTest @ValueSource(strings = ["func", "1app", "My Game", "x/y", "a\"b", "🐈"])
    fun safeNames(name: String) {
        AzoraProjectScaffolder.scaffold(root, name, AzoraProjectKind.LIBRARY)
        val pkg = AzoraManifestReader.read(root)
        assertTrue(pkg.name.matches(Regex("[a-z][a-z0-9_-]*")))
        assertTrue(pkg.module.matches(Regex("[a-z][a-z0-9]*")))
        assertNotEquals("func", pkg.module)
        assertTrue(root.resolve("src/${pkg.module}.az").isFile)
    }

    @Test fun existingSourcesArePreserved() {
        val main = root.resolve("src/main.az")
        main.parentFile.mkdirs()
        main.writeText("existing")
        AzoraProjectScaffolder.scaffold(root, "app", AzoraProjectKind.EXECUTABLE)
        assertEquals("existing", main.readText())
    }

    @Test fun workspaceMetadataDoesNotHideNestedMembers() {
        val manifest = AzoraManifestReader.parseAzon("""
            workspace: { name: "ws" members: ["a" "b"] }
            package: { license: "Apache-2.0" }
        """)
        assertEquals("ws", manifest.name)
        assertEquals(listOf("a", "b"), manifest.members)
        assertFalse(manifest.isExecutable)
    }

    @Test fun projectEntryRelativeToCustomSourceDirectory() {
        root.resolve("azora.azon").writeText("""project: { name: "game" entry: "start.az" src: "code" }""")
        root.resolve("code").mkdir()
        root.resolve("start.az").createNewFile()
        val entry = root.resolve("code/start.az").apply { createNewFile() }
        assertEquals(entry, AzoraManifestReader.read(root).entryFile)
    }

    @Test fun plainPackagesAreLibraries() {
        assertFalse(AzoraManifestReader.parseAzon("""package: {name: "core"}""").isExecutable)
    }
}
