package com.stuteam.secura.flow.script

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyLoaderTest {

    @Test
    fun `default wake reply is present`() {
        assertEquals("我在", ReplyLoader().wakeReply())
    }

    @Test
    fun `blank custom reply falls back to null`() {
        val loader = ReplyLoader(ReplyScript(wakeReply = "  "))
        assertNull(loader.wakeReply())
    }

    @Test
    fun `custom reply overrides default`() {
        val loader = ReplyLoader(ReplyScript(wakeReply = "来了"))
        assertEquals("来了", loader.wakeReply())
    }
}
