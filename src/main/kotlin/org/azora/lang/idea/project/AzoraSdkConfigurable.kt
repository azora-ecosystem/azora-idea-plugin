/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.project

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import java.awt.BorderLayout
import javax.swing.JLabel
import javax.swing.JPanel

class AzoraSdkConfigurable : Configurable {
    private var field: TextFieldWithBrowseButton? = null
    private val settings get() = AzoraSdkSettings.getInstance()
    override fun getDisplayName() = "Azora"

    override fun createComponent() = JPanel(BorderLayout(8, 8)).apply {
        val input = TextFieldWithBrowseButton()
        field = input
        input.addBrowseFolderListener(null, FileChooserDescriptorFactory.createSingleFolderDescriptor())
        add(JLabel("Azora SDK directory or compiler checkout"), BorderLayout.NORTH)
        add(JPanel(BorderLayout()).apply { add(input, BorderLayout.NORTH) }, BorderLayout.CENTER)
    }

    override fun reset() { field?.text = settings.sdkPath() }
    override fun isModified() = field?.text?.trim()?.let { it != settings.sdkPath() } == true
    override fun apply() {
        val path = field?.text?.trim() ?: return
        if (findAzoraCompiler(path) == null) throw ConfigurationException("No Azora compiler under bin or build.")
        settings.state.langPath = expandSdkPath(path)
    }
    override fun disposeUIResources() { field = null }
}
