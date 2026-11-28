package com.substitute.manager

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.substitute.manager.privilege.PrivilegeMode

object SubstituteSettings {

    private const val PREF_NAME = "substitute_settings"
    const val KEY_THEME_MODE = "theme_mode"
    const val KEY_DYNAMIC_COLOR = "dynamic_color"
    const val KEY_PRIVILEGE_MODE = "privilege_mode"

    private lateinit var preferences: SharedPreferences

    fun initialize(context: Context) {
        if (!::preferences.isInitialized) {
            preferences = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        }
    }

    fun getPreferences(): SharedPreferences = preferences

    fun getPrivilegeMode(): PrivilegeMode {
        return PrivilegeMode.fromValue(preferences.getString(KEY_PRIVILEGE_MODE, PrivilegeMode.AUTO.value))
    }

    fun setPrivilegeMode(mode: PrivilegeMode) {
        preferences.edit {
            putString(KEY_PRIVILEGE_MODE, mode.value)
        }
    }
}
