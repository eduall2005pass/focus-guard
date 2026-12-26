package com.focusguard.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramSearchGuardTest {

    @Test
    fun searchPageIsDetected() {
        assertTrue(TelegramSearchGuard.isGlobalSearchScreen(listOf("Chats", "Channels", "Apps", "Media")))
        assertTrue(TelegramSearchGuard.isGlobalSearchScreen(listOf("Global Search")))
    }

    @Test
    fun chatListAndSharedMediaAreNotDetected() {
        assertFalse(TelegramSearchGuard.isGlobalSearchScreen(listOf("Chats", "Contacts", "Settings")))
        assertFalse(TelegramSearchGuard.isGlobalSearchScreen(listOf("Media", "Files", "Links", "Music", "Voice")))
    }
}
