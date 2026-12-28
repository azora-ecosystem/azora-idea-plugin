/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.project

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.project.ProjectManager
import org.azora.lang.idea.lsp.AzoraLspService
import org.azora.lang.idea.lsp.NativeEngine
import java.awt.BorderLayout
import java.awt.GridLayout
import java.io.File
import javax.swing.JLabel
import javax.swing.JPanel

class AzoraSdkConfigurable : Configurable {
    private var field: TextFieldWithBrowseButton? = null
    private val settings get() = AzoraSdkSettings.getInstance()
    override fun getDisplayName() = "Azora"

    private var engine: TextFieldWithBrowseButton? = null

    override fun createComponent() = JPanel(BorderLayout()).apply {
        fun chooser() = TextFieldWithBrowseButton().apply {
            addBrowseFolderListener(null, FileChooserDescriptorFactory.createSingleFolderDescriptor())
        }
        add(JPanel(GridLayout(0, 1, 0, 4)).apply {
            add(JLabel("Azora SDK directory or compiler checkout"))
            add(chooser().also { field = it })
            add(JLabel("Azora Engine directory (optional, defaults to AZORA_ENGINE_HOME or a nearby checkout)"))
            add(chooser().also { engine = it })
        }, BorderLayout.NORTH)
    }

    override fun reset() {
        field?.text = settings.sdkPath()
        engine?.text = settings.state.enginePath.orEmpty()
    }

    override fun isModified() = field?.text?.trim() != settings.sdkPath() ||
        engine?.text?.trim() != settings.state.enginePath.orEmpty()

    override fun apply() {
        val path = field?.text?.trim() ?: return
        val enginePath = engine?.text?.trim().orEmpty()
        if (findAzoraCompiler(path) == null) throw ConfigurationException("No Azora compiler under bin or build.")
        if (enginePath.isNotEmpty() && NativeEngine.home(File(expandSdkPath(enginePath))) == null)
            throw ConfigurationException("Choose the Engine directory containing packages/azora-engine.")
        settings.state.langPath = expandSdkPath(path)
        settings.state.enginePath = expandSdkPath(enginePath)
        for (project in ProjectManager.getInstance().openProjects) {
            project.getServiceIfCreated(AzoraLspService::class.java)?.refreshNative()
        }
    }

    override fun disposeUIResources() {
        field = null
        engine = null
    }
}
