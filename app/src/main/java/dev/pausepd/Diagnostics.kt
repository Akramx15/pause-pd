package dev.pausepd

import java.util.Locale

/** Formats a sanitized, local-only diagnostic snapshot for clipboard export. */
internal object Diagnostics {

    fun format(
        versionName: String,
        versionCode: Long,
        manufacturer: String,
        model: String,
        androidRelease: String,
        sdkInt: Int,
        state: PassThrough.State,
        resetOnUnplug: Boolean,
        gameWatch: Boolean,
        armed: Boolean,
        watchedGamesCount: Int,
    ): String = buildString {
        appendLine("Pause PD Diagnostics")
        appendLine("App: $versionName ($versionCode)")
        appendLine("Device: $manufacturer $model (Android $androidRelease, SDK $sdkInt)")
        appendLine("Root: ${if (state.rootDenied) "denied" else "granted"}")
        appendLine("Pass-through node: ${if (state.nodeMissing) "missing" else "present"}")
        appendLine("pass_through: ${state.passThrough ?: "null"}")
        appendLine("direct_charging_chg_status: ${state.dcStatus ?: "null"}")
        appendLine("status: ${state.status ?: "null"}")
        appendLine("capacity: ${state.capacity?.let { "$it%" } ?: "null"}")
        appendLine(
            "online: ${state.online?.let { if (state.hasPps) "$it (PPS)" else "$it" } ?: "null"}"
        )
        appendLine("current_now: ${state.currentNow?.let { "$it mA" } ?: "null"}")
        appendLine(
            "temp: ${state.tempCelsius?.let { String.format(Locale.US, "%.1f °C", it) } ?: "null"}"
        )
        appendLine(
            "voltage_now: ${state.voltageVolts?.let { String.format(Locale.US, "%.2f V", it) } ?: "null"}"
        )
        append(
            "Settings: reset_on_unplug=$resetOnUnplug, game_watch=$gameWatch, armed=$armed, watched_games=$watchedGamesCount"
        )
    }
}
