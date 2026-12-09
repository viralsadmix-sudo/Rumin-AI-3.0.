package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenOcrTextTest {
    @Test fun mergesLatinAndBengaliLinesAndRemovesDuplicates() {
        val merged = ScreenOcrText.merge(
            "  Settings  \nবাংলা লেখা\n",
            "Settings\n  বাংলা   লেখা  \nনতুন বার্তা"
        )

        assertEquals("Settings\nবাংলা লেখা\nনতুন বার্তা", merged)
    }

    @Test fun ignoresBlankLinesAndWhitespaceOnlySources() {
        assertEquals("হ্যালো", ScreenOcrText.merge("", "  \n হ্যালো \n", "   "))
    }

    @Test fun outputIsBoundedToEightThousandCharacters() {
        val longLine = "ক".repeat(9000)
        assertEquals(8000, ScreenOcrText.merge(longLine).length)
    }
}
