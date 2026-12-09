package com.jianji.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.jianji.app.settings.preferencesStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 云同步闸门：数据层各网络出口的准入判断。
 *
 * 抽成函数式接口是为了测试注入——仓库与预算同步只依赖这一个问题
 * 「现在允不允许联网」，真实现是 [CloudSync]。
 */
fun interface SyncGate {
    /** 当前是否允许发起同步网络请求。 */
    suspend fun isEnabled(): Boolean
}

/**
 * 「我的 → 同步到云端」的拨动开关（DataStore 持久化）。
 *
 * 语义：
 * - **从未拨动过**（首次安装 / 从旧版本升级）→ 跟随登录态：登录即同步，
 *   与引入开关之前的行为完全一致，升级用户不受影响；
 * - 用户拨动过 → 以存储值为准：**关闭后应用完全不访问网络**（上传、刷新、
 *   预算同步全部暂停；本地记账与回看不受影响），与 manifest 里
 *   「默认不联网，主动开启后才发起请求」的立场一致；
 * - 关闭 ≠ 登出：会话保留，重新开启后继续同步（未上传的条目会自动补传）。
 */
class CloudSync(
    private val context: Context,
    private val sessionManager: SessionManager,
) : SyncGate {

    private val enabledKey = booleanPreferencesKey("cloud_sync_enabled")

    /** 存储值；null = 从未拨动过。 */
    private val stored: Flow<Boolean?> = context.preferencesStore.data.map { it[enabledKey] }

    /** 呈现给界面的开关状态（从未拨动过时跟随登录态）。 */
    val enabled: Flow<Boolean> = combine(stored, sessionManager.state) { stored, session ->
        stored ?: (session is SessionState.LoggedIn)
    }

    override suspend fun isEnabled(): Boolean =
        stored.first() ?: (sessionManager.state.value is SessionState.LoggedIn)

    /** 用户拨动开关（开启后由调用方负责触发一次同步）。 */
    suspend fun setEnabled(enabled: Boolean) {
        context.preferencesStore.edit { it[enabledKey] = enabled }
    }
}