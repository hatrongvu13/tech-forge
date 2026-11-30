package com.htv.techforge.api

import java.io.IOException
import java.io.InterruptedIOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Phản hồi thô: mã HTTP và thân dạng chuỗi. */
data class RawResponse(val status: Int, val body: String)

/**
 * Lớp mạng tối thiểu. Tách ra để kiểm hành vi (làm mới token, ánh xạ lỗi) bằng mạng giả, không cần máy thật.
 * Cài đặt thật dùng OkHttp. Ném [java.io.IOException] khi không có phản hồi,
 * [java.io.InterruptedIOException] khi quá hạn.
 */
interface Transport {
    suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): RawResponse
}

class OkHttpTransport(private val client: OkHttpClient) : Transport {

    override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): RawResponse {
        val request = Request.Builder()
            .url(url)
            .headers(headers.toHeaders())
            .method(method, body?.toRequestBody(JSON) ?: if (method == "POST") "".toRequestBody() else null)
            .build()
        return client.newCall(request).await().use { RawResponse(it.code, it.body.string()) }
    }

    /** Chờ phản hồi và hủy cuộc gọi khi coroutine bị hủy. */
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) = continuation.resume(response)

            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) continuation.resumeWithException(e)
            }
        })
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

/** Lỗi do quá hạn (OkHttp ném InterruptedIOException khi hết callTimeout) hay không. */
internal fun IOException.isTimeout(): Boolean = this is InterruptedIOException
