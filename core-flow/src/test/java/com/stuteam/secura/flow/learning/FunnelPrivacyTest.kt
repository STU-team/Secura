package com.stuteam.secura.flow.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FunnelPrivacyTest {

    @Test
    fun `safe ids kept normalized`() {
        assertEquals("wx_video_call", FunnelPrivacy.sanitizeId("WX_Video_Call"))
        assertEquals("hospital_register", FunnelPrivacy.sanitizeId("hospital_register"))
        assertEquals("s1", FunnelPrivacy.sanitizeId("s1"))
    }

    @Test
    fun `unsafe ids collapse to unknown`() {
        assertEquals("unknown", FunnelPrivacy.sanitizeId(null))
        assertEquals("unknown", FunnelPrivacy.sanitizeId(""))
        assertEquals("unknown", FunnelPrivacy.sanitizeId("  "))
        // 中文、空格、手机号、超长串都不得作为 ID 落库。
        assertEquals("unknown", FunnelPrivacy.sanitizeId("微信视频"))
        assertEquals("unknown", FunnelPrivacy.sanitizeId("13800138000"))
        assertEquals("unknown", FunnelPrivacy.sanitizeId("a".repeat(65)))
        assertEquals("unknown", FunnelPrivacy.sanitizeId("wx video"))
    }

    @Test
    fun `redacts mobile phone numbers`() {
        val out = FunnelPrivacy.redact("联系人手机 13800138000 请核对")
        assertTrue(out.contains("1**********"))
        assertFalse(out.contains("13800138000"))

        val spaced = FunnelPrivacy.redact("138 0013 8000")
        assertFalse(spaced.contains("13800138000"))
        assertTrue(spaced.contains("*"))
    }

    @Test
    fun `redacts id card bank card and verification code`() {
        val idCard = FunnelPrivacy.redact("身份证 11010119900307123X")
        assertFalse(idCard.contains("11010119900307123X"))

        val bank = FunnelPrivacy.redact("卡号 6222021234567890123")
        assertFalse(bank.contains("6222021234567890123"))

        val code = FunnelPrivacy.redact("验证码 483920 请勿泄露")
        assertFalse(code.contains("483920"))
        assertTrue(code.contains("******"))
    }

    @Test
    fun `redacts password assignments`() {
        val out = FunnelPrivacy.redact("密码：abc123456 已输入")
        assertFalse(out.contains("abc123456"))
        assertTrue(out.contains("密码"))
        assertTrue(out.contains("******"))

        val english = FunnelPrivacy.redact("password=secret99")
        assertFalse(english.contains("secret99"))
    }

    @Test
    fun `non sensitive text is unchanged`() {
        val text = "下一步点右上角的加号，再选视频通话"
        assertEquals(text, FunnelPrivacy.redact(text))
    }
}
