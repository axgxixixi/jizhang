package app.axg.test.ui

import app.axg.test.ui.components.parseTips
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 提示文本解析：后端的 `tips` 是「请依次点击：船 露 心 大」这样的字符串，
 * 弹窗把它解析成 4 个小方块。格式一旦漂移，这里先红。
 */
class CaptchaTipsTest {

    @Test
    fun `解析标准的四点提示`() {
        assertEquals(
            listOf("船", "露", "心", "大"),
            parseTips("请依次点击：船 露 心 大"),
        )
    }

    @Test
    fun `多余空白不影响解析`() {
        assertEquals(
            listOf("永", "和", "九", "天"),
            parseTips("请依次点击： 永  和 九 天 "),
        )
    }

    @Test
    fun `没有分隔符时退化为整串分词（防后端格式漂移时崩溃）`() {
        assertEquals(
            listOf("请依次点击", "船", "露"),
            parseTips("请依次点击 船 露"),
        )
    }
}