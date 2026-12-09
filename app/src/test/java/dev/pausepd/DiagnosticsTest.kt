package dev.pausepd

import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {

    @Test
    fun format_includesVersionDeviceTelemetryAndSettings() {
        val state = PassThrough.State(
            passThrough = 2,
            dcStatus = "BYPASS_MODE",
            status = "Charging",
            currentNow = 310L,
            capacity = 65,
            online = 38,
            tempTenths = 334,
            voltageUv = 4_180_000L,
        )

        val text = Diagnostics.format(
            versionName = "1.3",
            versionCode = 4L,
            manufacturer = "samsung",
            model = "SM-S918B",
            androidRelease = "16",
            sdkInt = 36,
            state = state,
            resetOnUnplug = true,
            gameWatch = false,
            armed = false,
            watchedGamesCount = 2,
        )

        assertTrue(text.contains("App: 1.3 (4)"))
        assertTrue(text.contains("Device: samsung SM-S918B (Android 16, SDK 36)"))
        assertTrue(text.contains("Root: granted"))
        assertTrue(text.contains("direct_charging_chg_status: BYPASS_MODE"))
        assertTrue(text.contains("online: 38 (PPS)"))
        assertTrue(text.contains("temp: 33.4 °C"))
        assertTrue(text.contains("voltage_now: 4.18 V"))
        assertTrue(text.contains("watched_games=2"))
    }
}
