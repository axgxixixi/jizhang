package com.jianji.app.data.import

import com.jianji.app.data.ledger.BillDirection
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 支付宝账单 CSV 解析。
 *
 * 支付宝导出的文件有三个特点，解析时必须处理：
 * 1. **编码是 GBK/GB18030**（不是 UTF-8），偶尔也可能被转存成 UTF-8；
 * 2. 正文前面有十几行导出说明，真正的表头是 `交易时间,交易分类,...` 那一行；
 * 3. 部分字段带制表符（如交易订单号），需要去掉。
 *
 * 只导入「支出 / 收入」两类；「不计收支」是转账、提现等资金搬运，
 * 记账时算进去会让收支统计失真。
 */
internal object AlipayCsvParser {

    private const val HEADER_TIME = "交易时间"
    private const val HEADER_COUNTERPARTY = "交易对方"
    private const val HEADER_PRODUCT = "商品说明"
    private const val HEADER_DIRECTION = "收/支"
    private const val HEADER_AMOUNT = "金额"
    private const val HEADER_STATUS = "交易状态"
    private const val HEADER_TRANSACTION_ID = "交易订单号"
    private const val HEADER_NOTE = "备注"

    fun parse(input: InputStream): ParsedBillFile {
        val bytes = BillImportUtils.readLimited(input)
        val text = decode(bytes)
        val lines = text.split('\n')
        // 表头之前的导出说明里没有逗号分隔的表格数据，按行定位最稳
        val headerLineIndex = lines.indexOfFirst { line ->
            line.contains(HEADER_TIME) && line.contains(HEADER_DIRECTION)
        }
        if (headerLineIndex < 0) return ParsedBillFile(emptyList(), 0)

        val table = parseCsv(lines.drop(headerLineIndex).joinToString("\n"))
        if (table.isEmpty()) return ParsedBillFile(emptyList(), 0)

        // BOM 已在 decode() 里处理，这里只需去空白
        val header = table.first().map { it.trim() }
        val columns = header.withIndex().associate { (index, name) -> name to index }
        val timeIndex = columns[HEADER_TIME] ?: return ParsedBillFile(emptyList(), 0)
        val directionIndex = columns[HEADER_DIRECTION] ?: return ParsedBillFile(emptyList(), 0)
        val amountIndex = columns[HEADER_AMOUNT] ?: return ParsedBillFile(emptyList(), 0)

        val items = ArrayList<ImportedBill>()
        var skipped = 0
        val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            isLenient = false
        }

        for (row in table.drop(1)) {
            if (row.all { it.isBlank() }) continue

            val direction = when (row.value(directionIndex)) {
                "支出" -> BillDirection.EXPENSE
                "收入" -> BillDirection.INCOME
                else -> {
                    skipped++
                    continue
                }
            }

            val status = row.value(columns[HEADER_STATUS])
            if (status.contains("关闭") || status.contains("失败")) {
                skipped++
                continue
            }

            val amountCents = BillImportUtils.parseYuanToCents(row.value(amountIndex))
            if (amountCents == null) {
                skipped++
                continue
            }

            val occurredAt = runCatching {
                timeFormat.parse(row.value(timeIndex))?.time
            }.getOrNull()
            if (occurredAt == null) {
                skipped++
                continue
            }

            val counterparty = row.value(columns[HEADER_COUNTERPARTY])
            val product = row.value(columns[HEADER_PRODUCT])
            val extraNote = row.value(columns[HEADER_NOTE])
            val title = when {
                !BillImportUtils.isBlankOrSlash(counterparty) -> counterparty
                !BillImportUtils.isBlankOrSlash(product) -> product
                else -> "支付宝导入"
            }
            val note = buildNote(title, product, extraNote)
            val transactionId = row.value(columns[HEADER_TRANSACTION_ID])

            items += ImportedBill(
                clientKey = BillImportUtils.clientKey(
                    source = BillImportSource.ALIPAY,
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

    /** 备注只保留「商品说明 / 备注」中与标题不重复的部分。 */
    private fun buildNote(title: String, product: String, note: String): String = buildList {
        if (!BillImportUtils.isBlankOrSlash(product) && product != title) add(product)
        if (!BillImportUtils.isBlankOrSlash(note) && note != title && note != product) add(note)
    }.joinToString(" · ").take(120)

    private fun List<String>.value(index: Int?): String =
        if (index == null) "" else getOrNull(index)?.replace("\t", "")?.trim().orEmpty()

    /**
     * 支付宝导出通常是 GB18030；先按 UTF-8 严格解码，失败再回退 GB18030。
     * 带 UTF-8 BOM 的文件直接按 UTF-8 读取。
     */
    private fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        val strictUtf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            strictUtf8.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            val gb = runCatching { Charset.forName("GB18030") }
                .getOrElse { Charset.forName("GBK") }
            String(bytes, gb)
        }
    }

    /**
     * 完整的 CSV 解析：支持引号包裹、字段内逗号、双引号转义和引号内换行。
     * 支付宝的「商品说明」偶尔带逗号，不能简单按 split(",")。
     */
    private fun parseCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var index = 0
        while (index < text.length) {
            val char = text[index]
            when {
                inQuotes && char == '"' && index + 1 < text.length && text[index + 1] == '"' -> {
                    field.append('"')
                    index++
                }
                char == '"' -> inQuotes = !inQuotes
                char == ',' && !inQuotes -> {
                    row.add(field.toString())
                    field.clear()
                }
                (char == '\n' || char == '\r') && !inQuotes -> {
                    if (char == '\r' && index + 1 < text.length && text[index + 1] == '\n') index++
                    row.add(field.toString())
                    field.clear()
                    if (row.any { it.isNotEmpty() }) rows.add(row)
                    row = ArrayList()
                }
                else -> field.append(char)
            }
            index++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotEmpty() }) rows.add(row)
        }
        return rows
    }
}
