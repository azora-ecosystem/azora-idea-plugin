/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import com.google.gson.JsonParser
import org.azora.lang.idea.build.AzoraManifestReader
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
    fun analyze(binary: File, file: File, text: String, version: Int, current: () -> Boolean): List<Diagnostic>? {
        if (!current() || text.length > MAX_BYTES || !file.isFile) return null
        return try {
            val root = generateSequence(file.parentFile) { it.parentFile }
                .firstOrNull { AzoraManifestReader.findManifest(it) != null }
            val pkg = root?.let(AzoraManifestReader::read)
            // Standalone analyze does not resolve a package graph or Engine imports.
            if (!pkg?.dependencies.isNullOrEmpty() || engineImport.containsMatchIn(text)) return null
            val folder = pkg?.root?.resolve(pkg.src)?.normalize()?.takeIf {
                it.startsWith(root) && file.startsWith(it)
            } ?: file.parentFile
            if (Files.isSymbolicLink(folder.toPath())) return null
            val scratch = Files.createTempDirectory("azora-analysis-").toFile()
            try {
                val target = scratch.resolve("src").resolve(file.relativeTo(folder).path)
                target.parentFile.mkdirs()
                target.writeText(text)
                // Never put a second copy of this declaration in the user's source tree.
                var remaining = MAX_BYTES
                var count = 0
                val tree = folder.walkTopDown().maxDepth(32).onEnter {
                    it != scratch && !Files.isSymbolicLink(it.toPath()) && (it == folder || !it.name.startsWith('.') &&
                        it.name !in setOf("build", "dist", "vendor", "node_modules"))
                }
                for (other in tree) {
                    if (++count > 2048 || !current()) return null
                    if (other == file || other.name == "main.az" || other.extension != "az" ||
                        Files.isSymbolicLink(other.toPath()) || !other.isFile) continue
                    remaining -= other.length()
                    if (remaining < 0) return null
                    other.copyTo(scratch.resolve("src").resolve(other.relativeTo(folder).path))
                }
                val output = scratch.resolve("diagnostics.json")
                val process = ProcessBuilder(binary.absolutePath, "analyze", target.absolutePath, "--version=$version")
                    .directory(scratch).redirectOutput(output).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                try {
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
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

    private val engineImport = Regex("""(?m)^\s*import\s+engine\b""")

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
                if (item["source"]?.asString != path) return null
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
            return result
        } catch (_: RuntimeException) {
            return null // Unrecognized response from a different SDK.
        }
    }
}
