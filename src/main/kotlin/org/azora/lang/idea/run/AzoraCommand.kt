/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.run

import org.azora.lang.idea.build.AzoraManifestReader
import java.io.File

/** The native CLI only supports a compiled single file or WebAssembly under --watch. */
internal data class AzoraCommand(val directory: File, val arguments: List<String>) {
    companion object {
        fun create(file: File, mode: String, target: String, filter: String = "", watch: Boolean = false): AzoraCommand {
            require(target in SUPPORTED_RUN_TARGETS) { "Unsupported Azora target: $target" }
            require(mode == MODE_RUN || mode == MODE_TEST) { "Unknown Azora mode: $mode" }
            val source = file.absoluteFile
            val testing = mode == MODE_TEST
            val manifest = generateSequence(source.parentFile) { it.parentFile }
                .mapNotNull { AzoraManifestReader.findManifest(it) }.firstOrNull()
            val pkg = manifest?.parentFile?.let(AzoraManifestReader::read)
            val project = pkg?.root?.takeIf {
                manifest.extension == "azon" && pkg.isExecutable &&
                    pkg.entryFile?.normalize() == source.normalize() && !testing &&
                    (target != "interpret" || watch) &&
                    org.azora.lang.idea.azon.AzonParser.parse(manifest.readText())["project"] != null
            }
            val args = buildList {
                add(if (testing) "test" else "run")
                if (project == null) add(source.path) else {
                    add("--project")
                    add(project.path)
                }
                if (testing) {
                    add("--strict")
                    if (filter.isNotEmpty()) add("--filter=$filter")
                }
                val live = !testing && (watch || target == "web-wasm" || target == "native" && project == null)
                if (live) add("--watch")
                if (target == "native" && (testing || live)) add("--llvm")
                if (target == "web-wasm") add("--wasm")
            }
            return AzoraCommand(project ?: source.parentFile, args)
        }
    }
}
