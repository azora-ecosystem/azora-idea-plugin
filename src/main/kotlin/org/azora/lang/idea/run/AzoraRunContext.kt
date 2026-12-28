/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.run

import org.azora.lang.idea.AzoraLexerAdapter
import org.azora.lang.idea.AzoraTokenTypes as Tokens

internal data class AzoraRunContext(val main: Boolean, val test: String?) {
    companion object {
        /** Null means no test action. The empty filter means all tests in the file. */
        fun at(text: String, offset: Int): AzoraRunContext {
            val lexer = AzoraLexerAdapter().apply { start(text) }
            var depth = 0
            var hasMain = false
            var hasTests = false
            var previous = ""
            var testStart = -1
            var filter: String? = null
            while (lexer.tokenType != null) {
                val type = lexer.tokenType!!
                if (type !in Tokens.IGNORABLE) {
                    if (depth == 0) {
                        val word = lexer.tokenText
                        if (previous == "func" && word == "main") hasMain = true
                        if (word == "test" && previous != "." && previous != "func") {
                            testStart = lexer.tokenStart
                            filter = ""
                        } else if (previous == "test" && testStart >= 0 && type == Tokens.STRING_LITERAL) {
                            filter = word.removeSurrounding("\"")
                        } else if (type == Tokens.L_BRACE && testStart >= 0) {
                            hasTests = true
                        } else {
                            testStart = -1
                            filter = null
                        }
                        previous = word
                    }
                    if (type == Tokens.L_BRACE) depth++
                    if (type == Tokens.R_BRACE && depth > 0 && --depth == 0) {
                        if (testStart >= 0 && offset in testStart until lexer.tokenEnd) {
                            return AzoraRunContext(false, filter)
                        }
                        testStart = -1
                        previous = ""
                    }
                }
                lexer.advance()
            }
            if (testStart >= 0 && depth > 0 && offset >= testStart) return AzoraRunContext(false, filter)
            return AzoraRunContext(hasMain, if (hasTests && (!hasMain || offset < 0)) "" else null)
        }
    }
}
