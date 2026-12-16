package com.focusguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A view class that RemoteViews cannot inflate makes the launcher show "Couldn't add widget". */
class WidgetLayoutTest {
    private val supported = setOf("LinearLayout", "FrameLayout", "RelativeLayout", "TextView", "ImageView")

    @Test
    fun widgetLayoutsUseOnlyRemoteViewsClasses() {
        val layouts = File("src/main/res/layout").listFiles { f -> f.name.startsWith("widget_") }.orEmpty()
        assertTrue("no widget layouts found", layouts.isNotEmpty())
        layouts.forEach { file ->
            val tags = Regex("<([A-Za-z][A-Za-z0-9_.]*)").findAll(file.readText()).map { it.groupValues[1] }.toSet()
            assertEquals(file.name, emptySet<String>(), tags - supported)
        }
    }
}
