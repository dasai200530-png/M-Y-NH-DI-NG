package com.tetherlut.app.ui.theme

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tùy chọn giao diện lưu trong máy (hiện có: chế độ ngoài nắng). */
object UiPrefs {
    private const val FILE = "ui_prefs"
    private const val KEY_SUNLIGHT = "sunlight"

    private val _sunlight = MutableStateFlow(false)

    /** true: tương phản cao, chữ và icon to hơn để nhìn rõ khi trời nắng gắt. */
    val sunlight: StateFlow<Boolean> = _sunlight.asStateFlow()

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        _sunlight.value = prefs(context).getBoolean(KEY_SUNLIGHT, false)
    }

    fun setSunlight(context: Context, on: Boolean) {
        _sunlight.value = on
        prefs(context).edit().putBoolean(KEY_SUNLIGHT, on).apply()
    }

    fun toggleSunlight(context: Context) = setSunlight(context, !_sunlight.value)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
