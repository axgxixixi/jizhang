package com.jianji.app.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val TAG = "SessionStorage"

/**
 * 会话专用 DataStore。
 *
 * 名称与偏好设置的 `jianji_settings` 分开：DataStore 规定同一进程内同一个 name
 * 只能有一个实例，不同用途用不同 name，互不影响。
 */
private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "jianji_session")

/**
 * 本地保存的会话。
 *
 * [expiresAt] 是**毫秒**时间戳，与后端返回的 `expires_in`（秒）换算而来。
 * 单位搞错的话 [needsRefresh] 会永远为真，导致每次请求都刷新——而后端轮换
 * 没有宽限期，那会变成自己把自己登出。
 */
@Serializable
data class StoredSession(
    val userId: Long,
    val email: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
) {
    fun needsRefresh(now: Long, leewayMs: Long): Boolean = now >= expiresAt - leewayMs
}

/**
 * 会话持久化。
 *
 * 抽成接口是为了让 [SessionManager] 能用假实现做 JVM 单测，也方便日后
 * 换成加密存储（Android Keystore）而不动调用方。
 *
 * 当前实现落盘的是明文 JSON。对"登录令牌"这类凭据，加密存储更稳妥，
 * 但 DataStore 位于应用私有目录，未 root 的设备上其它应用读不到；
 * 备份规则（res/xml/backup_rules.xml）也已把 datastore 排除在云备份之外。
 */
interface SessionStorage {
    suspend fun read(): StoredSession?
    suspend fun write(session: StoredSession)
    suspend fun clear()
}

class DataStoreSessionStorage(private val context: Context) : SessionStorage {

    private val json = Json { ignoreUnknownKeys = true }
    private val key = stringPreferencesKey("session_json")

    override suspend fun read(): StoredSession? {
        val raw = context.sessionDataStore.data.first()[key] ?: return null
        return try {
            json.decodeFromString(StoredSession.serializer(), raw)
        } catch (e: Exception) {
            // 结构变了或数据损坏：当作未登录，顺手清掉，别让 App 卡在异常上
            Log.w(TAG, "本地会话解析失败，已清除", e)
            clear()
            null
        }
    }

    override suspend fun write(session: StoredSession) {
        val raw = json.encodeToString(StoredSession.serializer(), session)
        context.sessionDataStore.edit { it[key] = raw }
    }

    override suspend fun clear() {
        context.sessionDataStore.edit { it.remove(key) }
    }
}