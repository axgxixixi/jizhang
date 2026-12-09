package com.jianji.app.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore

/**
 * 应用级 DataStore（只存简单偏好，账单数据一律走 Room）。
 *
 * 同一个文件重复创建 DataStore 实例会直接抛异常，所以预算、外观等偏好
 * 共用这一个委托；不要在别的文件里再声明一次。
 */
internal val Context.preferencesStore: DataStore<Preferences> by preferencesDataStore(
    name = "jianji_settings",
)