package com.atoncode.app.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import java.io.IOException
import java.util.concurrent.TimeUnit

data class HttpTextResponse(
    val code: Int,
    val body: String,
    val retryAfterHeader: String?,
    val isSuccessful: Boolean
)

data class SseFrame(
    val event: String?,
    val data: String
)

sealed interface StreamLineEvent {
    data class Sse(val frame: SseFrame) : StreamLineEvent
    data class Ndjson(val line: String) : StreamLineEvent
    data class Failure(val error: ProviderError) : StreamLineEvent
    data object Completed : StreamLineEvent
}

/**
 * Reusable coroutine-based OkHttp client supporting bounded JSON requests,
 * Server-Sent Events (SSE), and NDJSON streaming with clean cancellation.
 * Never logs Authorization or API key headers.
 */
class StreamingHttpClient(
    val okHttpClient: OkHttpClient = defaultClient()
) {
    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val MAX_ERROR_BODY_BYTES = 16 * 1024

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): Result<HttpTextResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = Request.Builder().url(url).get()
            headers.forEach { (k, v) -> builder.header(k, v) }
            executeBounded(builder.build())
        }
    }

    suspend fun postJson(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap()
    ): Result<HttpTextResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = Request.Builder()
                .url(url)
                .post(jsonBody.toRequestBody(JSON_MEDIA))
            headers.forEach { (k, v) -> builder.header(k, v) }
            executeBounded(builder.build())
        }
    }

    private fun executeBounded(request: Request): HttpTextResponse {
        okHttpClient.newCall(request).execute().use { response ->
            val retryAfter = response.header("Retry-After")
            val bodyStr = response.body?.string().orEmpty()
            return HttpTextResponse(
                code = response.code,
                body = bodyStr,
                retryAfterHeader = retryAfter,
                isSuccessful = response.isSuccessful
            )
        }
    }

    fun streamSse(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap()
    ): Flow<StreamLineEvent> = streamLines(url, jsonBody, headers, isNdjson = false)

    fun streamNdjson(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap()
    ): Flow<StreamLineEvent> = streamLines(url, jsonBody, headers, isNdjson = true)

    private fun streamLines(
        url: String,
        jsonBody: String,
        headers: Map<String, String>,
        isNdjson: Boolean
    ): Flow<StreamLineEvent> = callbackFlow {
        val builder = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(JSON_MEDIA))
            .header("Accept", if (isNdjson) "application/x-ndjson, application/json" else "text/event-stream")
            .header("Cache-Control", "no-cache")
        headers.forEach { (k, v) -> builder.header(k, v) }

        val call = okHttpClient.newCall(builder.build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!call.isCanceled()) {
                    trySend(StreamLineEvent.Failure(ProviderErrorClassifier.classifyThrowable(e)))
                }
                close()
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    if (!res.isSuccessful) {
                        val errBody = readSmallError(res)
                        val err = ProviderErrorClassifier.classifyHttpError(
                            httpCode = res.code,
                            bodyText = errBody,
                            retryAfterHeader = res.header("Retry-After")
                        )
                        trySend(StreamLineEvent.Failure(err))
                        close()
                        return
                    }

                    val source = res.body?.source()
                    if (source == null) {
                        trySend(StreamLineEvent.Failure(ProviderError(ProviderErrorType.ENDPOINT_ERROR, "Empty streaming response body.")))
                        close()
                        return
                    }

                    try {
                        if (isNdjson) {
                            readNdjson(source) { line ->
                                trySend(StreamLineEvent.Ndjson(line))
                            }
                        } else {
                            readSseFrames(source) { frame ->
                                trySend(StreamLineEvent.Sse(frame))
                            }
                        }
                        trySend(StreamLineEvent.Completed)
                    } catch (e: Exception) {
                        if (!call.isCanceled()) {
                            trySend(StreamLineEvent.Failure(ProviderErrorClassifier.classifyThrowable(e)))
                        }
                    } finally {
                        close()
                    }
                }
            }
        })

        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    private fun readSmallError(res: Response): String {
        return runCatching {
            val source = res.body?.source() ?: return ""
            source.request(MAX_ERROR_BODY_BYTES.toLong())
            val buffer = source.buffer
            val len = minOf(buffer.size, MAX_ERROR_BODY_BYTES.toLong())
            buffer.clone().readString(len, Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun readNdjson(source: BufferedSource, onLine: (String) -> Unit) {
        while (!source.exhausted()) {
            val line = source.readUtf8Line() ?: break
            val trimmed = line.trim()
            if (trimmed.isNotEmpty()) onLine(trimmed)
        }
    }

    private fun readSseFrames(source: BufferedSource, onFrame: (SseFrame) -> Unit) {
        var currentEvent: String? = null
        val dataLines = mutableListOf<String>()

        while (!source.exhausted()) {
            val line = source.readUtf8Line() ?: break
            if (line.isEmpty()) {
                if (dataLines.isNotEmpty()) {
                    onFrame(SseFrame(currentEvent, dataLines.joinToString("\n")))
                    dataLines.clear()
                }
                currentEvent = null
                continue
            }
            if (line.startsWith(":")) continue // SSE keep-alive comment
            when {
                line.startsWith("event:") -> currentEvent = line.removePrefix("event:").trim()
                line.startsWith("data:") -> dataLines.add(line.removePrefix("data:").trimStart())
            }
        }
        if (dataLines.isNotEmpty()) {
            onFrame(SseFrame(currentEvent, dataLines.joinToString("\n")))
        }
    }
}
