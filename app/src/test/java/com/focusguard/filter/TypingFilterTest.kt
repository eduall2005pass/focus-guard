package com.focusguard.filter

import com.focusguard.study.filter.FocusInputFilter
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TypingFilterTest {

    @Test
    fun analysisCanBeTypedLetterByLetter() {
        val word = "analysis"
        for (i in 1..word.length) {
            assertNull(word.take(i), FocusInputFilter.explicitHit(word.take(i), typing = true))
        }
        assertNull(FocusInputFilter.explicitHit(word))
    }

    @Test
    fun finishedBlockedWordIsStillCaught() {
        assertNotNull(FocusInputFilter.explicitHit("anal ", typing = true))
        assertNotNull(FocusInputFilter.explicitHit("anal video", typing = true))
        assertNotNull(FocusInputFilter.explicitHit("anal", typing = false))
    }
}
