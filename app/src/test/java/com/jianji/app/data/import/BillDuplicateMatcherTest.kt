package com.jianji.app.data.import

import com.jianji.app.data.ContentRecord
import com.jianji.app.data.ledger.BillDirection
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillDuplicateMatcherTest {

    private val baseTime = 1_790_000_000_000L

    private fun existing(
        source: String = "wechat",
        amountCents: Long = 800,
        direction: String = "expense",
        title: String = "涵玉小商店",
        occurredAt: Long = baseTime,
    ) = ContentRecord(
        clientKey = "existing-key",
        source = source,
        amountCents = amountCents,
        direction = direction,
        title = title,
        occurredAt = occurredAt,
    )

    private fun bill(
        amountCents: Long = 800,
        direction: BillDirection = BillDirection.EXPENSE,
        title: String = "涵玉小商店",
        occurredAt: Long = baseTime + 30_000,
    ) = ImportedBill(
        clientKey = "import-key",
        amountCents = amountCents,
        direction = direction,
        title = title,
        note = "",
        occurredAt = occurredAt,
    )

    @Test
    fun `来源金额方向相同且时间接近时判定为重复`() {
        assertTrue(BillDuplicateMatcher.matches(existing(), bill(), BillImportSource.WECHAT))
    }

    @Test
    fun `金额不同不是重复`() {
        assertFalse(
            BillDuplicateMatcher.matches(
                existing(),
                bill(amountCents = 801),
                BillImportSource.WECHAT,
            )
        )
    }

    @Test
    fun `方向不同不是重复`() {
        assertFalse(
            BillDuplicateMatcher.matches(
                existing(),
                bill(direction = BillDirection.INCOME),
                BillImportSource.WECHAT,
            )
        )
    }

    @Test
    fun `来源不同不是重复`() {
        assertFalse(
            BillDuplicateMatcher.matches(
                existing(source = "alipay"),
                bill(),
                BillImportSource.WECHAT,
            )
        )
    }

    @Test
    fun `超出时间窗口不是重复`() {
        assertFalse(
            BillDuplicateMatcher.matches(
                existing(),
                bill(occurredAt = baseTime + BillDuplicateMatcher.CONTENT_WINDOW_MS + 1),
                BillImportSource.WECHAT,
            )
        )
    }

    @Test
    fun `同金额同时间但商户不同不是重复`() {
        assertFalse(
            BillDuplicateMatcher.matches(
                existing(title = "美团"),
                bill(title = "京东"),
                BillImportSource.WECHAT,
            )
        )
    }

    @Test
    fun `账单对方名带备注后缀时仍能匹配通知里的主体名`() {
        assertTrue(
            BillDuplicateMatcher.matches(
                existing(title = "玉柳"),
                bill(title = "玉柳(李玉柳)"),
                BillImportSource.WECHAT,
            )
        )
    }

    @Test
    fun `已有记录是通用来源名时不再用名称排除`() {
        assertTrue(
            BillDuplicateMatcher.matches(
                existing(title = "微信"),
                bill(title = "美团"),
                BillImportSource.WECHAT,
            )
        )
    }
}
