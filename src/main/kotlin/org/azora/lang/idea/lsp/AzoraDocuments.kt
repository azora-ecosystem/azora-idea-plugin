/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import com.intellij.openapi.editor.Document
import java.util.concurrent.ConcurrentHashMap

/** Editor state outlives an AZLS connection. Mutations are serialized with outgoing requests. */
internal class AzoraDocuments {
    private val files = ConcurrentHashMap<String, OpenDocument>()
    private var version = 0

    operator fun get(uri: String) = files[uri]
    fun containsKey(uri: String) = files.containsKey(uri)
    fun remove(uri: String) = files.remove(uri)
    fun clear() = files.clear()
    fun snapshots(): List<OpenDocument> = files.values.toList()

    fun update(uri: String, document: Document): OpenDocument? {
        val stamp = document.modificationStamp
        val current = files[uri]
        if (current?.stamp == stamp && current.document === document) return null
        return OpenDocument(uri, document, ++version, stamp, document.immutableCharSequence)
            .also { files[uri] = it }
    }

    /** Give each replay a new identity and version so old callbacks and edits cannot match. */
    fun replay(): List<OpenDocument> = files.values.map { old ->
        old.copy(version = ++version).also { files[old.uri] = it }
    }
}

internal data class OpenDocument(
    val uri: String, val document: Document, val version: Int, val stamp: Long, val text: CharSequence,
)
