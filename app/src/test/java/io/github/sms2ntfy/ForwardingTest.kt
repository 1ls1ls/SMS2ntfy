package io.github.sms2ntfy

import io.github.sms2ntfy.data.Ntfy
import io.github.sms2ntfy.data.PublishResult
import io.github.sms2ntfy.data.Topics
import io.github.sms2ntfy.data.UNKNOWN_SLOT
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ForwardingTest {
    @Test fun validatesSingleTopicIds() {
        for (name in listOf("a", "Mixed_case-42", "x".repeat(64))) assertTrue(Topics.valid(name))
        for (name in listOf("", "x".repeat(65), "a b", "https://ntfy.sh/test", "a,b", "x?q", "file", "a/b")) {
            assertFalse(Topics.valid(name))
        }
    }

    @Test fun routesBySlotAndSkipsUnconfiguredSlots() {
        val topics = Topics("work", "personal")
        assertEquals("work", topics.forSlot(0))
        assertEquals("personal", topics.forSlot(1))
        assertNull(Topics("one").forSlot(1))
        assertNull(Topics("", "two").forSlot(0))
        assertNull(topics.forSlot(2))
    }

    @Test fun ambiguousRoutesMustAgree() {
        assertNull(Topics("one", "two").forSlot(UNKNOWN_SLOT))
        assertNull(Topics("one").forSlot(UNKNOWN_SLOT))
        assertNull(Topics().forSlot(UNKNOWN_SLOT))
        assertEquals("both", Topics("both", "both").forSlot(UNKNOWN_SLOT))
    }

    @Test fun splitsByUtf8BytesWithoutCorruptingCharacters() {
        val body = "a".repeat(4095) + "📩音".repeat(1500)
        val parts = Ntfy.parts(body)
        assertEquals(body, parts.joinToString(""))
        assertTrue(parts.all { it.toByteArray().size in 1..4096 })
        assertEquals(1, Ntfy.parts("a".repeat(4096)).size)
    }

    @Test fun publishesPlainTextToTheSelectedTopic() = runBlocking {
        lateinit var request: Request
        val client = OkHttpClient.Builder().addInterceptor {
            request = it.request()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("{}".toResponseBody()).build()
        }.build()
        val body = "From: Someone\n\nA+b & café 🔔"
        val result = Ntfy(client).publish(1, "topic-2", body)
        assertTrue(result.delivered)
        assertEquals("https://ntfy.sh/topic-2", request.url.toString())
        assertEquals("POST", request.method)
        assertEquals("SMS - SIM 2", request.header("Title"))
        assertEquals(body, Buffer().apply { request.body!!.writeTo(this) }.readUtf8())
    }

    @Test fun distinguishesTemporaryFailuresFromRejections() = runBlocking {
        val offline = OkHttpClient.Builder().addInterceptor { throw IOException() }.build()
        assertTrue(Ntfy(offline).publish(0, "test", "hello").retryable)
        for (code in listOf(408, 429, 500, 503)) assertTrue(PublishResult(code).retryable)
        for (code in listOf(301, 400, 401, 403, 413)) {
            assertFalse(PublishResult(code).retryable)
            assertFalse(PublishResult(code).delivered)
        }
    }
}
