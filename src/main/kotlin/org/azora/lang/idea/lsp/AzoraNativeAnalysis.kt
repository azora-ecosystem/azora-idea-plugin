/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import com.google.gson.JsonParser
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** Native protocol 1 returns absolute UTF-16 offsets and separate UTF-8 byte columns. */
internal object AzoraNativeAnalysis {
    private const val MAX_BYTES = 8L * 1024 * 1024

    /** Null leaves diagnostics to AZLS. An empty list is a valid clean native result. */
    fun analyze(
        binary: File, file: File, text: String, version: Int,
        inputs: NativeInputs = NativeInputs(), current: () -> Boolean,
    ): List<Diagnostic>? {
        if (!current() || text.length > MAX_BYTES || !file.isFile) return null
        return try {
            val scratch = Files.createTempDirectory("azora-analysis-").toFile().canonicalFile
            try {
                val sources = AzoraNativeSources(scratch.resolve("sources"), inputs, current)
                val target = sources.prepare(file, text)
                if (!current()) return null
                val output = scratch.resolve("diagnostics.json")
                val process = ProcessBuilder(binary.absolutePath, "analyze", target.absolutePath, "--version=$version")
                    .directory(scratch).redirectOutput(output).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                try {
                    val timeout = if (scratch.resolve("sources/engine").isDirectory) 120L else 30L
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeout)
                    while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
                        if (!current() || System.nanoTime() > deadline || output.length() > MAX_BYTES) return null
                    }
                    if (process.exitValue() != 0 || !current() || output.length() > MAX_BYTES) return null
                    decode(output.readText(), target.canonicalPath, text, version)
                } finally {
                    if (process.isAlive) process.destroyForcibly()
                }
            } finally {
                scratch.deleteRecursively()
            }
        } catch (_: IOException) {
            null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    fun decode(json: String, path: String, text: String, version: Int): List<Diagnostic>? {
        try {
            val response = JsonParser.parseString(json).asJsonObject
            if (response["protocol"]?.asInt != 1 || response["version"]?.asInt != version) return null
            if (response["completeness"]?.asString !in setOf("complete", "partial", "recovered", "blocked")) return null
            val lines = mutableListOf(0)
            text.forEachIndexed { index, c -> if (c == '\n') lines.add(index + 1) }
            fun position(offset: Int): Position {
                val found = lines.binarySearch(offset)
                val line = if (found >= 0) found else -found - 2
                return Position(line, offset - lines[line])
            }
            val result = mutableListOf<Diagnostic>()
            for (entry in response["diagnostics"]?.asJsonArray ?: return null) {
                val item = entry.asJsonObject
                val source = item["source"]?.asString ?: return null
                if (source != path) continue
                val start = item["start"]?.asInt ?: return null
                val end = item["end"]?.asInt ?: return null
                if (start !in 0..text.length || end !in start..text.length) return null
                val level = when (item["severity"]?.asString) {
                    "error" -> DiagnosticSeverity.Error
                    "warning" -> DiagnosticSeverity.Warning
                    "hint" -> DiagnosticSeverity.Hint
                    "info" -> DiagnosticSeverity.Information
                    else -> return null
                }
                val range = Range(position(start), position(end))
                val message = item["message"]?.asString ?: return null
                val diagnostic = Diagnostic(range, message, level, "azora")
                diagnostic.setCode(item["code"]?.asString ?: return null)
                result.add(diagnostic)
            }
            // A response containing only foreign spans cannot certify a clean editor buffer.
            if (result.isEmpty() && response["diagnostics"].asJsonArray.size() != 0) return null
            return result
        } catch (_: RuntimeException) {
            return null // Unrecognized response from a different SDK.
        }
    }
}
