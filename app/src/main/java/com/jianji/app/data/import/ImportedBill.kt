package com.jianji.app.data.import

import com.jianji.app.data.ledger.BillDirection
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest

/** 单笔金额上限（分）：100 万元，与通知解析保持一致。 */
private const val MAX_AMOUNT_CENTS = 100_000_000L

/** 从账单文件里解析出的一条记录（尚未落库）。 */
data class ImportedBill(
    val clientKey: String,
    val amountCents: Long,
    val direction: BillDirection,
    val title: String,
    val note: String,
    val occurredAt: Long,
)

/** 一个账单文件的解析结果。 */
data class ParsedBillFile(
    val items: List<ImportedBill>,
    /** 方向不支持、状态无效、金额/时间解析失败等被跳过的行数。 */
    val skipped: Int,
)

/** 一次导入的结果（导入完成后的界面反馈）。 */
data class BillImportSummary(
    val source: BillImportSource,
    val imported: Int,
    /** 方向不支持、状态无效、金额/时间解析失败等无效行。 */
    val skipped: Int,
    /** 精确键或内容特征判定为「已存在」的重复行。 */
    val duplicates: Int,
) {
    fun message(): String = when {
        imported > 0 && duplicates > 0 && skipped > 0 ->
            "已导入 $imported 笔，跳过 $duplicates 笔重复、$skipped 笔无效"

        imported > 0 && duplicates > 0 -> "已导入 $imported 笔，跳过 $duplicates 笔重复"
        imported > 0 && skipped > 0 -> "已导入 $imported 笔，跳过 $skipped 笔无效"
        imported > 0 -> "已导入 $imported 笔"
        duplicates > 0 && skipped > 0 -> "没有新记录（$duplicates 笔已存在，$skipped 笔无效）"
        duplicates > 0 -> "没有新记录（$duplicates 笔已存在）"
        skipped > 0 -> "没有可导入的记录（跳过 $skipped 笔）"
        else -> "没有找到可导入的账单"
    }
}

/** 解析器共用的小工具（金额、幂等键、读流上限）。 */
internal object BillImportUtils {

    /** 单次读取上限：账单文件正常只有几百 KB，超过这个量级视为异常。 */
    const val MAX_FILE_BYTES = 20 * 1024 * 1024

    /**
     * 生成幂等键。
     *
     * 有交易单号时与通知链路共用 `tx:<来源>:<单号>`；没有单号时用
     * 来源 + 时间 + 金额 + 方向 + 名称的哈希，重复导入同一文件仍是同一个键。
     */
    fun clientKey(
        source: BillImportSource,
        transactionId: String?,
        occurredAt: Long,
        amountCents: Long,
        direction: BillDirection,
        title: String,
    ): String {
        val id = transactionId
            ?.replace("\t", "")
            ?.trim()
            ?.takeIf { it.length >= 6 && it != "/" }
        if (id != null) return "tx:${source.keyPrefix}:$id"
        val raw = "${source.wire}|$occurredAt|$amountCents|${direction.wire}|${title.take(32)}"
        return "imp:" + sha1Hex(raw).take(32)
    }

    /** 把账单里的「元」字符串转成「分」；非法、非正、超上限都返回 null。 */
    fun parseYuanToCents(raw: String): Long? {
        val cleaned = raw
            .replace("¥", "")
            .replace("￥", "")
            .replace(",", "")
            .replace("\t", "")
            .replace(" ", "")
            .trim()
        if (cleaned.isEmpty()) return null
        val value = cleaned.toBigDecimalOrNull() ?: return null
        if (value <= BigDecimal.ZERO) return null
        val cents = try {
            value.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
        } catch (_: ArithmeticException) {
            return null
        }
        return cents.takeIf { it in 1..MAX_AMOUNT_CENTS }
    }

    /** 空值或账单里表示「无」的 "/" 都视为没有内容。 */
    fun isBlankOrSlash(value: String?): Boolean {
        val text = value?.trim().orEmpty()
        return text.isEmpty() || text == "/"
    }

    /** 读取到上限为止；超过上限直接失败，避免异常文件耗尽内存。 */
    fun readLimited(input: InputStream, maxBytes: Int = MAX_FILE_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw IOException("账单文件过大")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun sha1Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
