package com.jianji.app.ui.me

import org.junit.Assert.assertEquals
import org.junit.Test

/** [maskEmail] 的脱敏测试。 */
class AccountTextTest {

    @Test
    fun `常规邮箱保留前四位与完整域名`() {
        assertEquals("3063•••@qq.com", maskEmail("3063xxxx@qq.com"))
        assertEquals("abcd•••@gmail.com", maskEmail("abcdefg@gmail.com"))
    }

    @Test
    fun `短本地部分原样保留`() {
        assertEquals("ab•••@qq.com", maskEmail("ab@qq.com"))
        assertEquals("abcd•••@qq.com", maskEmail("abcd@qq.com"))
    }

    @Test
    fun `非法输入原样返回`() {
        assertEquals("不是邮箱", maskEmail("不是邮箱"))
        assertEquals("@qq.com", maskEmail("@qq.com"))
        assertEquals("", maskEmail(""))
    }
}