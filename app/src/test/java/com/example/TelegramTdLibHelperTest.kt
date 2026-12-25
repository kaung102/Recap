package com.example

import com.example.data.remote.TelegramTdLibClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramTdLibHelperTest {

    @Test
    fun extractPrivateChannelAndPost_parsesValidPrivateLinks() {
        assertEquals(2094445460L to 4769L, TelegramTdLibClient.extractPrivateChannelAndPost("https://t.me/c/2094445460/4769"))
        assertEquals(1234567890L to 12L, TelegramTdLibClient.extractPrivateChannelAndPost("t.me/c/1234567890/12?single"))
        assertEquals(99887766L to 5L, TelegramTdLibClient.extractPrivateChannelAndPost("https://telegram.me/c/99887766/5"))
        assertNull(TelegramTdLibClient.extractPrivateChannelAndPost("https://t.me/public_channel/123"))
        assertNull(TelegramTdLibClient.extractPrivateChannelAndPost("https://t.me/+invitecode"))
    }

    @Test
    fun parseTdLibUri_roundTripsAndRejectsMalformed() {
        val ref = TelegramTdLibClient.parseTdLibUri("tdlib://-1002094445460/5000658944/42/12500000")
        assertNotNull(ref)
        ref!!
        assertEquals(-1002094445460L, ref.chatId)
        assertEquals(5000658944L, ref.msgId)
        assertEquals(42, ref.fileId)
        assertEquals(12500000L, ref.expectedSize)

        assertNull(TelegramTdLibClient.parseTdLibUri("https://t.me/c/123/456"))
        assertNull(TelegramTdLibClient.parseTdLibUri("tdlib://bad/1/2/3"))
        assertNull(TelegramTdLibClient.parseTdLibUri("tdlib://1/2"))
    }

    @Test
    fun validators_acceptValidAndRejectInvalidInputs() {
        assertTrue(TelegramTdLibClient.isValidApiHash("0123456789abcdef0123456789abcdef"))
        assertFalse(TelegramTdLibClient.isValidApiHash("short"))
        assertFalse(TelegramTdLibClient.isValidApiHash("zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"))

        assertTrue(TelegramTdLibClient.isValidPhoneE164("+959123456789"))
        assertTrue(TelegramTdLibClient.isValidPhoneE164("+95 9-123-456-789"))
        assertFalse(TelegramTdLibClient.isValidPhoneE164("09123456789"))
        assertFalse(TelegramTdLibClient.isValidPhoneE164("+123"))

        assertEquals(4769L shl 20, TelegramTdLibClient.tdlibMessageIdFromServerId(4769L))
    }
}
