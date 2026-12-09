package com.jianji.app.data.import

import com.jianji.app.data.ledger.BillDirection
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class WechatXlsxParserTest {

    @Test
    fun `解析表头与数据行，中性交易跳过`() {
        val result = buildXlsx().inputStream().use(WechatXlsxParser::parse)

        assertEquals(1, result.items.size)
        assertEquals(1, result.skipped)

        val item = result.items.first()
        assertEquals(800L, item.amountCents)
        assertEquals(BillDirection.EXPENSE, item.direction)
        assertEquals("涵玉小商店", item.title)
        assertEquals("收款方备注:二维码收款", item.note)
        assertEquals("tx:WECHAT:53110002239126202609280066283958", item.clientKey)
    }

    @Test
    fun `Excel 序列日期按账单上的墙上时间还原`() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            val millis = WechatXlsxParser.excelSerialToMillis(46293.96523148148)
            val text = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(millis!!))
            assertEquals("2026-09-28 23:09:56", text)
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `非 xlsx 文件返回空结果`() {
        val result = ByteArrayInputStream("not a zip".toByteArray()).use(WechatXlsxParser::parse)
        assertEquals(0, result.items.size)
        assertEquals(0, result.skipped)
    }

    /** 在内存里拼一个最小 xlsx：共享字符串 + 一个 worksheet。 */
    private fun buildXlsx(): ByteArray {
        val sharedStrings = listOf(
            "微信支付账单明细",
            "交易时间", "交易类型", "交易对方", "商品", "收/支", "金额(元)",
            "支付方式", "当前状态", "交易单号", "商户单号", "备注",
            "商户消费", "涵玉小商店", "收款方备注:二维码收款", "支出",
            "零钱通", "支付成功", "53110002239126202609280066283958",
            "10001073012026092801936006285567", "/", "中性交易",
        )
        val sharedXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8"?>""")
            append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
            sharedStrings.forEach { append("<si><t>").append(it).append("</t></si>") }
            append("</sst>")
        }
        val sheetXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8"?>""")
            append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
            append("""<row r="1"><c r="A1" t="s"><v>0</v></c></row>""")
            // 表头：A..K
            append("<row r=\"2\">")
            (1..11).forEachIndexed { index, sharedIndex ->
                val column = ('A' + index)
                append("<c r=\"$column" + "2\" t=\"s\"><v>$sharedIndex</v></c>")
            }
            append("</row>")
            // 一条支出
            append("<row r=\"3\">")
            append("""<c r="A3"><v>46293.96523148148</v></c>""")
            append("""<c r="B3" t="s"><v>12</v></c>""")
            append("""<c r="C3" t="s"><v>13</v></c>""")
            append("""<c r="D3" t="s"><v>14</v></c>""")
            append("""<c r="E3" t="s"><v>15</v></c>""")
            append("""<c r="F3"><v>8</v></c>""")
            append("""<c r="G3" t="s"><v>16</v></c>""")
            append("""<c r="H3" t="s"><v>17</v></c>""")
            append("""<c r="I3" t="s"><v>18</v></c>""")
            append("""<c r="J3" t="s"><v>19</v></c>""")
            append("""<c r="K3" t="s"><v>20</v></c>""")
            append("</row>")
            // 一条中性交易（充值 / 提现），应跳过
            append("<row r=\"4\">")
            append("""<c r="A4"><v>46293.9</v></c>""")
            append("""<c r="B4" t="s"><v>12</v></c>""")
            append("""<c r="C4" t="s"><v>13</v></c>""")
            append("""<c r="E4" t="s"><v>21</v></c>""")
            append("""<c r="F4"><v>100</v></c>""")
            append("""<c r="H4" t="s"><v>17</v></c>""")
            append("""<c r="I4" t="s"><v>19</v></c>""")
            append("</row>")
            append("</sheetData></worksheet>")
        }

        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun writeEntry(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            writeEntry("xl/sharedStrings.xml", sharedXml)
            writeEntry("xl/worksheets/sheet1.xml", sheetXml)
        }
        return output.toByteArray()
    }
}
