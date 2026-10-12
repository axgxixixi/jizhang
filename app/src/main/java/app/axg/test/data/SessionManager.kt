package app.axg.test.data

import android.util.Log
import app.axg.test.network.ApiConfig
import app.axg.test.network.ApiError
import app.axg.test.network.AuthApi
import app.axg.test.network.CaptchaDto
import app.axg.test.network.CaptchaPoint
import app.axg.test.network.CaptchaTokenDto
import app.axg.test.network.ErrorCodes
import app.axg.test.network.SessionDto
import app.axg.test.network.UserDto
import app.axg.test.network.requiresReauth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "SessionManager"

sealed interface SessionState {
    /** 冷启动，本地会话尚未读完。UI 此时不要渲染「未登录」。 */
    data object Loading : SessionState
    data object LoggedOut : SessionState
    data class LoggedIn(val session: StoredSession) : SessionState
}

/**
 * 会话状态机 + 单飞刷新（全 App 唯一的刷新入口）。
 *
 * **为什么必须单飞**：后端刷新是"立即轮换、无宽限期"——旧令牌一用就作废，
 * 同时检测重放：已作废的令牌再出现就撤销整个会话家族。所以两个并发刷新
 * 请求里，第二个必然带着刚被作废的令牌，结果是**用户被登出**。
 * 用 Mutex + 锁内二次检查把并发折叠成一次刷新，是这里的全部意义。
 *
 * 同理，[refresh] 只能从 [freshAccessToken] 里调，别处不要绕过。
 */
class SessionManager(
    private val storage: SessionStorage,
    private val api: AuthApi,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** 会话被服务端作废时的一次性通知（文案）；UI 收到后回登录页。 */
    private val _expired = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val expired: SharedFlow<String> = _expired.asSharedFlow()

    @Volatile
    private var cached: StoredSession? = null

    private val restored = CompletableDeferred<Unit>()
    private val refreshMutex = Mutex()

    init {
        // 在 Application 里构造，早于任何 Activity —— 等 UI 起来时会话已经就绪
        scope.launch {
            val stored = try {
                storage.read()
            } catch (e: Exception) {
                Log.w(TAG, "读取本地会话失败", e)
                null
            }
            cached = stored
            _state.value = stored?.let { SessionState.LoggedIn(it) } ?: SessionState.LoggedOut
            restored.complete(Unit)
        }
    }

    /** 等本地会话读完。UI 判断要不要显示 Loading 时用。 */
    suspend fun awaitRestored() {
        restored.await()
    }

    // ---------------- 认证动作 ----------------
    // 发码 / 登录三个"闸门"动作都要带点选验证码凭证（一次一用）。

    suspend fun sendRegisterCode(email: String, captchaToken: String?) {
        api.sendRegisterCode(email, captchaToken)
    }

    suspend fun sendResetCode(email: String, captchaToken: String?) {
        api.sendResetCode(email, captchaToken)
    }

    suspend fun login(email: String, password: String, captchaToken: String?) {
        persist(api.login(email, password, captchaToken))
    }

    // ---------------- 点选验证码 ----------------
    // 出题 / 校验的纯转发：不属于会话逻辑，但和登录、发码是同一个流程的
    // 前后半步，放这里让三个认证页的 ViewModel 只依赖一个对象。

    /** 出题（无需登录）。 */
    suspend fun fetchCaptcha(): CaptchaDto = api.fetchCaptcha()

    /** 提交点击坐标，通过后返回一次性凭证（点错即作废）。 */
    suspend fun verifyCaptcha(captchaId: String, points: List<CaptchaPoint>): CaptchaTokenDto =
        api.verifyCaptcha(captchaId, points)

    suspend fun register(email: String, password: String, code: String) {
        persist(api.register(email, password, code))
    }

    /** 重置密码；成功后服务端直接返回新会话，落库即进入登录态。 */
    suspend fun resetPassword(email: String, code: String, newPassword: String) {
        persist(api.resetPassword(email, code, newPassword))
    }

    /**
     * 登出。
     *
     * 先通知服务端撤销会话家族，再清本地。服务端调用失败**不阻塞**登出——
     * 用户点了登出就必须登出，剩下的交给令牌自己过期。
     */
    suspend fun logout() {
        val current = cached
        if (current != null) {
            try {
                api.logout(current.refreshToken)
            } catch (e: Exception) {
                Log.w(TAG, "服务端登出失败，仍清除本地会话", e)
            }
        }
        clearLocal()
    }

    /** 拉取当前用户信息（走 [freshAccessToken]，过期会自动续期）。 */
    suspend fun fetchMe(): UserDto =
        try {
            api.me(freshAccessToken())
        } catch (e: ApiError) {
            // access token 还没到期、但服务端已经不认它（用户被删/禁用），
            // 这种情况 [freshAccessToken] 不会走刷新分支，得在这里补一次失效处理
            if (e.requiresReauth) expire(e.display)
            throw e
        }

    /**
     * 其他网络出口（账本 API 等）拿到 2005/2007 时调用，补一次失效处理。
     *
     * 与 [fetchMe] 里那段同理：access token 还在有效期内、但服务端已经
     * 撤销了会话（换设备登录、被清理）时，刷新分支根本不会触发，
     * 只能由拿到错误码的调用方主动上报。
     */
    fun notifyAuthFailure(message: String) {
        scope.launch { expire(message) }
    }

    // ---------------- 令牌供给 ----------------

    /**
     * 返回一个可用的 access token，必要时先续期。
     *
     * 单飞刷新的实现：所有并发调用者抢同一把 [refreshMutex]，抢到之后**再检查一次**
     * 是否还需要刷新——第一个把令牌换新了，后面的第二次检查就会发现不必再刷，
     * 直接复用。整个并发过程因此只产生一次 `/auth/refresh`。
     */
    suspend fun freshAccessToken(): String {
        awaitRestored()
        val current = requireSession()

        val now = System.currentTimeMillis()
        if (!current.needsRefresh(now, ApiConfig.REFRESH_LEEWAY_MS)) {
            return current.accessToken
        }

        return refreshMutex.withLock {
            val latest = requireSession()
            val nowInner = System.currentTimeMillis()
            if (!latest.needsRefresh(nowInner, ApiConfig.REFRESH_LEEWAY_MS)) {
                return@withLock latest.accessToken // 别人已经刷好了
            }

            try {
                val dto = api.refresh(latest.refreshToken)
                persist(dto)
                dto.accessToken
            } catch (e: ApiError) {
                if (e.requiresReauth) {
                    // 会话确实没了（被撤销 / 账号禁用 / 重放检测触发）
                    expire(e.display)
                }
                throw e
            }
        }
    }

    // ---------------- 内部 ----------------

    private fun requireSession(): StoredSession =
        cached ?: throw ApiError.Business(ErrorCodes.SESSION_EXPIRED, "尚未登录")

    private suspend fun persist(dto: SessionDto) {
        val session = StoredSession(
            userId = dto.user.id,
            email = dto.user.email,
            accessToken = dto.accessToken,
            refreshToken = dto.refreshToken,
            // 后端给的是秒，这里统一换算成毫秒
            expiresAt = System.currentTimeMillis() + dto.expiresIn * 1000L,
        )
        cached = session
        storage.write(session)
        _state.value = SessionState.LoggedIn(session)
    }

    private suspend fun clearLocal() {
        cached = null
        try {
            storage.clear()
        } catch (e: Exception) {
            Log.w(TAG, "清除本地会话失败", e)
        }
        _state.value = SessionState.LoggedOut
    }

    private suspend fun expire(message: String) {
        clearLocal()
        _expired.tryEmit(message)
    }
}