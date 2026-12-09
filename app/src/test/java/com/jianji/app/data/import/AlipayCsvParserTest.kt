package com.jianji.app.data.import

import com.jianji.app.data.ledger.BillDirection
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlipayCsvParserTest {

    private fun parse(csv: String): ParsedBillFile =
        ByteArrayInputStream(csv.toByteArray(Charsets.UTF_8)).use(AlipayCsvParser::parse)

    @Test
    fun `跳过导出说明，按表头解析收支记录`() {
        val csv = """
            导出信息：
            共4笔记录
            收入：1笔 100.00元
            支出：2笔 3.91元
            不计收支：1笔 10.00元
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,
            2026-09-27 17:37:53,转账红包,玉柳(李玉柳),155******25,转账,支出,0.01,账户余额,交易成功,20260927200040011100110026775850	,	,,
            2026-09-27 18:00:00,转账红包,张三,155******26,转账,不计收支,10.00,账户余额,交易成功,20260927200040011100110026775851,,,
            2026-09-27 19:00:00,生活服务,商户,xxx,商品,支出,3.90,账户余额,交易关闭,20260927200040011100110026775852,,,
            2026-09-28 09:00:00,收入,公司,xxx,工资,收入,100.00,账户余额,交易成功,20260928200040011100110026775853,,,
        """.trimIndent()

        val result = parse(csv)

        assertEquals(2, result.items.size)
        assertEquals(2, result.skipped)

        val expense = result.items.first()
        assertEquals(1L, expense.amountCents)
        assertEquals(BillDirection.EXPENSE, expense.direction)
        assertEquals("玉柳(李玉柳)", expense.title)
        assertEquals("tx:ALIPAY:20260927200040011100110026775850", expense.clientKey)

        val income = result.items.last()
        assertEquals(10_000L, income.amountCents)
        assertEquals(BillDirection.INCOME, income.direction)
        assertEquals("公司", income.title)
    }

    @Test
    fun `字段内的逗号不会拆错列`() {
        val csv = """
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,
            2026-09-27 17:37:53,生活服务,便利店,xxx,"咖啡,面包",支出,12.50,账户余额,交易成功,20260927200040011100110026775850,,,
        """.trimIndent()

        val result = parse(csv)

        assertEquals(1, result.items.size)
        assertEquals(1_250L, result.items.first().amountCents)
        assertEquals("便利店", result.items.first().title)
        assertTrue(result.items.first().note.contains("咖啡,面包"))
    }

    @Test
    fun `零金额与失败状态不入账`() {
        val csv = """
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,
            2026-09-27 17:37:53,生活服务,商户,xxx,商品,支出,0.00,账户余额,交易成功,20260927200040011100110026775850,,,
            2026-09-27 18:37:53,生活服务,商户,xxx,商品,支出,5.00,账户余额,交易失败,20260927200040011100110026775851,,,
        """.trimIndent()

        val result = parse(csv)

        assertEquals(0, result.items.size)
        assertEquals(2, result.skipped)
    }

    @Test
    fun `无法识别表头时返回空结果`() {
        val result = parse("这不是账单文件\n随便一些内容")
        assertEquals(0, result.items.size)
        assertEquals(0, result.skipped)
    }
}
