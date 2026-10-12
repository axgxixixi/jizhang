package app.axg.test.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 表驱动解析测试。规则随微信/支付宝改版失效时，先在这里加用例、再改词表/正则。
 */
class PaymentNotificationParserTest {

    private val now = 1_791_504_000_000L // 固定"现在"（2026-10-09 附近）

    private fun parse(
        pkg: String = "com.tencent.mm",
        title: String? = "微信支付",
        body: String,
        postTime: Long = now - 1_000,
    ) = PaymentNotificationParser.parse(
        packageName = pkg,
        title = title,
        body = body,
        postTime = postTime,
        now = now,
        updateKey = "k|$postTime",
    )

    // ---------------- 正例 ----------------

    @Test
    fun `微信付款成功`() {
        val p = parse(body = "付款成功 ¥8.80")!!
        assertEquals("expense", p.direction)
        assertEquals(880L, p.amountCents)
        assertEquals(PaymentSource.WECHAT, p.source)
    }

    @Test
    fun `微信收款`() {
        val p = parse(body = "微信支付收款 12.34 元")!!
        assertEquals("income", p.direction)
        assertEquals(1234L, p.amountCents)
    }

    @Test
    fun `支付宝成功付款`() {
        val p = parse(
            pkg = "com.eg.android.AlipayGphone", title = "支付宝", body = "成功付款 15.00 元",
        )!!
        assertEquals("expense", p.direction)
        assertEquals(1500L, p.amountCents)
        assertEquals(PaymentSource.ALIPAY, p.source)
    }

    @Test
    fun `支付宝收款到账`() {
        val p = parse(
            pkg = "com.eg.android.AlipayGphone", title = "支付宝",
            body = "你有一笔 88.00 元收款到账",
        )!!
        assertEquals("income", p.direction)
        assertEquals(8800L, p.amountCents)
    }

    @Test
    fun `退款到账算收入`() {
        val p = parse(body = "退款到账 25 元")!!
        assertEquals("income", p.direction)
        assertEquals(2500L, p.amountCents)
    }

    @Test
    fun `千分位金额`() {
        val p = parse(body = "已付款 ¥1,234.56")!!
        assertEquals(123_456L, p.amountCents)
    }

    @Test
    fun `一元以下金额`() {
        val p = parse(body = "收款成功 0.01 元")!!
        assertEquals(1L, p.amountCents)
    }

    @Test
    fun `全角数字与全角货币符号`() {
        val p = parse(body = "付款成功 ￥１２．３４")!!
        assertEquals(1234L, p.amountCents)
    }

    @Test
    fun `非通用标题用作名称`() {
        val p = parse(title = "小李", body = "收款到账 20.00 元")!!
        assertEquals("小李", p.title)
    }

    @Test
    fun `通用标题落到来源名`() {
        val p = parse(body = "付款成功 ¥8.80")!!
        assertEquals("微信", p.title)
    }

    @Test
    fun `交易提醒带积分营销尾巴仍记账（真实文案回归）`() {
        // 真实通知：支付宝「交易提醒」，交易 + 营销尾巴混在同一条里。
        // 营销词（积分）不能反过来整条误杀真交易——它被丢过一次，这里是钉子
        val p = parse(
            pkg = "com.eg.android.AlipayGphone",
            title = "交易提醒",
            body = "你有一笔0.01元的支出，点击领取3个支付宝积分。",
        )!!
        assertEquals("expense", p.direction)
        assertEquals(1L, p.amountCents)
    }

    // ---------------- 反例（必须丢弃） ----------------

    @Test
    fun `非白名单包名`() {
        assertNull(parse(pkg = "com.other.app", body = "付款成功 ¥8.80"))
    }

    @Test
    fun `群聊消息无金额`() {
        assertNull(parse(title = "张三", body = "晚上吃饭吗"))
    }

    @Test
    fun `聊天里提到钱但无支付语义`() {
        assertNull(parse(title = "张三", body = "我转你 50 元"))
    }

    @Test
    fun `新的朋友`() {
        assertNull(parse(title = "微信", body = "新的朋友：王五 已添加你"))
    }

    @Test
    fun `立减金到账是营销不是收入`() {
        assertNull(parse(body = "立减金到账 2.00 元，可抵扣"))
    }

    @Test
    fun `优惠券到账`() {
        assertNull(parse(title = "支付宝", body = "优惠券已到账 5 元"))
    }

    @Test
    fun `语音通话`() {
        assertNull(parse(title = "张三", body = "邀请你语音通话"))
    }

    @Test
    fun `订阅号消息`() {
        assertNull(parse(title = "订阅号", body = "订阅号消息 3 条"))
    }

    @Test
    fun `纯积分通知无金额形态被挡`() {
        // 「积分」已从负向词移除，安全性由此关卡保证：积分数字不带"元/¥"形态
        assertNull(parse(title = "支付宝", body = "你有 300 积分即将过期，速去使用"))
    }

    @Test
    fun `多个不同金额时放弃（余额混入）`() {
        assertNull(parse(body = "付款成功 ¥8.80 余额 ¥1,234.56"))
    }

    @Test
    fun `方向词冲突时放弃`() {
        assertNull(parse(body = "付款成功，收款方已到账 50.00 元"))
    }

    @Test
    fun `没有方向词时放弃`() {
        assertNull(parse(body = "转账 50 元"))
    }

    @Test
    fun `金额为零放弃`() {
        assertNull(parse(body = "付款成功 ¥0.00"))
    }

    // ---------------- 时间与去重键 ----------------

    @Test
    fun `postTime 异常时回落当前时间`() {
        val zero = parse(body = "付款成功 ¥8.80", postTime = 0)!!
        assertEquals(now, zero.occurredAt)

        val future = parse(body = "付款成功 ¥8.80", postTime = now + 10 * 60_000)!!
        assertEquals(now, future.occurredAt)
    }

    @Test
    fun `postTime 正常时直接采用`() {
        val p = parse(body = "付款成功 ¥8.80", postTime = now - 5_000)!!
        assertEquals(now - 5_000, p.occurredAt)
    }

    @Test
    fun `去重键对同一输入稳定、对金额变化敏感`() {
        val a = parse(body = "付款成功 ¥8.80", postTime = 1_000)!!
        val b = parse(body = "付款成功 ¥8.80", postTime = 1_000)!!
        assertEquals(a.dedupKey, b.dedupKey)

        val c = parse(body = "付款成功 ¥8.81", postTime = 1_000)!!
        assertNotEquals(a.dedupKey, c.dedupKey)
    }

    @Test
    fun `原始文本被保留用于核对`() {
        val p = parse(body = "付款成功 ¥8.80")!!
        assertNotNull(p.rawText)
        assertEquals(true, p.rawText.contains("8.80"))
    }
}