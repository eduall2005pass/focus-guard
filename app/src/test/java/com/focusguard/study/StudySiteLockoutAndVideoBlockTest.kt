package com.focusguard.study

import com.focusguard.study.filter.SiteLockoutEvent
import com.focusguard.study.filter.StudyNavigationGuard
import com.focusguard.study.filter.StudySiteLockoutManager
import com.focusguard.study.repository.StudyWebsiteRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StudySiteLockoutAndVideoBlockTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testFiveSitesInTwoMinutesLocksForSixHoursAndAllowsDeleteOnly() {
        val registry = StudyWebsiteRegistry(customStorageDir = tempFolder.root)

        assertTrue(registry.addWebsite("Site 1", "https://example1.edu").isSuccess)
        assertTrue(registry.addWebsite("Site 2", "https://example2.edu").isSuccess)
        assertTrue(registry.addWebsite("Site 3", "https://example3.edu").isSuccess)
        assertTrue(registry.addWebsite("Site 4", "https://example4.edu").isSuccess)

        // 5th site within 2 minutes must be rejected and lock Study Sites for 6 hours
        val fifthResult = registry.addWebsite("Site 5", "https://example5.edu")
        assertTrue(fifthResult.isFailure)

        val lockoutManager = StudySiteLockoutManager(customStorageDir = tempFolder.root)
        assertTrue(lockoutManager.isLocked())
        assertTrue(lockoutManager.getRemainingMillis() > 5 * 60 * 60 * 1000L)
        assertTrue(lockoutManager.getRemainingMillis() <= 6 * 60 * 60 * 1000L)

        // Updating/editing is also blocked while locked
        val site1 = registry.loadWebsites().first { it.domain == "example1.edu" }
        assertTrue(registry.updateWebsite(site1.id, "Renamed", "https://example1.edu").isFailure)

        // Deleting a custom site MUST still work while locked
        assertTrue(registry.removeWebsite(site1.id))
        assertFalse(registry.loadWebsites().any { it.id == site1.id })

        // Deleting does NOT unlock Study Sites
        assertTrue(lockoutManager.isLocked())
        assertTrue(registry.addWebsite("Site 6", "https://example6.edu").isFailure)
    }

    @Test
    fun testTenSitesInTenMinutesLocksForTwelveHours() {
        var fakeNow = 1_000_000_000L
        val mgr = StudySiteLockoutManager(
            customStorageDir = tempFolder.root,
            nowProvider = { fakeNow },
            monotonicProvider = { fakeNow }
        )

        // Space 9 additions so at most 4 happen within any 2-minute window
        // (e.g. 1 every 40s for 3, then jump 2m10s, etc.)
        for (i in 1..9) {
            val event = mgr.recordSiteAdditionAttempt()
            assertTrue("Expected Allowed on attempt $i, got $event", event is SiteLockoutEvent.Allowed)
            fakeNow += if (i % 3 == 0) 130_000L else 30_000L
        }

        // 10th attempt within 10 minutes must trigger 12-hour lockout
        val tenth = mgr.recordSiteAdditionAttempt()
        assertTrue(tenth is SiteLockoutEvent.Triggered)
        val triggered = tenth as SiteLockoutEvent.Triggered
        assertEquals(12 * 60, triggered.durationMinutes)
        assertTrue(mgr.isLocked())
        assertTrue(mgr.getRemainingMillis() > 11 * 60 * 60 * 1000L)
    }

    @Test
    fun testVideoSharingPlatformsPermanentlyBlocked() {
        val videoDomains = listOf(
            "vimeo.com",
            "player.vimeo.com",
            "dailymotion.com",
            "dai.ly",
            "rumble.com",
            "odysee.com",
            "bitchute.com",
            "bilibili.com",
            "streamable.com",
            "kick.com",
            "peertube.tv"
        )
        for (domain in videoDomains) {
            assertTrue("Expected $domain to be blocked", StudyNavigationGuard.isHostBlocked(domain))
            assertTrue("Expected $domain to be categorically forbidden", StudyNavigationGuard.isCategoricallyForbidden(domain))
        }

        val registry = StudyWebsiteRegistry(customStorageDir = tempFolder.root)
        assertTrue(registry.addWebsite("Vimeo", "https://vimeo.com/").isFailure)
        assertTrue(registry.addWebsite("Dailymotion", "https://www.dailymotion.com/").isFailure)
        assertTrue(registry.addWebsite("Rumble", "https://rumble.com/").isFailure)
    }
}
