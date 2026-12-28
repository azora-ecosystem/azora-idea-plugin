/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.lsp

import com.intellij.openapi.editor.impl.DocumentImpl
import org.eclipse.lsp4j.Position
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AzoraDocumentsTest {
    private val files = AzoraDocuments()
    private val uri = "file:///main.az"

    @Test fun queuedEditsReplayOnlyLatestText() {
        files.update(uri, DocumentImpl("one"))
        val before = files.update(uri, DocumentImpl("two"))!!
        val replay = files.replay().single()
        assertEquals("two", replay.text.toString())
        assertNotSame(before, replay)
        assertTrue(replay.version > before.version)
        assertSame(replay, files[uri])
    }

    @Test fun unchangedDocumentNeedsNoNotification() {
        val document = DocumentImpl("first")
        files.update(uri, document)
        assertNull(files.update(uri, document))
        files.replay()
        assertNull(files.update(uri, document))
    }

    @Test fun closedDocumentsStayClosedAcrossRestart() {
        files.update(uri, DocumentImpl(""))
        files.update("other", DocumentImpl("other"))
        files.remove(uri)
        assertEquals("other", files.replay().single().uri)
    }

    @Test fun reopenCannotReuseVersionForAnOldEdit() {
        val doc = DocumentImpl("one")
        val version = files.update(uri, doc)!!.version
        files.remove(uri)
        assertTrue(files.update(uri, doc)!!.version > version)
    }

    @Test fun offsetsAreUtf16AndCannotSpillOntoNextLine() {
        val doc = DocumentImpl("🐈\nx")
        assertEquals(2, AzoraLspCodec.offset(doc, Position(0, 2)))
        assertEquals(3, AzoraLspCodec.offset(doc, Position(1, 0)))
        listOf(Position(0, 3), Position(1, -1), Position(2, 0), Position(-1, 0)).forEach {
            assertNull(AzoraLspCodec.offset(doc, it))
        }
    }

    @Test fun unknownAndEmptyTokensStillAdvanceDeltas() {
        val data = listOf(0, 1, 3, 500, 0, 0, 4, 0, 2, 0, 0, 2, 1, 5, 0, 1, 2)
        assertEquals(listOf(LspSemanticToken(0, 7, 1, "type")), AzoraLspCodec.decodeSemanticTokens(data))
    }

    @Test fun corruptDeltasAndOverflowCannotProduceInvalidRanges() {
        for (delta in listOf(-1, Int.MAX_VALUE)) {
            val data = listOf(0, 2, 1, 5, 0, 0, delta, 1, 5, 0)
            assertEquals(1, AzoraLspCodec.decodeSemanticTokens(data).size)
        }
        assertTrue(AzoraLspCodec.decodeSemanticTokens(listOf(-1, 2, 2, 1, 0)).isEmpty())
    }
}
