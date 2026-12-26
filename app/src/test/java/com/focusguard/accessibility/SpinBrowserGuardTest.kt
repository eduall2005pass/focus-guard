package com.focusguard.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpinBrowserGuardTest {

    private val allowed = setOf(
        "guessthecase.eu.org",
        "*.guessthecase.eu.org",
        "gemini.google.com",
        "*.gemini.google.com",
        "du.ac.bd",
        "*.du.ac.bd",
        "boimate.com",
        "*.boimate.com"
    )

    @Test
    fun extractHostFromUrlText_handlesValidAndIgnoredTexts() {
        assertEquals("useboomerang.com", SpinBrowserGuard.extractHostFromUrlText("https://useboomerang.com/"))
        assertEquals("guessthecase.eu.org", SpinBrowserGuard.extractHostFromUrlText("www.guessthecase.eu.org/case/12"))
        assertNull(SpinBrowserGuard.extractHostFromUrlText("Search or enter address"))
        assertNull(SpinBrowserGuard.extractHostFromUrlText("about:blank"))
        assertNull(SpinBrowserGuard.extractHostFromUrlText("9"))
        assertNull(SpinBrowserGuard.extractHostFromUrlText("SPIN Safe Browser"))
    }

    @Test
    fun isHostAllowedForStudy_allowsStudySitesAndBlocksOthers() {
        assertTrue(SpinBrowserGuard.isHostAllowedForStudy("guessthecase.eu.org", allowed))
        assertTrue(SpinBrowserGuard.isHostAllowedForStudy("eco.du.ac.bd", allowed))
        assertTrue(SpinBrowserGuard.isHostAllowedForStudy("www.boimate.com", allowed))
        assertFalse(SpinBrowserGuard.isHostAllowedForStudy("useboomerang.com", allowed))
        assertFalse(SpinBrowserGuard.isHostAllowedForStudy("google.com", allowed))
        assertFalse(SpinBrowserGuard.isHostAllowedForStudy("youtube.com", allowed))
    }

    @Test
    fun shouldBlockScreen_allowsHomeScreenAndBlocksNonStudyUrl() {
        assertFalse(SpinBrowserGuard.shouldBlockScreen(listOf("Search or enter address"), allowed).shouldBlock)
        assertFalse(SpinBrowserGuard.shouldBlockScreen(listOf("https://eco.du.ac.bd/results"), allowed).shouldBlock)
        val blocked = SpinBrowserGuard.shouldBlockScreen(listOf("https://useboomerang.com/"), allowed)
        assertTrue(blocked.shouldBlock)
        assertEquals("useboomerang.com", blocked.blockedHost)
    }

    @Test
    fun inAppBrowserGuard_exemptsSpinBrowser() {
        assertTrue(InAppBrowserGuard.isExemptPackage(SpinBrowserGuard.SPIN_BROWSER_PACKAGE))
    }
}
