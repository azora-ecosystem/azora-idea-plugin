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

class NativeEngineTest {
    @TempDir lateinit var root: File
    private val source get() = root.resolve("src/main.az").apply { parentFile.mkdirs(); createNewFile() }
    private val engine get() = File(System.getProperty("azora.test.engine").also { assumeTrue(it != null) })
    private val compiler get() = File(System.getProperty("azora.test.native").also { assumeTrue(it != null) })
    private val good = "import engine\nfunc probe(): Vec3 = vec3Zero()\nfunc main() {}\n"
    private fun analyze(text: String, home: File? = engine) = AzoraNativeAnalysis.analyze(
        compiler, source, text, 9, NativeInputs(engineHome = home)
    ) { true }

    @Test fun declaredRealFacadeResolvesReexports() {
        root.resolve("azora.azon").writeText("""
            project: {name: "game"}
            dependencies: {azora-engine: {path: "${engine.resolve("packages/azora-engine").invariantSeparatorsPath}"}}
        """)
        assertEquals(emptyList<Any>(), analyze(good, root.resolve("wrong")))
    }

    @Test fun realMathModuleReportsUnknownCallInEditor() {
        val text = good.replace("import engine", "import engine.math")
        assertEquals(emptyList<Any>(), analyze(text))
        val bad = text.replace("vec3Zero()", "missingVector()")
        val problem = analyze(bad)!!.single { it.message.contains("missingVector") }
        assertEquals("AZ-SYM-0001", problem.code.left)
        assertEquals(Position(1, 21), problem.range.start)
    }

    @Test fun enginePackageCanBeEditedDirectly() {
        val file = engine.resolve("packages/azora-math/src/vec.az")
        val before = file.readText()
        val result = AzoraNativeAnalysis.analyze(compiler, file, before, 9, NativeInputs(engineHome = engine)) { true }
        assertEquals(emptyList<Any>(), result)
        assertEquals(before, file.readText())
    }

    @Test fun studioTemplateCanResolveEngineWithoutManifest() {
        val scratch = root.resolve("scratch")
        val target = AzoraNativeSources(scratch, NativeInputs(engineHome = engine)) { true }.prepare(source, good)
        assertTrue(target.parentFile.resolve("engine/engine.az").isFile)
        assertTrue(target.parentFile.resolve("engine/math/vec.az").isFile)
        assertTrue(target.parentFile.resolve("engine/ecs/ecs.az").isFile)
    }

    @Test fun siblingImportUsesOnlyMatchingPackageClosure() {
        source.resolveSibling("scene.az").writeText("import engine.math.vec\n")
        val dest = root.resolve("scratch")
        AzoraNativeSources(dest, NativeInputs(engineHome = engine)) { true }.prepare(source, "func main() {}")
        assertTrue(dest.resolve("engine/math/vec.az").isFile)
        assertFalse(dest.resolve("engine/engine.az").exists())
    }

    @Test fun noConfiguredEngineFallsBackWithoutFakeDiagnostics() {
        assertNull(analyze(good, root.resolve("missing")))
    }

    @Test fun nearbyEngineDiscovery() {
        val dir = root.resolve("azora-engine")
        dir.resolve("packages/azora-engine").mkdirs()
        dir.resolve("packages/azora-engine/package.azon").writeText("package: {name: \"azora-engine\"}")
        assertEquals(dir.canonicalFile, NativeEngine.locate(source, null, null))
    }
}
