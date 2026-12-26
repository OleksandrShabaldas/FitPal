package com.fitpal.app.domain

import com.fitpal.app.reminder.HomeWifi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 26 December changes: the weigh-in reminder on several Wi-Fis. */
class Dec26ChangesTest {

    private val saved = listOf("Home 5G", "Дача", "Mum & Dad 🏡")

    @Test fun `any saved network counts as home, quotes or not`() {
        saved.forEach { assertTrue(it, HomeWifi.isHome("\"$it\"", saved)) }
        assertTrue(HomeWifi.isHome("Home 5G", saved))
    }

    @Test fun `another network, no network or an empty list is not home`() {
        assertFalse(HomeWifi.isHome("home 5g", saved))
        assertFalse(HomeWifi.isHome("Gym", saved))
        assertFalse(HomeWifi.isHome(null, saved))
        assertFalse(HomeWifi.isHome("<unknown ssid>", saved + "<unknown ssid>"))
        assertFalse(HomeWifi.isHome("Home 5G", emptyList()))
    }
}
