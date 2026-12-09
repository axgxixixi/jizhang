package com.jianji.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

private const val TAG = "AvatarStore"

/** 头像输出边长（px）。头像最大显示 60dp，xxxhdpi 下 240px，512 留足余量。 */
private const val AVATAR_SIZE = 512

/** JPEG 质量。头像不是照片展示，86 在肉眼无损与体积之间比较平衡（约 30–80KB）。 */
private const val JPEG_QUALITY = 86

/** EXIF 只需要读 APP1 段，最多读这么多字节，避免把整张照片读进内存。 */
private const val EXIF_READ_LIMIT = 128 * 1024

/**
 * 当前账号的头像快照。
 *
 * [version] 每次保存 / 删除 / 账号切换都会递增：文件路径可能不变（同一个用户
 * 反复换头像），Compose 靠它重新解码，而不是拿旧 Bitmap 继续显示。
 */
data class AvatarSnapshot(
    val userId: Long? = null,
    val file: File? = null,
    val version: Long = 0L,
)

/**
 * 本机头像存储。
 *
 * 服务端 `UserDto` 没有头像字段、也没有资料更新接口，所以头像只存在本机
 * （`filesDir/avatars/avatar_<userId>.jpg`），按账号分文件，换设备不跟随。
 * 未登录 / 没设置过头像时 [AvatarSnapshot.file] 为 null，界面显示默认头像。
 *
 * 保存流程：解码时按目标尺寸降采样 → 应用 EXIF 方向 → 居中裁成正方形 →
 * 缩放到 512px → 写临时文件后原子替换。整个过程在 IO 线程，失败返回 false，
 * 由界面如实提示，不假装成功。
 */
class AvatarStore(private val context: Context) {

    private val dir = File(context.filesDir, "avatars")

    private val _state = MutableStateFlow(AvatarSnapshot())
    val state: StateFlow<AvatarSnapshot> = _state.asStateFlow()

    private var version = 0L

    /** 某个账号的头像文件（不保证存在）。 */
    fun fileFor(userId: Long): File = File(dir, "avatar_$userId.jpg")

    /**
     * 切到某个账号（null = 未登录），同步一次快照。
     *
     * 会话变化时由 ViewModel 调用；文件是否存在决定界面显示自定义头像还是默认头像。
     */
    fun refresh(userId: Long?) {
        version += 1
        val file = userId?.let { fileFor(it) }?.takeIf { it.isFile }
        _state.value = AvatarSnapshot(userId, file, version)
    }

    /** 保存新头像；返回是否成功。 */
    suspend fun save(userId: Long, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val bitmap = decodeSquare(uri) ?: return@withContext false
            dir.mkdirs()

            val target = fileFor(userId)
            val tmp = File(dir, "avatar_$userId.tmp")
            val written = FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            bitmap.recycle()

            if (!written) {
                tmp.delete()
                return@withContext false
            }
            // 先写临时文件再替换：写一半被中断也不会把旧头像弄坏
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            refresh(userId)
            true
        } catch (e: Exception) {
            Log.w(TAG, "保存头像失败", e)
            false
        }
    }

    /** 删除自定义头像，回到默认头像。 */
    suspend fun reset(userId: Long) = withContext(Dispatchers.IO) {
        fileFor(userId).delete()
        refresh(userId)
    }

    // ---------------- 解码 ----------------

    /**
     * 读取相册图片并裁成正方形。
     *
     * 先只读尺寸算降采样，再真正解码——避免把一张 4000×3000 的原图整个读进内存。
     */
    private fun decodeSquare(uri: Uri): Bitmap? {
        val resolver = context.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, AVATAR_SIZE)
        }
        var bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null

        // BitmapFactory 不会应用 EXIF 方向，竖拍照片不处理会躺倒
        val orientation = resolver.openInputStream(uri)?.use { readExifOrientation(it) } ?: 1
        if (orientation != 1) {
            bitmap = applyOrientation(bitmap, orientation)
        }

        val side = minOf(bitmap.width, bitmap.height)
        val square = Bitmap.createBitmap(
            bitmap,
            (bitmap.width - side) / 2,
            (bitmap.height - side) / 2,
            side,
            side,
        )
        if (square !== bitmap) bitmap.recycle()

        if (square.width <= AVATAR_SIZE) return square
        val scaled = Bitmap.createScaledBitmap(square, AVATAR_SIZE, AVATAR_SIZE, true)
        if (scaled !== square) square.recycle()
        return scaled
    }

    /** 让解码后的短边不小于 [target]（2 的幂，BitmapFactory 的要求）。 */
    private fun sampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        while (minOf(width, height) / (sample * 2) >= target) {
            sample *= 2
        }
        return sample
    }

    private fun applyOrientation(src: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            2 -> matrix.setScale(-1f, 1f)
            3 -> matrix.setRotate(180f)
            4 -> matrix.setScale(1f, -1f)
            5 -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            6 -> matrix.setRotate(90f)
            7 -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            8 -> matrix.setRotate(-90f)
            else -> return src
        }
        val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        if (rotated !== src) src.recycle()
        return rotated
    }
}

// ---------------- EXIF 方向 ----------------
// 项目没有引入 androidx.exifinterface（离线依赖不可用），这里只解析 JPEG 的
// APP1 → TIFF → IFD0 → 0x0112，够用且不增加依赖。

/**
 * 从 JPEG 流里读 EXIF 方向（1–8）；不是 JPEG、没有 EXIF 或解析失败都返回 1（正常方向）。
 *
 * 只读前 [EXIF_READ_LIMIT] 字节：EXIF 段总在文件头部，足够覆盖。
 */
internal fun readExifOrientation(input: InputStream): Int {
    val data = ByteArray(EXIF_READ_LIMIT)
    var length = 0
    while (length < data.size) {
        val n = input.read(data, length, data.size - length)
        if (n <= 0) break
        length += n
    }
    return readExifOrientation(data, length)
}

/** [readExifOrientation] 的纯字节版本，便于单测。 */
internal fun readExifOrientation(data: ByteArray, length: Int): Int {
    if (length < 4) return 1
    // SOI
    if (u8(data, 0) != 0xFF || u8(data, 1) != 0xD8) return 1

    var i = 2
    while (i + 4 <= length) {
        if (u8(data, i) != 0xFF) {
            i++
            continue
        }
        val marker = u8(data, i + 1)
        // 无长度的标记：TEM、RSTn、SOI
        if (marker == 0x01 || marker in 0xD0..0xD8) {
            i += 2
            continue
        }
        // SOS 之后是压缩数据，不再有元数据段；EOI 结束
        if (marker == 0xDA || marker == 0xD9) break

        val segmentLength = (u8(data, i + 2) shl 8) or u8(data, i + 3)
        if (segmentLength < 2 || i + 2 + segmentLength > length) break

        if (marker == 0xE1 && segmentLength >= 8 && isExifHeader(data, i + 4, length)) {
            return parseTiffOrientation(data, i + 10, i + 2 + segmentLength)
        }
        i += 2 + segmentLength
    }
    return 1
}

private fun u8(data: ByteArray, index: Int): Int =
    if (index in data.indices) data[index].toInt() and 0xFF else 0

private fun isExifHeader(data: ByteArray, start: Int, length: Int): Boolean {
    if (start + 6 > length) return false
    return u8(data, start) == 'E'.code &&
        u8(data, start + 1) == 'x'.code &&
        u8(data, start + 2) == 'i'.code &&
        u8(data, start + 3) == 'f'.code &&
        u8(data, start + 4) == 0 &&
        u8(data, start + 5) == 0
}

/**
 * 解析 TIFF 头与 IFD0 中的 Orientation 标签。
 *
 * [start] 指向 "II"/"MM"，[end] 是 APP1 段结束位置（所有偏移都要落在段内，
 * 损坏文件里出现的越界偏移直接放弃）。
 */
private fun parseTiffOrientation(data: ByteArray, start: Int, end: Int): Int {
    if (start + 8 > end) return 1

    val littleEndian = u8(data, start) == 'I'.code && u8(data, start + 1) == 'I'.code
    val bigEndian = u8(data, start) == 'M'.code && u8(data, start + 1) == 'M'.code
    if (!littleEndian && !bigEndian) return 1

    fun u16(offset: Int): Int =
        if (littleEndian) {
            u8(data, offset) or (u8(data, offset + 1) shl 8)
        } else {
            (u8(data, offset) shl 8) or u8(data, offset + 1)
        }

    fun u32(offset: Int): Long =
        if (littleEndian) {
            u8(data, offset).toLong() or
                (u8(data, offset + 1).toLong() shl 8) or
                (u8(data, offset + 2).toLong() shl 16) or
                (u8(data, offset + 3).toLong() shl 24)
        } else {
            (u8(data, offset).toLong() shl 24) or
                (u8(data, offset + 1).toLong() shl 16) or
                (u8(data, offset + 2).toLong() shl 8) or
                u8(data, offset + 3).toLong()
        }

    if (u16(start + 2) != 0x2A) return 1

    val ifdOffset = start + u32(start + 4)
    // 损坏文件的偏移可能落在段外甚至溢出成负数，先挡掉再转 Int
    if (ifdOffset < start || ifdOffset > end - 2) return 1

    val ifd = ifdOffset.toInt()
    val count = u16(ifd)
    for (index in 0 until count) {
        val entry = ifdOffset.toInt() + 2 + index * 12
        if (entry + 12 > end) break
        if (u16(entry) == 0x0112) {
            // 类型 SHORT（3）、数量 1，值直接存在 4 字节值区的头 2 字节
            val value = u16(entry + 8)
            return if (value in 1..8) value else 1
        }
    }
    return 1
}
