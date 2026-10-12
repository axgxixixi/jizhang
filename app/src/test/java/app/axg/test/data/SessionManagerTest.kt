package app.axg.test.data

import app.axg.test.network.AuthApi
import app.axg.test.network.CaptchaDto
import app.axg.test.network.CaptchaPoint
import app.axg.test.network.CaptchaTokenDto
import app.axg.test.network.SessionDto
import app.axg.test.network.UserDto
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SessionManager] 的关键约束测试。
 *
 * 这些用例针对的都是"错了也不会编译报错、但线上会莫名其妙把用户登出"的坑。
 */
class SessionManagerTest {

    // ---------------- 测试替身 ----------------

    private class FakeStorage(private var stored: StoredSession?) : SessionStorage {
        override suspend fun read(): StoredSession? = stored
        override suspend fun write(session: StoredSession) {
            stored = session
        }

        override suspend fun clear() {
            stored = null
        }
    }

    private class FakeApi : AuthApi {
        val refreshCount = AtomicInteger(0)
        val loginCount = AtomicInteger(0)

        /** 让刷新慢一点，好让并发调用真正重叠——否则测不出单飞 */
        var refreshDelayMs = 0L

        override suspend fun sendRegisterCode(email: String, captchaToken: String?) = Unit

        override suspend fun sendResetCode(email: String, captchaToken: String?) = Unit

        override suspend fun resetPassword(
            email: String,
            code: String,
            newPassword: String,
        ): SessionDto = newSession("reset")

        override suspend fun register(email: String, password: String, code: String): SessionDto =
            newSession("register")

        override suspend fun login(email: String, password: String, captchaToken: String?): SessionDto {
            loginCount.incrementAndGet()
            return newSession("login")
        }

        override suspend fun fetchCaptcha(): CaptchaDto = CaptchaDto(
            captchaId = "0".repeat(32),
            image = "data:image/png;base64,",
            tips = "请依次点击：一 二 三 四",
            count = 4,
            width = 360,
            height = 200,
            expire = 180,
        )

        override suspend fun verifyCaptcha(
            captchaId: String,
            points: List<CaptchaPoint>,
        ): CaptchaTokenDto = CaptchaTokenDto(captchaToken = "pass-token", expire = 120)

        override suspend fun refresh(refreshToken: String): SessionDto {
            val n = refreshCount.incrementAndGet()
            if (refreshDelayMs > 0) delay(refreshDelayMs)
            return newSession("refresh$n")
        }

        override suspend fun logout(refreshToken: String) = Unit

        override suspend fun me(accessToken: String): UserDto = UserDto(1, "a@b.com", 0L)

        private fun newSession(tag: String) = SessionDto(
            accessToken = "$tag-access",
            refreshToken = "$tag-refresh",
            expiresIn = 1800,
            user = UserDto(1, "a@b.com", 0L),
        )
    }

    private fun sessionExpiringAt(millis: Long) = StoredSession(
        userId = 1,
        email = "a@b.com",
        accessToken = "old-access",
        refreshToken = "old-refresh",
        expiresAt = millis,
    )

    private fun manager(storage: SessionStorage, api: AuthApi) =
        SessionManager(storage, api, CoroutineScope(Dispatchers.Default))

    // ---------------- 毫秒语义 ----------------

    /**
     * `expiresAt` 必须按**毫秒**解释。
     *
     * 如果误当成秒，[StoredSession.needsRefresh] 会永远为真，于是每次调用都
     * 触发刷新——而后端轮换没有宽限期，那等于自己把自己登出。
     */
    @Test
    fun `needsRefresh treats expiresAt as milliseconds`() {
        val now = 1_800_000_000_000L
        val leeway = 60_000L
        val session = sessionExpiringAt(now + 120_000) // 还剩 2 分钟

        assertFalse(session.needsRefresh(now, leeway)) // 还剩 2 分钟，宽限 1 分钟 → 先不刷
        assertTrue(session.needsRefresh(now + 61_000, leeway)) // 只剩 59 秒 → 该刷了
    }

    // ---------------- 单飞刷新 ----------------

    /**
     * 并发调用 [SessionManager.freshAccessToken] 只应产生**一次**刷新。
     *
     * 后端每次刷新立即轮换且无宽限期，第二个并发请求会带着刚作废的令牌，
     * 被判定为重放，整个会话家族撤销——用户被登出。这就是 Mutex 存在的理由。
     */
    @Test
    fun `concurrent callers collapse into a single refresh`() = runBlocking {
        val storage = FakeStorage(sessionExpiringAt(System.currentTimeMillis() - 1_000))
        val api = FakeApi().apply { refreshDelayMs = 100 }
        val manager = manager(storage, api)
        manager.awaitRestored()

        val tokens = (1..8).map { async { manager.freshAccessToken() } }.awaitAll()

        assertEquals("刷新应当只发生一次", 1, api.refreshCount.get())
        assertEquals("所有调用者应拿到同一个新令牌", 1, tokens.toSet().size)
        assertEquals("refresh1-access", tokens.first())
    }

    /** 令牌还新鲜时不该刷新——否则每个请求都换一次令牌。 */
    @Test
    fun `does not refresh while the token is still fresh`() = runBlocking {
        val storage = FakeStorage(
            sessionExpiringAt(System.currentTimeMillis() + 10 * 60_000)
        )
        val api = FakeApi()
        val manager = manager(storage, api)
        manager.awaitRestored()

        assertEquals("old-access", manager.freshAccessToken())
        assertEquals(0, api.refreshCount.get())
    }

    /** 刷新后新令牌应写回存储，且状态切到 LoggedIn。 */
    @Test
    fun `refresh persists the rotated session`() = runBlocking {
        val storage = FakeStorage(sessionExpiringAt(System.currentTimeMillis() - 1_000))
        val api = FakeApi()
        val manager = manager(storage, api)
        manager.awaitRestored()

        manager.freshAccessToken()

        assertEquals("refresh1-refresh", storage.read()?.refreshToken)
        val state = manager.state.value
        assertTrue(state is SessionState.LoggedIn)
        assertEquals("refresh1-access", (state as SessionState.LoggedIn).session.accessToken)
    }

    /** 登出后本地状态必须变为 LoggedOut。 */
    @Test
    fun `logout clears the local session`() = runBlocking {
        val storage = FakeStorage(sessionExpiringAt(System.currentTimeMillis() + 60_000))
        val api = FakeApi()
        val manager = manager(storage, api)
        manager.awaitRestored()

        manager.logout()

        assertEquals(null, storage.read())
        assertEquals(SessionState.LoggedOut, manager.state.value)
    }

    /** 未登录时取令牌应当直接失败，而不是抛一个空指针。 */
    @Test
    fun `freshAccessToken fails cleanly when logged out`() = runBlocking {
        val manager = manager(FakeStorage(null), FakeApi())
        manager.awaitRestored()

        val thrown = try {
            manager.freshAccessToken()
            null
        } catch (e: Throwable) {
            e
        }
        assertTrue(thrown is app.axg.test.network.ApiError.Business)
    }
}