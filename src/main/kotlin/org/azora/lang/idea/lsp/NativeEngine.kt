/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import org.azora.lang.idea.build.AzoraManifestReader
import java.io.File
import java.io.IOException

/** An Engine installation may be an SDK bundle, a workspace checkout or a Studio library. */
internal object NativeEngine {
    fun home(folder: File): File? = sequenceOf(folder, folder.resolve("engine"))
        .firstOrNull { it.resolve("packages/azora-engine/package.azon").isFile }?.canonicalFile

    fun locate(file: File, configured: File?, sdk: File?): File? {
        if (configured != null) return home(configured)
        for (dir in generateSequence(file.parentFile) { it.parentFile }) {
            home(dir)?.let { return it }
            home(dir.resolve("azora-engine"))?.let { return it }
        }
        if (sdk != null) {
            home(sdk)?.let { return it }
            sdk.parentFile?.resolve("azora-engine")?.let(::home)?.let { return it }
        }
        val library = File(System.getProperty("user.home"), ".azora/libraries/azora-engine")
        return library.listFiles()?.mapNotNull(::home)?.singleOrNull()
    }

    /** Prefer the longest module prefix, e.g. engine.math for engine.math.vec. */
    fun packages(home: File, imports: Set<String>): Set<File> {
        val packages = home.resolve("packages").canonicalFile
        val candidates = packages.listFiles().orEmpty().filter {
            it.isDirectory && it.canonicalFile.parentFile == packages && it.resolve("package.azon").isFile
        }.map { it.canonicalFile to AzoraManifestReader.read(it).module }
            .filter { (_, module) -> module == "engine" || module.startsWith("engine.") }
        return imports.mapTo(linkedSetOf()) { path ->
            candidates.filter { (_, module) -> path == module || path.startsWith("$module.") }
                .maxByOrNull { it.second.length }?.first ?: throw IOException("Missing Engine package")
        }
    }
}
