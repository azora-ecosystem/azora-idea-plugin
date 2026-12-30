/*
 * Copyright 2026 AzoraLabs
 * Licensed under the Apache License, Version 2.0.
 */
package org.azora.lang.idea.symbol

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

class NativeDeclarationsTest {
    @ParameterizedTest @ValueSource(strings = ["&.", "!.", ".", "Point&.", "List<T>!.", "(context: List<T>!)."])
    fun memberNamesAndParameterTypes(prefix: String) {
        val source = """
            impl Point {
                func ${prefix}distance(other: Point): Int = 0
                prop ${prefix}length: Int = 0
                oper+ &.(other: Point): Point = self
            }
        """.trimIndent()
        val members = AzoraSymbolService().getSymbolsForFile("point.az", source).single().members
        assertEquals(listOf("distance", "length", "oper+"), members.map { it.name })
        assertEquals(source.indexOf("distance"), members.first().offset)
        assertEquals("Int", members.first().type)
        assertEquals(listOf("other" to "Point"), members.first().params)
    }

    @Test fun liveTemplatesUseRegisteredContextAndCurrentSyntax() {
        fun xml(path: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(requireNotNull(javaClass.getResourceAsStream(path)))
        val contexts = xml("/META-INF/plugin.xml").getElementsByTagName("liveTemplateContext")
        val id = (contexts.item(0) as Element).getAttribute("contextId")
        val templates = xml("/liveTemplates/Azora.xml").getElementsByTagName("template")
        val names = mutableSetOf<String>()
        for (i in 0 until templates.length) {
            val template = templates.item(i) as Element
            assertTrue(names.add(template.getAttribute("name")))
            assertFalse(template.getAttribute("value").contains("[self:"))
            assertEquals(id, (template.getElementsByTagName("option").item(0) as Element).getAttribute("name"))
        }
        assertTrue(names.containsAll(listOf("method", "assert", "ctor", "test", "slots", "fill", "repeatctor")))
    }
}
