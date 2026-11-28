/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */

package org.azora.lang.idea.annotator

import com.intellij.codeInsight.intention.IntentionAction
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo
import com.intellij.modcommand.ActionContext
import com.intellij.modcommand.ModCommand
import com.intellij.modcommand.ModCommandAction
import com.intellij.modcommand.ModUpdateFileText
import com.intellij.modcommand.Presentation
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile

/** An editor inspection's text change, bound to the snapshot it inspected. */
internal class AzoraReplacementFix(
    private val title: String,
    private val file: VirtualFile,
    private val stamp: Long,
    private val range: TextRange,
    private val replacement: String,
) : ModCommandAction, DumbAware {
    override fun getFamilyName(): String = "Azora"

    override fun getPresentation(context: ActionContext): Presentation? =
        currentDocument(context)?.let { Presentation.of(title) }

    override fun perform(context: ActionContext): ModCommand {
        val document = currentDocument(context) ?: return ModCommand.nop()
        val before = document.text
        val after = before.replaceRange(range.startOffset, range.endOffset, replacement)
        val fragment = ModUpdateFileText.Fragment(range.startOffset, range.length, replacement.length)
        return ModUpdateFileText(file, before, after, listOf(fragment))
    }

    private fun currentDocument(context: ActionContext): Document? {
        val original = context.file().originalFile
        if (original.virtualFile != file) return null
        return original.viewProvider.document?.takeIf {
            it.modificationStamp == stamp && range.endOffset <= it.textLength
        }
    }
}

/** Keep a stable tooltip label and expose the command to IntelliJ's intention executor. */
internal fun ModCommandAction.asAzoraIntention(title: String): IntentionAction =
    object : IntentionAction by asIntention(), DumbAware {
        override fun getText(): String = title

        override fun asModCommandAction(): ModCommandAction = this@asAzoraIntention

        override fun generatePreview(project: Project, editor: Editor, file: PsiFile): IntentionPreviewInfo =
            this@asAzoraIntention.generatePreview(ActionContext.from(editor, file))
    }
