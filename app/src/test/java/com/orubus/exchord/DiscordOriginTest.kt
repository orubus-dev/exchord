package com.orubus.exchord

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscordOriginTest {
    @Test fun requiresHttpsAndFullHostLabels() {
        assertTrue(DiscordOrigin.accepts("https", "discord.com"))
        assertTrue(DiscordOrigin.accepts("https", "CDN.DiscordApp.com."))
        assertFalse(DiscordOrigin.accepts("https", "notdiscord.com"))
        assertFalse(DiscordOrigin.accepts("https", "discord.gg.example"))
        assertFalse(DiscordOrigin.accepts("http", "discord.com"))
        assertFalse(DiscordOrigin.accepts("https", null))
    }
}
