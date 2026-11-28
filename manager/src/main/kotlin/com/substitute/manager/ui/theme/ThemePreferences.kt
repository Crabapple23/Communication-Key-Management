package com.substitute.manager.ui.theme

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import com.substitute.manager.R
import com.substitute.manager.SubstituteSettings
import com.substitute.manager.privilege.PrivilegeMode

enum class ThemeMode(val value: String) {
    AUTO("auto"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromValue(value: String?): ThemeMode =
            entries.find { it.value == value } ?: AUTO
    }
}

object ThemePreferences {

    private var _themeMode: MutableState<ThemeMode>? = null
    private var _dynamicColor: MutableState<Boolean>? = null
    private var _privilegeMode: MutableState<PrivilegeMode>? = null

    val themeMode: MutableState<ThemeMode>
        get() {
            if (_themeMode == null) {
                val saved = SubstituteSettings.getPreferences()
                    .getString(SubstituteSettings.KEY_THEME_MODE, ThemeMode.AUTO.value)
                _themeMode = mutableStateOf(ThemeMode.fromValue(saved))
            }
            return _themeMode!!
        }

    val dynamicColor: MutableState<Boolean>
        get() {
            if (_dynamicColor == null) {
                val saved = SubstituteSettings.getPreferences()
                    .getBoolean(SubstituteSettings.KEY_DYNAMIC_COLOR, true)
                _dynamicColor = mutableStateOf(saved)
            }
            return _dynamicColor!!
        }

    val privilegeMode: MutableState<PrivilegeMode>
        get() {
            if (_privilegeMode == null) {
                _privilegeMode = mutableStateOf(SubstituteSettings.getPrivilegeMode())
            }
            return _privilegeMode!!
        }

    fun setThemeMode(mode: ThemeMode) {
        themeMode.value = mode
        SubstituteSettings.getPreferences().edit {
            putString(SubstituteSettings.KEY_THEME_MODE, mode.value)
        }
    }

    fun setDynamicColor(enabled: Boolean) {
        dynamicColor.value = enabled
        SubstituteSettings.getPreferences().edit {
            putBoolean(SubstituteSettings.KEY_DYNAMIC_COLOR, enabled)
        }
    }

    fun setPrivilegeMode(mode: PrivilegeMode) {
        privilegeMode.value = mode
        SubstituteSettings.setPrivilegeMode(mode)
    }

    fun getThemeModeLabelRes(mode: ThemeMode): Int = when (mode) {
        ThemeMode.AUTO -> R.string.theme_auto
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
    }

    fun getPrivilegeModeLabelRes(mode: PrivilegeMode): Int = when (mode) {
        PrivilegeMode.AUTO -> R.string.privilege_mode_auto
        PrivilegeMode.SHIZUKU -> R.string.privilege_mode_shizuku
        PrivilegeMode.ROOT -> R.string.privilege_mode_root
    }
}
