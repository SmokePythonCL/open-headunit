package com.andrerinas.openheadunit.main

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Two views of different types under one id crash the screen when Android recreates it. */
class LayoutIdsTest {
    private val layouts = listOf("src/main/res/layout", "app/src/main/res/layout").map(::File).first { it.isDirectory }

    private fun collect(layout: String, into: MutableMap<String, MutableSet<String>>) {
        val file = File(layouts, "$layout.xml")
        if (!file.exists()) return
        val all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("*")
        for (i in 0 until all.length) {
            val view = all.item(i) as Element
            if (view.tagName == "include") {
                collect(view.getAttribute("layout").substringAfter('/'), into)
                continue
            }
            val id = view.getAttribute("android:id").substringAfter('/', "")
            if (id.isNotEmpty()) into.getOrPut(id) { mutableSetOf() } += view.tagName
        }
    }

    @Test fun `no layout gives one id to views of different types`() {
        val names = layouts.listFiles()!!.filter { it.extension == "xml" }.map { it.nameWithoutExtension }
        assertTrue("fragment_home" in names)
        val clashes = names.associateWith { name ->
            mutableMapOf<String, MutableSet<String>>().also { collect(name, it) }.filterValues { it.size > 1 }
        }.filterValues { it.isNotEmpty() }
        assertEquals(emptyMap<String, Any>(), clashes)
    }
}
