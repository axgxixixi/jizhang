package com.jianji.app.data

import com.jianji.app.data.budget.BudgetKind
import com.jianji.app.data.budget.BudgetPeriod
import com.jianji.app.data.budget.BudgetSetting
import com.jianji.app.data.db.BudgetDao
import com.jianji.app.data.db.BudgetSettingEntity
import com.jianji.app.network.ApiError
import com.jianji.app.network.AuthApi
import com.jianji.app.network.BudgetApi
import com.jianji.app.network.BudgetDto
import com.jianji.app.network.BudgetItemDto
import com.jianji.app.network.CaptchaDto
import com.jianji.app.network.CaptchaPoint
import com.jianji.app.network.CaptchaTokenDto
import com.jianji.app.network.SessionDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BudgetSync] 的行为测试。
 *
 * 用真 [SessionManager]（替身存储 / 认证，与 SessionManagerTest 同风格）
 * + 真 [BudgetStore]（替身 DAO）——测的是编排本身：保守合并、按账号去重、
 * 失败不记标记、上传为本地全量快照。
 */
class BudgetSyncTest {

    // ---------------- 替身 ----------------

    private class FakeStorage(private val stored: StoredSession?) : SessionStorage {
        override suspend fun read(): StoredSession? = stored
        override suspend fun write(session: StoredSession) = Unit
        override suspend fun clear() = Unit
    }

    /** 本测试只走「令牌新鲜」路径，刷新等分支不可达。 */
    private class FakeAuthApi : AuthApi {
        override suspend fun sendRegisterCode(email: String, captchaToken: String?) = Unit

        override suspend fun register(email: String, password: String, code: String): SessionDto =
            error("本测试不涉及")

        override suspend fun login(
            email: String,
            password: String,
            captchaToken: String?,
        ): SessionDto = error("本测试不涉及")

        override suspend fun sendResetCode(email: String, captchaToken: String?) = Unit

        override suspend fun resetPassword(
            email: String,
            code: String,
            newPassword: String,
        ): SessionDto = error("本测试不涉及")

        override suspend fun refresh(refreshToken: String): SessionDto = error("令牌没过期，不该刷新")

        override suspend fun logout(refreshToken: String) = Unit

        override suspend fun fetchCaptcha(): CaptchaDto = error("本测试不涉及")

        override suspend fun verifyCaptcha(
            captchaId: String,
            points: List<CaptchaPoint>,
        ): CaptchaTokenDto = error("本测试不涉及")
    }

    private class FakeBudgetDao : BudgetDao {
        val rows = LinkedHashMap<String, BudgetSettingEntity>()

        override fun budgetFlow(): Flow<List<BudgetSettingEntity>> = flowOf(rows.values.toList())

        override suspend fun snapshot(): List<BudgetSettingEntity> = rows.values.toList()

        override suspend fun upsert(setting: BudgetSettingEntity) {
            rows[setting.kind] = setting
        }

        override suspend fun delete(kind: String) {
            rows.remove(kind)
        }

        override suspend fun markNotified(kind: String, key: String) {
            rows[kind]?.let { rows[kind] = it.copy(lastNotifiedKey = key) }
        }
    }

    private class FakeBudgetApi : BudgetApi {
        var remote: List<BudgetDto> = emptyList()
        var getCount = 0
        var putCount = 0
        var failGet = false
        var failPut = false
        val putBodies = mutableListOf<List<BudgetItemDto>>()

        override suspend fun getBudgets(token: String): List<BudgetDto> {
            getCount++
            if (failGet) throw ApiError.network()
            return remote
        }

        override suspend fun putBudgets(
            token: String,
            items: List<BudgetItemDto>,
        ): List<BudgetDto> {
            putCount++
            if (failPut) throw ApiError.network()
            putBodies += items
            return emptyList()
        }
    }

    // ---------------- 组装 ----------------

    private class Counter {
        var value = 0
    }

    private class Env(
        val api: FakeBudgetApi,
        val store: BudgetStore,
        val sessionManager: SessionManager,
        val sync: BudgetSync,
        val mergedCallbacks: Counter,
    )

    private fun env(userId: Long? = 7L): Env {
        val store = BudgetStore(FakeBudgetDao())
        val api = FakeBudgetApi()
        val merged = Counter()
        val sessionManager = SessionManager(
            storage = FakeStorage(userId?.let { storedSession(it) }),
            api = FakeAuthApi(),
            scope = CoroutineScope(Dispatchers.Default),
        )
        val sync = BudgetSync(
            sessionManager = sessionManager,
            api = api,
            store = store,
            scope = CoroutineScope(Dispatchers.Default),
            syncGate = { true },
            onMerged = { merged.value++ },
        )
        return Env(api, store, sessionManager, sync, merged)
    }

    private fun storedSession(userId: Long) = StoredSession(
        userId = userId,
        email = "a@b.com",
        accessToken = "access",
        refreshToken = "refresh",
        // 远在未来：freshAccessToken 直接返回，不会触发刷新分支
        expiresAt = System.currentTimeMillis() + 3_600_000,
    )

    private fun budgetDto(
        kind: String,
        amountCents: Long,
        period: String = "monthly",
        threshold: Int = 90,
    ) = BudgetDto(
        kind = kind,
        amountCents = amountCents,
        period = period,
        threshold = threshold,
        updatedAt = 1L,
    )

    private fun setting(kind: BudgetKind, amountCents: Long) = BudgetSetting(
        kind = kind,
        amountCents = amountCents,
        period = BudgetPeriod.MONTHLY,
        threshold = 90,
    )

    /** 等后台动作（[BudgetSync.push] / [BudgetSync.kick] 跑在传入的作用域里）完成。 */
    private suspend fun awaitUntil(condition: () -> Boolean) {
        withTimeout(2_000L) {
            while (!condition()) delay(10)
        }
    }

    // ---------------- pull ----------------

    @Test
    fun `pull 在本地为空时恢复服务端设置`() = runBlocking {
        val env = env()
        env.sessionManager.awaitRestored()
        env.api.remote = listOf(budgetDto("expense", 300_000))

        val merged = env.sync.pull()

        assertTrue(merged)
        assertEquals(1, env.mergedCallbacks.value)
        assertEquals(300_000L, env.store.snapshot().getValue(BudgetKind.EXPENSE).amountCents)
    }

    @Test
    fun `pull 不覆盖本地已有的项`() = runBlocking {
        val env = env()
        env.sessionManager.awaitRestored()
        env.store.save(setting(BudgetKind.EXPENSE, 100_000))
        env.api.remote = listOf(
            budgetDto("expense", 300_000),
            budgetDto("income", 500_000),
        )

        assertTrue(env.sync.pull())

        val local = env.store.snapshot()
        assertEquals("本机未上传的修改必须原样保留", 100_000L, local.getValue(BudgetKind.EXPENSE).amountCents)
        assertEquals(500_000L, local.getValue(BudgetKind.INCOME).amountCents)
    }

    @Test
    fun `pull 丢弃不认识的 kind 与非正金额`() = runBlocking {
        val env = env()
        env.sessionManager.awaitRestored()
        env.api.remote = listOf(
            budgetDto("weekly-food", 300_000), // 契约外的 kind
            budgetDto("expense", 0),           // 0 元预算没有意义
            budgetDto("income", 500_000),
        )

        assertTrue(env.sync.pull())

        val local = env.store.snapshot()
        assertEquals(setOf(BudgetKind.INCOME), local.keys)
    }

    @Test
    fun `同一账号只拉取一次`() = runBlocking {
        val env = env()
        env.sessionManager.awaitRestored()
        env.api.remote = listOf(budgetDto("expense", 100_000))

        env.sync.pull()
        env.sync.pull()

        // 令牌静默刷新会重发 LoggedIn（JianjiApplication 每次都 kick），不去重会白跑请求
        assertEquals(1, env.api.getCount)
    }

    @Test
    fun `拉取失败不记去重标记，下次会重试`() = runBlocking {
        val env = env()
        env.sessionManager.awaitRestored()
        env.api.remote = listOf(budgetDto("expense", 100_000))
        env.api.failGet = true

        assertFalse(env.sync.pull())

        env.api.failGet = false
        assertTrue(env.sync.pull())
        assertEquals(2, env.api.getCount)
    }

    @Test
    fun `未登录时 pull 与 push 都不动作`() = runBlocking {
        val env = env(userId = null)
        env.sessionManager.awaitRestored()

        assertFalse(env.sync.pull())

        env.sync.push()
        // 负向断言：等一个"足够其跑完"的时间，确认后台动作没有发任何请求
        delay(100)
        assertEquals(0, env.api.getCount)
        assertEquals(0, env.api.putCount)
    }

    // ---------------- push ----------------

    @Test
    fun `push 上传本地全量快照（wire 值）`() = runBlocking {
        val env = env()
        env.sessionManager.awaitRestored()
        env.store.save(setting(BudgetKind.EXPENSE, 300_000))

        env.sync.push()
        awaitUntil { env.api.putCount == 1 }

        assertEquals(
            listOf(
                BudgetItemDto(
                    kind = "expense",
                    amountCents = 300_000,
                    period = "monthly",
                    threshold = 90,
                )
            ),
            env.api.putBodies.single(),
        )
    }

    @Test
    fun `push 在本地为空时发送空列表（全量替换 = 关闭全部）`() = runBlocking {
        val env = env()
        env.sessionManager.awaitRestored()

        env.sync.push()
        awaitUntil { env.api.putCount == 1 }

        assertEquals(emptyList<BudgetItemDto>(), env.api.putBodies.single())
    }

    @Test
    fun `push 失败不抛出、本地设置保持原样`() = runBlocking {
        val env = env()
        env.sessionManager.awaitRestored()
        env.store.save(setting(BudgetKind.EXPENSE, 300_000))
        env.api.failPut = true

        env.sync.push()
        awaitUntil { env.api.putCount == 1 }

        // 上传是尽力而为：失败只记日志，本地（用户的真实设置）不受影响
        assertEquals(300_000L, env.store.snapshot().getValue(BudgetKind.EXPENSE).amountCents)
    }
}