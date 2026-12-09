package com.jianji.app.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 表驱动解析测试（移植自 test 项目，另补 jianji 特有的几条门与富化规则）。
 *
 * 规则随微信/支付宝改版失效时，先在这里加用例、再改词表/正则。
 * 用例名用反引号中文，与项目既有风格一致。
 */
class PaymentNotificationParserTest {

    private val now = 1_791_504_000_000L // 固定"现在"（2026-10-09 附近）

    private fun parse(
        pkg: String = PaymentSource.WECHAT.packageName,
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
        assertEquals(PaymentDirection.EXPENSE, p.direction)
        assertEquals(880L, p.amountCents)
        assertEquals(PaymentSource.WECHAT, p.source)
    }

    @Test
    fun `解析结果带回归一化后的通知原文`() {
        // rawText 随账单落库并上传（与 test 内核一致）：全角输入也要归一后再带回
        val p = parse(body = "付款成功 ￥１２．３４")!!
        assertEquals("付款成功 ¥12.34", p.rawText)
    }

    @Test
    fun `微信收款`() {
        val p = parse(body = "微信支付收款 12.34 元")!!
        assertEquals(PaymentDirection.INCOME, p.direction)
        assertEquals(1234L, p.amountCents)
    }

    @Test
    fun `支付宝成功付款`() {
        val p = parse(
            pkg = PaymentSource.ALIPAY.packageName, title = "支付宝", body = "成功付款 15.00 元",
        )!!
        assertEquals(PaymentDirection.EXPENSE, p.direction)
        assertEquals(1500L, p.amountCents)
        assertEquals(PaymentSource.ALIPAY, p.source)
    }

    @Test
    fun `支付宝收款到账`() {
        val p = parse(
            pkg = PaymentSource.ALIPAY.packageName,
            title = "支付宝",
            body = "你有一笔 88.00 元收款到账",
        )!!
        assertEquals(PaymentDirection.INCOME, p.direction)
        assertEquals(8800L, p.amountCents)
    }

    @Test
    fun `退款到账算收入`() {
        val p = parse(body = "退款到账 25 元")!!
        assertEquals(PaymentDirection.INCOME, p.direction)
        assertEquals(2500L, p.amountCents)
    }

    @Test
    fun `千分位金额`() {
        val p = parse(body = "已付款 ¥1,234.56")!!
        assertEquals(123_456L, p.amountCents)
    }

    @Test
    fun `不带千分位的四位金额也要整段取出`() {
        // 真机上「¥1234.56」这种写法很常见；截成 ¥123 就是一笔错账（见解析器里的正则注释）
        assertEquals(123_456L, parse(body = "已付款 ¥1234.56")!!.amountCents)
        assertEquals(123_456L, parse(body = "付款成功 1234.56 元")!!.amountCents)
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
            pkg = PaymentSource.ALIPAY.packageName,
            title = "交易提醒",
            body = "你有一笔0.01元的支出，点击领取3个支付宝积分。",
        )!!
        assertEquals(PaymentDirection.EXPENSE, p.direction)
        assertEquals(1L, p.amountCents)
    }

    // ---------------- 反例（必须丢弃） ----------------

    @Test
    fun `非白名单包名`() {
        assertNull(parse(pkg = "com.other.app", body = "付款成功 ¥8.80"))
    }

    @Test
    fun `标题里出现微信字样但包名不符时不记账`() {
        // 来源只能看包名，绝不能因为标题里写了「微信」就当成微信支付
        assertNull(parse(pkg = "com.example.fake", title = "微信支付", body = "你已支付 ¥99.00"))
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
        // 「积分」不在负向词表里，安全性由此关卡保证：积分数字不带"元/¥"形态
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

    @Test
    fun `金额超出合理范围放弃`() {
        // 单笔上限 100 万元：把订单号之类误当金额时，宁可不记也不要凭空冒出一笔巨款
        assertNull(parse(body = "付款成功 ¥1000001.00"))
    }

    // ---------------- jianji 特有的几道门与富化 ----------------

    @Test
    fun `验证码通知不记账`() {
        assertNull(parse(title = "支付宝", body = "验证码 123456，用于支付，¥0.00"))
    }

    @Test
    fun `验证码提醒带金额也拒绝`() {
        // 单独一道门的意义：验证码内容既不落库也不进日志，先拒再说
        assertNull(parse(body = "付款验证码 123456，付款金额 ¥8.80"))
    }

    @Test
    fun `角色词不干扰方向判定`() {
        // 「收款方」描述的是对方身份，不该把一笔支出挤成"方向歧义"
        val p = parse(body = "付款成功 ¥8.80 收款方 张三")!!
        assertEquals(PaymentDirection.EXPENSE, p.direction)
        assertEquals(880L, p.amountCents)
    }

    @Test
    fun `商户优先于标题`() {
        val p = parse(
            pkg = PaymentSource.ALIPAY.packageName,
            title = "支付宝",
            body = "你已成功付款 26.00 元，向瑞幸咖啡付款",
        )!!
        assertEquals("瑞幸咖啡", p.title)
    }

    @Test
    fun `商户提取不到时回落到标题`() {
        val p = parse(title = "小李", body = "收款到账 20.00 元")!!
        assertEquals("小李", p.title)
    }

    @Test
    fun `带交易单号时用单号做幂等键`() {
        val p = parse(body = "你已支付 ¥30.00 交易单号 4200001234202601011234567890")!!
        assertEquals(
            DedupeKeyFactory.fromTransactionId(
                PaymentSource.WECHAT,
                "4200001234202601011234567890",
            ),
            p.clientKey,
        )
    }

    // ---------------- 时间与幂等键 ----------------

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
    fun `幂等键对同一输入稳定、对金额变化敏感`() {
        val a = parse(body = "付款成功 ¥8.80", postTime = 1_000)!!
        val b = parse(body = "付款成功 ¥8.80", postTime = 1_000)!!
        assertEquals(a.clientKey, b.clientKey)

        val c = parse(body = "付款成功 ¥8.81", postTime = 1_000)!!
        assertNotEquals(a.clientKey, c.clientKey)
    }

    @Test
    fun `金额相同的两笔不同交易不会被误去重`() {
        // 两笔都是 ¥8.80，但通知投递时间不同（真实的两笔消费），必须得到不同的键
        val first = parse(body = "付款成功 ¥8.80", postTime = 1_000)!!
        val second = parse(body = "付款成功 ¥8.80", postTime = 61_000)!!
        assertNotEquals(first.clientKey, second.clientKey)
    }

    @Test
    fun `解析结果带回通知原文且超长截断`() {
        // 与 test 内核一致：原文随结果落库/上传；截 512 字符防止超长串进库
        val long = "付款成功 ¥8.80 " + "备注".repeat(400)
        val p = parse(body = long)!!
        assertEquals(512, p.rawText.length)
        assertTrue(p.rawText.startsWith("付款成功 ¥8.80"))
    }

    @Test
    fun `丢弃原因只给结构化标签不带正文`() {
        var reject: String? = null
        val parsed = PaymentNotificationParser.parse(
            packageName = PaymentSource.WECHAT.packageName,
            title = "微信",
            body = "聊天里说了一句 998877 的事",
            postTime = now - 1_000,
            now = now,
            updateKey = "k",
            onReject = { reject = it },
        )
        assertNull(parsed)
        val reason = requireNotNull(reject)
        assertTrue(!reason.contains("998877"))
    }
}