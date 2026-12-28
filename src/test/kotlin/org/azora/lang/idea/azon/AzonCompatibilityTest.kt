/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.azon

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AzonCompatibilityTest {
    @Test fun jsonObjectAfterComments() {
        val doc = AzonParser.parse("""/* data */ {"a": [1,2], "b": {"value": true}}""")
        assertTrue(doc.isValid)
        assertEquals(2, doc["a"]!!.items.size)
        assertEquals(true, doc["b"]!!["value"]!!.asBoolean)
    }

    @Test fun hashCommentsAndStringLiteralsAreDistinct() {
        val doc = AzonParser.parse("name: \"#app\" # comment }\nkey: true")
        assertTrue(doc.isValid)
        assertEquals("#app", doc["name"]?.asString)
        assertEquals(true, doc["key"]?.asBoolean)
        val lexer = AzonLexer()
        lexer.start("# comment\nkey: true")
        assertEquals(AzonTokenTypes.COMMENT, lexer.tokenType)
        assertEquals("# comment", lexer.tokenText)
    }

    @Test fun unicodeKeysAndSurrogatePairs() {
        val doc = AzonParser.parse(""""\u0061": "\uD83D\uDC08"""")
        assertEquals("🐈", doc["a"]?.asString)
    }

    @Test fun invalidEscapesAreReported() {
        listOf("\\u", "\\u012", "\\u00z0").forEach {
            assertFalse(AzonParser.parse("x: \"$it\"").isValid)
        }
    }

    @Test fun unfinishedBlockCommentReportsOpeningLine() {
        val problem = AzonParser.parse("a: 2\n/* missing\n").problems.single()
        assertEquals(2, problem.line)
        assertEquals(5, problem.offset)
    }

    @Test fun bareNamesAndNumericSeparators() {
        val doc = AzonParser.parse("target: web-wasm count: 10_000 ratio: -1.5e2")
        assertTrue(doc.isValid)
        assertEquals("web-wasm", doc["target"]?.asString)
        assertEquals(10000, doc["count"]?.asInt)
        assertEquals(-150, doc["ratio"]?.asInt)
    }

    @Test fun trailingContentAfterRootIsRejected() {
        assertFalse(AzonParser.parse("{} name: 7").isValid)
    }

    @Test fun largeInvalidInputBoundsErrorCountAndNesting() {
        for (text in listOf("[".repeat(20000), "{x:".repeat(20000), "?".repeat(20000))) {
            val doc = AzonParser.parse("x: [$text")
            assertTrue(doc.problems.size in 1..100)
        }
    }
}
