package com.jianji.app.data.import

import com.jianji.app.data.ledger.BillDirection
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element

/**
 * 微信账单 XLSX 解析。
 *
 * 微信导出的 xlsx 结构很固定：前面十几行是导出说明，真正的表头是
 * `交易时间 | 交易类型 | 交易对方 | 商品 | 收/支 | 金额(元) | ...`，
 * 数据从表头下一行开始。
 *
 * 不引入 Apache POI（体积大、在 Android 上问题多）：xlsx 本质是 zip +
 * XML，这里只读 `xl/sharedStrings.xml` 与第一个 worksheet，足够覆盖账单。
 *
 * 微信的时间列是 Excel 序列日期（如 `46293.96523148148`），按「墙上时间」
 * 还原到设备本地时区；金额列是「元」字符串。
 */
internal object WechatXlsxParser {

    private const val MAX_SHARED_STRINGS_BYTES = 10 * 1024 * 1024
    private const val MAX_SHEET_BYTES = 20 * 1024 * 1024

    fun parse(input: InputStream): ParsedBillFile {
        var sharedStringsBytes: ByteArray? = null
        var sheetBytes: ByteArray? = null

        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                when {
                    entry.name == "xl/sharedStrings.xml" ->
                        sharedStringsBytes = BillImportUtils.readLimited(zip, MAX_SHARED_STRINGS_BYTES)

                    sheetBytes == null &&
                        entry.name.startsWith("xl/worksheets/") &&
                        entry.name.endsWith(".xml") ->
                        sheetBytes = BillImportUtils.readLimited(zip, MAX_SHEET_BYTES)
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val sheet = sheetBytes ?: return ParsedBillFile(emptyList(), 0)
        val sharedStrings = sharedStringsBytes?.let(::parseSharedStrings).orEmpty()
        val rows = parseSheet(sheet, sharedStrings)

        // 表头按内容定位，不依赖固定行号（不同版本的导出说明行数可能变化）
        val headerRowIndex = rows.indexOfFirst { row ->
            row.values.any { it.contains("交易时间") } &&
                row.values.any { it.contains("收/支") }
        }
        if (headerRowIndex < 0) return ParsedBillFile(emptyList(), 0)

        val header = rows[headerRowIndex]
        val columns = header.entries.associate { (index, name) -> name.trim() to index }
        val timeColumn = columns["交易时间"] ?: return ParsedBillFile(emptyList(), 0)
        val directionColumn = columns["收/支"] ?: return ParsedBillFile(emptyList(), 0)
        val amountColumn = columns.entries.firstOrNull { it.key.startsWith("金额") }?.value
            ?: return ParsedBillFile(emptyList(), 0)
        val counterpartyColumn = columns["交易对方"]
        val productColumn = columns["商品"]
        val statusColumn = columns.entries.firstOrNull { it.key.contains("状态") }?.value
        val transactionColumn = columns["交易单号"]
        val noteColumn = columns["备注"]

        val items = ArrayList<ImportedBill>()
        var skipped = 0

        for (row in rows.drop(headerRowIndex + 1)) {
            val timeRaw = row[timeColumn]?.trim().orEmpty()
            if (timeRaw.isEmpty()) continue

            val direction = when (row[directionColumn]?.trim()) {
                "支出" -> BillDirection.EXPENSE
                "收入" -> BillDirection.INCOME
                // 「中性交易」是充值/提现/还款等资金搬运，不计入收支
                else -> {
                    skipped++
                    continue
                }
            }

            val status = statusColumn?.let { row[it] }?.trim().orEmpty()
            if (status.contains("失败") || status.contains("关闭") || status.contains("已撤销")) {
                skipped++
                continue
            }

            val amountCents = BillImportUtils.parseYuanToCents(row[amountColumn].orEmpty())
            if (amountCents == null) {
                skipped++
                continue
            }

            val occurredAt = excelSerialToMillis(timeRaw.toDoubleOrNull())
                ?: parseDateTimeText(timeRaw)
            if (occurredAt == null) {
                skipped++
                continue
            }

            val counterparty = counterpartyColumn?.let { row[it] }?.trim().orEmpty()
            val product = productColumn?.let { row[it] }?.trim().orEmpty()
            val extraNote = noteColumn?.let { row[it] }?.trim().orEmpty()
            val title = when {
                !BillImportUtils.isBlankOrSlash(counterparty) -> counterparty
                !BillImportUtils.isBlankOrSlash(product) -> product
                else -> "微信导入"
            }
            val note = buildNote(title, product, extraNote)
            val transactionId = transactionColumn?.let { row[it] }?.trim()

            items += ImportedBill(
                clientKey = BillImportUtils.clientKey(
                    source = BillImportSource.WECHAT,
                    transactionId = transactionId,
                    occurredAt = occurredAt,
                    amountCents = amountCents,
                    direction = direction,
                    title = title,
                ),
                amountCents = amountCents,
                direction = direction,
                title = title,
                note = note,
                occurredAt = occurredAt,
            )
        }
        return ParsedBillFile(items, skipped)
    }

    /** 备注只保留「商品 / 备注」中与标题不重复的部分。 */
    private fun buildNote(title: String, product: String, note: String): String = buildList {
        if (!BillImportUtils.isBlankOrSlash(product) && product != title) add(product)
        if (!BillImportUtils.isBlankOrSlash(note) && note != title && note != product) add(note)
    }.joinToString(" · ").take(120)

    // ---------------- XLSX 结构 ----------------

    /** 共享字符串表：每个 `<si>` 可能由多段 `<t>`（富文本）组成，全部拼接。 */
    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val document = parseXml(bytes)
        val nodes = document.getElementsByTagName("si")
        return (0 until nodes.length).map { index ->
            val element = nodes.item(index) as? Element ?: return@map ""
            val texts = element.getElementsByTagName("t")
            buildString {
                for (i in 0 until texts.length) {
                    append(texts.item(i).textContent.orEmpty())
                }
            }
        }
    }

    /** worksheet → 行列表；每行是「列序号 → 单元格文本」。 */
    private fun parseSheet(bytes: ByteArray, sharedStrings: List<String>): List<Map<Int, String>> {
        val document = parseXml(bytes)
        val rowNodes = document.getElementsByTagName("row")
        val rows = ArrayList<Map<Int, String>>(rowNodes.length)
        for (rowIndex in 0 until rowNodes.length) {
            val row = rowNodes.item(rowIndex) as? Element ?: continue
            val cells = HashMap<Int, String>()
            val cellNodes = row.getElementsByTagName("c")
            for (cellIndex in 0 until cellNodes.length) {
                val cell = cellNodes.item(cellIndex) as? Element ?: continue
                val column = columnIndex(cell.getAttribute("r")) ?: continue
                val value = when (cell.getAttribute("t")) {
                    "s" -> {
                        val sharedIndex = childText(cell, "v")?.trim()?.toIntOrNull() ?: continue
                        sharedStrings.getOrNull(sharedIndex).orEmpty()
                    }
                    "inlineStr" -> {
                        val inline = firstChild(cell, "is") ?: continue
                        val texts = inline.getElementsByTagName("t")
                        buildString {
                            for (i in 0 until texts.length) {
                                append(texts.item(i).textContent.orEmpty())
                            }
                        }
                    }
                    else -> childText(cell, "v").orEmpty()
                }
                cells[column] = value
            }
            rows.add(cells)
        }
        return rows
    }

    private fun parseXml(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
        }
        // 用户选择的文件不可信：禁用 DTD / 外部实体，防 XXE
        runCatching {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        runCatching {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        }
        runCatching {
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        runCatching { factory.isXIncludeAware = false }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    /** 单元格引用（如 "AB12"）→ 从 0 开始的列序号。 */
    private fun columnIndex(reference: String): Int? {
        var value = 0
        var found = false
        for (char in reference) {
            when (char) {
                in 'A'..'Z' -> {
                    value = value * 26 + (char - 'A' + 1)
                    found = true
                }
                in 'a'..'z' -> {
                    value = value * 26 + (char - 'a' + 1)
                    found = true
                }
                else -> break
            }
        }
        return if (found) value - 1 else null
    }

    private fun firstChild(element: Element, tag: String): Element? {
        val children = element.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element && node.nodeName == tag) return node
        }
        return null
    }

    private fun childText(element: Element, tag: String): String? =
        firstChild(element, tag)?.textContent

    /**
     * Excel 序列日期 → 本地时间毫秒。
     *
     * 微信账单的序列值表示的是**墙上时间**（UTC+08:00），直接按 UTC 转 epoch
     * 再用本地时区格式化会偏移。这里先在 UTC 下还原年月日时分秒，再把这组
     * 字段放回设备默认时区，得到「账单上写的时间」。
     *
     * 1900 日期系统的起点是 1899-12-30（已包含 Excel 的闰年 bug 修正）。
     */
    internal fun excelSerialToMillis(serial: Double?): Long? {
        if (serial == null || !serial.isFinite() || serial <= 0 || serial > 100_000) return null
        val utc = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(1899, Calendar.DECEMBER, 30, 0, 0, 0)
        }
        utc.timeInMillis = utc.timeInMillis + (serial * 86_400_000.0).toLong()

        val local = Calendar.getInstance()
        local.clear()
        local.set(
            utc.get(Calendar.YEAR),
            utc.get(Calendar.MONTH),
            utc.get(Calendar.DAY_OF_MONTH),
            utc.get(Calendar.HOUR_OF_DAY),
            utc.get(Calendar.MINUTE),
            utc.get(Calendar.SECOND),
        )
        local.set(Calendar.MILLISECOND, utc.get(Calendar.MILLISECOND))
        return local.timeInMillis
    }

    /** 少数导出工具会把时间写成文本，作为序列日期的兜底。 */
    private fun parseDateTimeText(text: String): Long? {
        val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy/M/d H:mm:ss", "yyyy/M/d H:mm")
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(text)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}
