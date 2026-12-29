package com.orubus.exchord

internal object DiscordOrigin {
    private val domains = listOf("discord.com", "discordapp.com", "discord.gg", "discordcdn.com")

    fun accepts(scheme: String?, host: String?): Boolean {
        if (!scheme.equals("https", ignoreCase = true) || host.isNullOrBlank()) return false
        val name = host.lowercase().removeSuffix(".")
        return domains.any { name == it || name.endsWith(".$it") }
    }
}
