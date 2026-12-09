package com.jianji.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * EXIF 方向解析的纯字节测试。
 *
 * 这里不依赖 Android 的 BitmapFactory：手工拼最小 JPEG（SOI + APP1 + TIFF + IFD0），
 * 覆盖大小端、无 EXIF、非 JPEG、截断文件几种情况。
 */
class AvatarStoreTest {

    @Test
    fun `读取大端 EXIF 方向 6`() {
        val jpeg = jpegWithExif(littleEndian = false, orientation = 6)
        assertEquals(6, readExifOrientation(jpeg, jpeg.size))
    }

    @Test
    fun `读取小端 EXIF 方向 8`() {
        val jpeg = jpegWithExif(littleEndian = true, orientation = 8)
        assertEquals(8, readExifOrientation(jpeg, jpeg.size))
    }

    @Test
    fun `方向值超出 1 到 8 时按正常方向处理`() {
        val jpeg = jpegWithExif(littleEndian = false, orientation = 9)
        assertEquals(1, readExifOrientation(jpeg, jpeg.size))
    }

    @Test
    fun `没有 EXIF 的 JPEG 返回 1`() {
        // SOI + SOS（之后是压缩数据，不再有元数据段）
        val jpeg = bytes(0xFF, 0xD8, 0xFF, 0xDA, 0x00, 0x02)
        assertEquals(1, readExifOrientation(jpeg, jpeg.size))
    }

    @Test
    fun `非 JPEG 返回 1`() {
        val png = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals(1, readExifOrientation(png, png.size))
    }

    @Test
    fun `截断的 EXIF 段不会越界`() {
        val jpeg = jpegWithExif(littleEndian = false, orientation = 6)
        // APP1 长度声明为 34，这里只给 20 字节：应直接放弃而不是读越界
        assertEquals(1, readExifOrientation(jpeg, 20))
    }

    // ---------------- 构造最小 JPEG ----------------

    private fun bytes(vararg values: Int): ByteArray =
        ByteArray(values.size) { values[it].toByte() }

    /**
     * 结构：FFD8 + FFE1(len) + "Exif\0\0" + TIFF(MM/II, IFD0 含 0x0112)。
     * IFD0 里只有一个条目，next IFD 偏移为 0。
     */
    private fun jpegWithExif(littleEndian: Boolean, orientation: Int): ByteArray {
        val tiff = if (littleEndian) {
            bytes(
                0x49, 0x49, // II
                0x2A, 0x00, // 42
                0x08, 0x00, 0x00, 0x00, // IFD0 偏移 = 8
                0x01, 0x00, // 条目数 = 1
                0x12, 0x01, // tag 0x0112（小端）
                0x03, 0x00, // 类型 SHORT
                0x01, 0x00, 0x00, 0x00, // 数量 1
                orientation, 0x00, 0x00, 0x00, // 值（SHORT 占前 2 字节）
                0x00, 0x00, 0x00, 0x00, // 下一个 IFD = 0
            )
        } else {
            bytes(
                0x4D, 0x4D, // MM
                0x00, 0x2A, // 42
                0x00, 0x00, 0x00, 0x08, // IFD0 偏移 = 8
                0x00, 0x01, // 条目数 = 1
                0x01, 0x12, // tag 0x0112（大端）
                0x00, 0x03, // 类型 SHORT
                0x00, 0x00, 0x00, 0x01, // 数量 1
                0x00, orientation, 0x00, 0x00, // 值（SHORT 占前 2 字节）
                0x00, 0x00, 0x00, 0x00, // 下一个 IFD = 0
            )
        }
        // APP1 的 length 字段包含它自己（2 字节），不含 marker
        val app1Length = 2 + 6 + tiff.size
        return bytes(0xFF, 0xD8, 0xFF, 0xE1, app1Length shr 8, app1Length and 0xFF) +
            bytes(0x45, 0x78, 0x69, 0x66, 0x00, 0x00) +
            tiff
    }
}
