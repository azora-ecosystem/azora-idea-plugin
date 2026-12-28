/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import org.azora.lang.idea.azon.AzonParser
import org.azora.lang.idea.azon.AzonValue
import org.azora.lang.idea.build.AzoraDependency
import org.azora.lang.idea.build.AzoraManifestReader
import java.io.File
import java.io.IOException

internal data class NativePackageLocation(
    val root: File,
    val checkout: File? = null,
    val vendored: AzonValue? = null,
)

/** Read the CLI's lock and materialized packages. No git, fetch, build or lockfile writes in the editor. */
internal class NativePackageResolver(private val owner: File, private val inputs: NativeInputs) {
    private val lockRoot by lazy {
        generateSequence(owner.parentFile) { it.parentFile }.firstOrNull { dir ->
            AzoraManifestReader.findManifest(dir) != null &&
                AzoraManifestReader.read(dir).members.any { dir.resolve(it).canonicalFile == owner }
        } ?: owner
    }
    private val lockFile by lazy { lockRoot.resolve("azora.lock").also(inputs.track) }
    private val entries by lazy {
        if (!lockFile.isFile || lockFile.length() > 2_000_000) throw IOException("Unavailable azora.lock")
        val doc = AzonParser.parse(lockFile.readText())
        if (!doc.isValid || doc["version"]?.asInt != 1) throw IOException("Unsupported azora.lock")
        val packages = doc["packages"]?.items.orEmpty()
        packages.associateBy { it["name"]?.asString ?: throw IOException("Missing locked name") }.also {
            if (it.size != packages.size) throw IOException("Ambiguous azora.lock")
        }
    }
    private val vendorAvailable by lazy {
        val copy = lockRoot.resolve("vendor/azora.lock").also(inputs.track)
        copy.isFile && copy.length() == lockFile.length() && copy.readText() == lockFile.readText()
    }

    fun resolve(edge: AzoraDependency, parent: NativePackageLocation?): NativePackageLocation {
        val path = edge.path
        if ((path == null) == (edge.git == null)) throw IOException("Expected a single dependency source")
        if (path != null && parent?.vendored == null) {
            val root = path.canonicalFile
            val checkout = parent?.checkout
            if (checkout != null && !root.startsWith(checkout)) throw IOException("Path leaves checkout")
            if (root.isDirectory) return NativePackageLocation(root, checkout)
        }

        val locked = entries[edge.name] ?: throw IOException("Package is not locked")
        val relative = locked["path"]?.asString.orEmpty()
        if (edge.git != null) {
            val revision = locked["rev"]?.asString
            if (locked["source"]?.asString != "git" || locked["url"]?.asString != edge.git ||
                locked["reference"]?.asString != edge.reference || revision == null ||
                !revision.matches(Regex("[0-9a-f]{40}|[0-9a-f]{64}"))) throw IOException("Stale Git lock")
            val id = cacheId(edge.git)
            for (home in inputs.cacheHomes) {
                val checkout = home.resolve("git/checkouts/$id/${revision.take(12)}").canonicalFile
                if (!checkout.isDirectory) continue
                val root = checkout.resolve(relative).canonicalFile
                if (!root.startsWith(checkout)) throw IOException("Invalid Git package path")
                return NativePackageLocation(root, checkout)
            }
        } else {
            val from = parent?.vendored
            val expected = if (from != null) {
                if (listOf("source", "url", "rev").any { from[it] != locked[it] }) throw IOException("Stale vendor source")
                val original = lockRoot.resolve(from["path"]?.asString.orEmpty())
                original.resolve(requireNotNull(path).relativeTo(parent.root))
            } else {
                if (locked["source"]?.asString != "path") throw IOException("Stale path lock")
                requireNotNull(path)
            }
            if (expected.normalize() != lockRoot.resolve(relative).normalize()) throw IOException("Stale path lock")
        }
        if (!vendorAvailable) throw IOException("Package unavailable offline")
        val base = lockRoot.resolve("vendor/packages").canonicalFile
        val root = base.resolve(edge.name).canonicalFile
        if (root.parentFile != base || !root.isDirectory) throw IOException("Invalid vendor package")
        return NativePackageLocation(root, vendored = locked)
    }

    companion object {
        /** Mirrors the CLI's URL basename and 64-bit FNV-1a cache key. */
        fun cacheId(url: String): String {
            val name = url.trimEnd('/').substringAfterLast('/').removeSuffix(".git")
                .filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "repository" }
            var hash = 0xcbf29ce484222325uL
            for (byte in url.toByteArray()) hash = (hash xor byte.toUByte().toULong()) * 0x100000001b3uL
            return "$name-${hash.toString(16).padStart(16, '0')}"
        }
    }
}
