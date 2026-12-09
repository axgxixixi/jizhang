package com.jianji.app.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 深色模式的三种选择。
 *
 * [SYSTEM] 是默认值：没设置过时完全跟随系统，与引入本功能之前的行为一致。
 * 界面（「我的 → 深色模式」拨动开关）只在 LIGHT / DARK 之间切换——
 * [SYSTEM] 仅作为"从未设置过"的初值保留。
 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/**
 * 外观偏好（目前只有深色模式）。
 *
 * 存的是枚举名而不是序号：以后增删枚举项时，已有的设置不会被错位成别的选项。
 */
class ThemePreferences(private val context: Context) {

    private val themeModeKey = stringPreferencesKey("theme_mode")

    /** 深色模式偏好；读不到或值无法识别时回退到 [ThemeMode.SYSTEM]。 */
    val themeMode: Flow<ThemeMode> = context.preferencesStore.data.map { prefs ->
        val saved = prefs[themeModeKey]
        ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.SYSTEM
    }

    /** 保存深色模式偏好。 */
    suspend fun setThemeMode(mode: ThemeMode) {
        context.preferencesStore.edit { prefs ->
            prefs[themeModeKey] = mode.name
        }
    }
}