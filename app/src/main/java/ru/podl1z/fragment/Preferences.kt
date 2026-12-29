package ru.podl1z.fragment

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.*
import java.io.IOException

private val Context.settings by preferencesDataStore("options")
private fun Preferences.options(): Options {
    fun bool(key: String, default: Boolean = false) = this[booleanPreferencesKey(key)] ?: default
    fun number(key: String, default: Int) = this[intPreferencesKey(key)] ?: default
    return Options(
        keys = bool("keys"), up = bool("up", true), interval = number("interval", 300),
        edge = bool("edge"), right = bool("right", true), position = number("position", 48),
        height = number("height", 100), opacity = number("opacity", 45),
        gesture = Trigger.entries.getOrNull(number("gesture", 0)) ?: Trigger.INWARD,
        loupe = bool("loupe", true), dimensions = bool("dimensions", true),
        haptic = bool("haptic", true), shadeDelay = number("shadeDelay", 650)
    )
}

val Context.options get() = settings.data.catch {
    if (it is IOException) emit(emptyPreferences()) else throw it
}.map { it.options() }

suspend fun Context.updateOptions(transform: (Options) -> Options) {
    settings.edit { p ->
        val s = transform(p.options())
        fun putFlag(k: String, b: Boolean) { p[booleanPreferencesKey(k)] = b }
        fun putInt(k: String, n: Int) { p[intPreferencesKey(k)] = n }
        putFlag("keys", s.keys)
        putFlag("up", s.up)
        putInt("interval", s.interval)
        putFlag("edge", s.edge)
        putFlag("right", s.right)
        putInt("position", s.position)
        putInt("height", s.height)
        putInt("opacity", s.opacity)
        putInt("gesture", s.gesture.ordinal)
        putFlag("loupe", s.loupe)
        putFlag("dimensions", s.dimensions)
        putFlag("haptic", s.haptic)
        putInt("shadeDelay", s.shadeDelay)
    }
}
