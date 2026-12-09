package com.jianji.app.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 首次启动引导的偏好（目前只有「权限引导弹窗是否已展示」）。
 *
 * 与外观偏好共用同一个 DataStore 文件（见 [preferencesStore]），
 * 不额外创建 DataStore 实例。
 */
class OnboardingPreferences(private val context: Context) {

    private val permissionGuideShownKey = booleanPreferencesKey("permission_guide_shown")

    /**
     * 权限引导弹窗是否已经展示过。
     *
     * 默认 false：下载后首次打开会弹一次；用户无论是点「去开启」还是关掉弹窗，
     * 都视为已展示，之后不再打扰。
     */
    val permissionGuideShown: Flow<Boolean> = context.preferencesStore.data.map { prefs ->
        prefs[permissionGuideShownKey] ?: false
    }

    /** 标记权限引导已展示（幂等）。 */
    suspend fun markPermissionGuideShown() {
        context.preferencesStore.edit { prefs ->
            prefs[permissionGuideShownKey] = true
        }
    }
}
