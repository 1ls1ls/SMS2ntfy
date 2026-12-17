package io.github.sms2ntfy.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class PublishResult(val code: Int?) {
    val delivered get() = code != null && code in 200..299
    val retryable get() = code == null || code == 408 || code == 429 || code in 500..599
    val error get() = code?.let { "HTTP $it" } ?: "Network error"
}

class Ntfy(private val client: Call.Factory = defaultClient) {
    suspend fun publish(slot: Int, topic: String, body: String): PublishResult {
        require(Topics.valid(topic))
        val request = Request.Builder()
            .url("https://ntfy.sh/$topic")
            .header("Title", "SMS - ${simLabel(slot)}")
            .post(body.toRequestBody("text/plain; charset=utf-8".toMediaType()))
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resume(PublishResult(null))
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { continuation.resume(PublishResult(it.code)) }
                }
            })
        }
    }

    companion object {
        private val defaultClient by lazy {
            OkHttpClient.Builder()
                .callTimeout(30, TimeUnit.SECONDS)
                .followRedirects(false)
                .build()
        }

        // Larger payloads become file attachments on ntfy. Split only at UTF-8 boundaries.
        fun parts(message: String): List<String> {
            val bytes = message.toByteArray()
            return buildList {
                var start = 0
                while (start < bytes.size) {
                    var end = minOf(start + 4096, bytes.size)
                    while (end < bytes.size && bytes[end].toInt() and 0xc0 == 0x80) end--
                    add(String(bytes, start, end - start, Charsets.UTF_8))
                    start = end
                }
            }
        }
    }
}
