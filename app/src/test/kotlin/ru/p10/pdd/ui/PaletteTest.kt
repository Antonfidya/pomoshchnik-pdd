package ru.p10.pdd.ui

import org.junit.Assert.*
import org.junit.Test

class PaletteTest {
    @Test fun validatesEveryRoleBeforeSaving() {
        val colors = listOf("#EFDFC6", "#201811", "#70501A", "#D8B15E")
        assertNull(paletteError(colors, false))
        for (index in colors.indices) {
            assertNotNull(paletteError(colors.toMutableList().apply { set(index, "oops") }, false))
            assertNotNull(paletteError(colors.toMutableList().apply {
                set(index, if (index == 0 || index == 3) "#201811" else "#EFDFC6")
            }, false))
        }
    }
}
