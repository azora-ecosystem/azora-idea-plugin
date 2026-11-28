/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */

package org.azora.lang.idea.annotator

import com.intellij.codeInsight.daemon.impl.DaemonTooltipActionProvider
import com.intellij.openapi.components.service
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.azora.lang.idea.AzoraFileType
import org.azora.lang.idea.lsp.AzoraLspService

class AzoraQuickFixTest : BasePlatformTestCase() {
    fun testHoverButtonRenamesUnusedReactiveConstructorReceiverWithCaretOutsideWarning() {
        val file = myFixture.configureByText(AzoraFileType.INSTANCE, """
            pack Spacer { }
            impl Spacer {
                react ctor (anchor: Anchor!).(key: String = ""): Entity {
                    return Shape(key: <caret>key)
                }
            }
        """.trimIndent())

        val warning = myFixture.doHighlighting().single { it.description == "Parameter 'anchor' is never used" }
        val action = DaemonTooltipActionProvider().getTooltipAction(warning, myFixture.editor, file)
        assertNotNull(action)
        assertEquals("Rename to '_'", action!!.text)
        action.execute(myFixture.editor, null)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertTrue(myFixture.editor.document.text.contains("react ctor (_: Anchor!)"))
    }

    fun testCompilerRenameFixEditsTheSourceDocument() {
        val file = myFixture.configureByText("unused.az", "func main() {\n    fin forgo<caret>tten = 1\n}\n")
        val service = project.service<AzoraLspService>()
        val document = myFixture.editor.document
        val virtualFile = file.virtualFile
        PlatformTestUtil.waitWithEventsDispatching("AZLS rename action", {
            service.snapshot(virtualFile, document).actions.any { it.title == "Rename unused 'forgotten' to '_'" }
        }, 10)
        val action = myFixture.findSingleIntention("Rename unused 'forgotten' to '_'")
        assertNotNull("The IDE must be able to execute the compiler fix as a ModCommand", action.asModCommandAction())
        myFixture.launchAction(action)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        myFixture.checkResult("func main() {\n    fin _ = 1\n}\n")
    }

    fun testRenameUnusedReactiveConstructorReceiver() {
        myFixture.configureByText(AzoraFileType.INSTANCE, """
            pack Spacer { }
            impl Spacer {
                react ctor (an<caret>chor: Anchor!).(key: String = ""): Entity {
                    return Shape(key: key)
                }
            }
        """.trimIndent())

        val action = myFixture.findSingleIntention("Rename to '_'")
        assertNotNull("The IDE must be able to execute the editor fix as a ModCommand", action.asModCommandAction())
        myFixture.launchAction(action)

        myFixture.checkResult("""
            pack Spacer { }
            impl Spacer {
                react ctor (_: Anchor!).(key: String = ""): Entity {
                    return Shape(key: key)
                }
            }
        """.trimIndent())
    }

    fun testHoverButtonRemovesUnusedFunction() {
        val file = myFixture.configureByText(AzoraFileType.INSTANCE, """
            func helper(): Int = 42

            func main() {
                <caret>println(1)
            }
        """.trimIndent())

        val warning = myFixture.doHighlighting().single { it.description == "Function 'helper' is never used" }
        val action = DaemonTooltipActionProvider().getTooltipAction(warning, myFixture.editor, file)
        assertNotNull(action)
        assertEquals("Remove unused function 'helper'", action!!.text)
        action.execute(myFixture.editor, null)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals("func main() {\n    println(1)\n}", myFixture.editor.document.text.trimStart())
    }
}
