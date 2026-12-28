/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.Position
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File

class AzoraNativeAnalysisTest {
    private val text = "🐈\nșț problem"
    private val json = """{"protocol":1,"version":7,"completeness":"complete","diagnostics":[{"source":"a.az","start":6,"end":13,"startByte":5,"code":"AZ-T","message":"problem","severity":"warning"}]}"""
    private fun decode(input: String) = AzoraNativeAnalysis.decode(input, "a.az", text, 7)

    @Test fun utf16OffsetsTakePrecedenceOverByteColumns() {
        val diagnostic = decode(json)!!.single()
        assertEquals(Position(1, 3), diagnostic.range.start)
        assertEquals(Position(1, 10), diagnostic.range.end)
        assertEquals("AZ-T", diagnostic.code.left)
        assertEquals(DiagnosticSeverity.Warning, diagnostic.severity)
    }

    @ParameterizedTest @ValueSource(strings = ["{}", "[]", "bad response", "null", "{}{}"])
    fun unknownProtocolFallsBack(input: String) = assertNull(decode(input))

    @Test fun invalidRepliesCannotClearLiveDiagnostics() {
        for ((key, replacement) in listOf(
            "protocol\":1" to "protocol\":2", "version\":7" to "version\":8",
            "a.az" to "other.az", "warning" to "unexpected", "13" to "14",
            "13" to "4", "6" to "-1"
        )) assertNull(decode(json.replace(key, replacement)), key)
    }

    @ParameterizedTest @ValueSource(strings = ["error", "warning", "info", "hint"])
    fun supportedSeverities(severity: String) {
        val level = decode(json.replace("warning", severity))!!.single().severity
        assertEquals(if (severity == "info") "information" else severity, level.name.lowercase())
    }

    @Test fun incompleteSnapshotCannotEraseEditorDiagnostics() {
        assertNull(decode(json.replace(":\"complete\"", ":\"unavailable\"")))
    }

    @Test fun cleanSnapshotIsDifferentFromUnavailableCompiler() {
        assertEquals(0, decode("""{"protocol":1,"version":7,"completeness":"complete","diagnostics":[]}""")!!.size)
    }

    @Test fun realNativeSnapshotUsesUnsavedSourceWithoutMutatingProject(@TempDir root: File) {
        val executable = System.getProperty("azora.test.native")
        assumeTrue(executable != null)
        val compiler = File(executable)
        val file = root.resolve("main.az").apply { writeText("func main() {}") }
        val text = "// 🐈\nfunc main() {\n    missing()\n}"
        fun analyze(source: String) = AzoraNativeAnalysis.analyze(compiler, file, source, 42) { true }
        val error = analyze(text)!!.first()
        assertEquals("AZ-SYM-0001", error.code.left)
        assertEquals(Position(2, 4), error.range.start)
        assertEquals(Position(2, 11), error.range.end)
        assertTrue(analyze("func main() {}")!!.isEmpty())
        assertEquals("func main() {}", file.readText())
        assertEquals(listOf("main.az"), root.list()!!.toList())
        assertNull(AzoraNativeAnalysis.analyze(compiler, file, text, 43) { false })
    }

    @Test fun missingDependencyLeavesWorkspaceServerInCharge(@TempDir root: File) {
        val file = root.resolve("main.az").apply { createNewFile() }
        root.resolve("azora.azon").writeText("""project: {name: "app"} dependencies: {core: {path: "../core"}}""")
        assertNull(AzoraNativeAnalysis.analyze(File("unused"), file, "", 1) { true })
    }
}
