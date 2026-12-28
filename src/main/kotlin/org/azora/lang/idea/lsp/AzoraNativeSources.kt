/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import org.azora.lang.idea.build.AzoraManifest
import org.azora.lang.idea.build.AzoraManifestReader
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Inputs shared by one cancellable analysis. All source copies live under the private scratch directory. */
internal data class NativeInputs(
    val buffers: Map<File, CharSequence> = emptyMap(),
    val track: (File) -> Unit = {},
    val engineHome: File? = System.getenv("AZORA_ENGINE_HOME")?.takeIf { it.isNotBlank() }?.let(::File),
    val sdk: File? = null,
    val cacheHomes: List<File> = listOfNotNull(
        System.getenv("AZORA_HOME")?.let(::File), File(System.getProperty("user.home"), ".azora"),
    ),
)

/**
 * The standalone analyzer scans the directory of its entry file. Put the active buffer
 * at that root even when it lives several levels down in a project's source tree.
 * Library paths use the same module prefix as BuildPlan::of in the native compiler.
 */
internal class AzoraNativeSources(
    private val destination: File,
    private val inputs: NativeInputs,
    private val current: () -> Boolean,
) {
    private lateinit var resolver: NativePackageResolver
    private val requested = linkedSetOf<String>()
    private val modules = mutableSetOf<String>()
    private val packages = mutableMapOf<String, File>()
    private val visiting = mutableSetOf<File>()
    private var bytesLeft = 32L * 1024 * 1024
    private var entriesLeft = 8192

    fun prepare(file: File, text: String): File {
        val active = file.canonicalFile
        val root = generateSequence(active.parentFile) { it.parentFile }
            .firstOrNull { AzoraManifestReader.findManifest(it) != null }
        val manifest = root?.let(::readManifest)
        val owner = manifest?.takeIf { !it.isWorkspace && active.startsWith(sourceDirectory(it)) }
        val directory = owner?.let(::sourceDirectory) ?: active.parentFile
        destination.mkdirs()
        val target = destination.resolve("editor.az")
        target.writeText(text)
        collectImports(text)
        val project = owner?.isProject == true
        copySources(directory, if (project) "" else owner?.module.orEmpty(), active,
            if (project) owner?.entryFile?.canonicalFile else null)
        resolver = NativePackageResolver(owner?.root ?: directory, inputs)
        if (owner != null) {
            visiting.add(requireNotNull(owner.root))
            visitDependencies(owner)
        }
        val missing = requested.filterNotTo(linkedSetOf()) { path ->
            modules.any { module -> path == module || module != "engine" && path.startsWith("$module.") }
        }
        if (missing.isNotEmpty()) {
            val declared = packages.values.firstOrNull { it.parentFile.name == "packages" &&
                it.parentFile.resolve("azora-engine/package.azon").isFile }?.parentFile?.parentFile
            val home = declared ?: NativeEngine.locate(active, inputs.engineHome, inputs.sdk)
                ?: throw IOException("Engine sources unavailable")
            for (rootDir in NativeEngine.packages(home, missing)) {
                val pkg = readManifest(rootDir)
                visitPackage(pkg.name, NativePackageLocation(rootDir))
            }
        }
        return target
    }

    private fun readManifest(root: File): AzoraManifest {
        val file = AzoraManifestReader.findManifest(root) ?: throw IOException("Missing package manifest")
        inputs.track(file)
        if (file.length() > 1024 * 1024) throw IOException("Manifest too large")
        return AzoraManifestReader.read(root).also {
            if (it.file == null) throw IOException("Unreadable package manifest")
        }
    }

    private fun sourceDirectory(manifest: AzoraManifest): File {
        val root = manifest.root ?: throw IOException("Package without root")
        val dir = root.resolve(manifest.src).canonicalFile
        if (!dir.startsWith(root)) throw IOException("Source directory outside package")
        return dir
    }

    private fun visitDependencies(owner: AzoraManifest, origin: NativePackageLocation? = null) {
        for (edge in owner.dependencies) {
            checkBudget()
            val location = resolver.resolve(edge, origin)
            // Studio can point the facade at the workspace instead of its package.
            val facade = location.root.resolve("packages/azora-engine")
            if (edge.name == "azora-engine" && facade.resolve("package.azon").isFile) {
                visitPackage(edge.name, location.copy(root = facade.canonicalFile))
            } else visitPackage(edge.name, location)
        }
    }

    private fun visitPackage(name: String, location: NativePackageLocation) {
        val root = location.root
        if (root in visiting || visiting.size >= 96) throw IOException("Invalid dependency chain")
        val previous = packages.putIfAbsent(name, root)
        if (previous != null) {
            if (previous != root) throw IOException("Conflicting package names")
            return
        }
        val pkg = readManifest(root)
        if (pkg.name != name || pkg.isWorkspace) throw IOException("Wrong package")
        visiting.add(root)
        visitDependencies(pkg, location)
        visiting.remove(root)
        copySources(sourceDirectory(pkg), pkg.module)
    }

    private fun collectImports(text: String) {
        engineImport.findAll(text).forEach { requested += it.groupValues[1] }
    }

    private fun checkBudget() {
        if (!current() || --entriesLeft < 0 || bytesLeft < 0) throw IOException("Snapshot cancelled or too large")
    }

    private fun copySources(folder: File, module: String, active: File? = null, entry: File? = null) {
        if (!folder.isDirectory) throw IOException("Missing source directory")
        if (module.isNotEmpty() && (!moduleName.matches(module) || module == "std" || module.startsWith("std.")))
            throw IOException("Invalid package module")
        if (module.isNotEmpty()) modules.add(module)
        inputs.track(folder)
        val prefix = if (module.isEmpty()) destination else destination.resolve(module.replace('.', '/'))
        val tree = folder.walkTopDown().maxDepth(32).onEnter {
            it != destination.parentFile && !Files.isSymbolicLink(it.toPath()) &&
                (it == folder || !it.name.startsWith('.') && it.name !in excluded)
        }.onFail { _, error -> throw error }
        for (other in tree) {
            checkBudget()
            if (other == active || other == entry || other.extension != "az" ||
                Files.isSymbolicLink(other.toPath()) || !other.isFile) continue
            val relative = other.relativeTo(folder)
            // The CLI ignores every library named main.az, even inside dependency packages.
            val path = if (other.name == "main.az") relative.resolveSibling("package-main.az") else relative
            val output = if (prefix == destination && path.path == "editor.az")
                destination.resolve("library-editor.az") else prefix.resolve(path)
            if (output.exists()) throw IOException("Duplicate library path")
            val buffer = inputs.buffers[other]
            bytesLeft -= buffer?.let { it.length * 3L } ?: other.length()
            if (bytesLeft < 0) throw IOException("Snapshot too large")
            output.parentFile.mkdirs()
            if (buffer != null) output.writeText(buffer.toString()) else other.copyTo(output)
            if (active != null) collectImports(output.readText())
        }
    }

    private companion object {
        val excluded = setOf("build", "dist", "vendor", "node_modules")
        val moduleName = Regex("""[\p{L}_][\p{L}\p{N}_]*(?:\.[\p{L}_][\p{L}\p{N}_]*)*""")
        val engineImport = Regex("""(?m)^\s*(?:exposed\s+)?import\s+(engine(?:\.\w+)*)\b""")
    }
}
