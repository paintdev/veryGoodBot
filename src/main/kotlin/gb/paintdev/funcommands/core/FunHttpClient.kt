package gb.paintdev.funcommands.core

import net.dv8tion.jda.api.utils.data.DataArray
import net.dv8tion.jda.api.utils.data.DataObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal class FunApiException(
    val statusCode: Int,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

internal object FunHttpClient {
    private const val USER_AGENT = "veryGoodBot/1.5 (Discord Bot; https://github.com/paintdev/veryGoodBot)"
    private const val MAX_CACHE_ENTRIES = 256
    private const val MAX_TEXT_BYTES = 5 * 1024 * 1024 // 5 MB safety limit
    private const val MAX_IMAGE_BYTES = 10 * 1024 * 1024 // 10 MB safety limit

    val executor: ExecutorService = Executors.newThreadPerTaskExecutor(
        Thread.ofVirtual().name("fun-commands-worker-", 1).factory()
    )

    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(6))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    private data class CacheEntry(val body: String, val expiresAtNanos: Long)

    private val textCache = ConcurrentHashMap<String, CacheEntry>()

    fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)

    fun encodePathSegment(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20")

    fun <T> supplyAsync(block: () -> T): CompletableFuture<T> =
        CompletableFuture.supplyAsync({ block() }, executor)

    fun runAsync(block: () -> Unit): CompletableFuture<Void> =
        CompletableFuture.runAsync({ block() }, executor)

    fun getText(
        url: String,
        cacheTtlSeconds: Long = 0L,
        timeoutSeconds: Long = 10L,
        extraHeaders: Map<String, String> = emptyMap()
    ): String {
        val nowNanos = System.nanoTime()
        val cacheKey = if (extraHeaders.isEmpty()) {
            url
        } else {
            buildString {
                append(url)
                extraHeaders.entries.sortedBy { it.key }.forEach { (k, v) ->
                    append('\u0000').append(k).append('=').append(v)
                }
            }
        }
        if (cacheTtlSeconds > 0L) {
            textCache[cacheKey]?.let { cached ->
                if (cached.expiresAtNanos - nowNanos > 0L) return cached.body
                textCache.remove(cacheKey, cached)
            }
        }

        val uri = parseHttpUri(url)
        val requestBuilder = HttpRequest.newBuilder()
            .uri(uri)
            .timeout(Duration.ofSeconds(timeoutSeconds))
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/plain;q=0.9, */*;q=0.8")
            .GET()
        extraHeaders.forEach { (k, v) -> requestBuilder.setHeader(k, v) }

        val response = try {
            client.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw FunApiException(0, "Request interrupted", e)
        } catch (e: Exception) {
            throw FunApiException(0, "Network error reaching API: ${e.message ?: e.javaClass.simpleName}", e)
        }

        val bodyBytes = try {
            response.body().use { input ->
                if (response.statusCode() !in 200..299) {
                    throw FunApiException(
                        response.statusCode(),
                        "Upstream API returned HTTP ${response.statusCode()}"
                    )
                }
                readBoundedBytes(input, MAX_TEXT_BYTES, "API response exceeds maximum allowed size")
            }
        } catch (e: FunApiException) {
            throw e
        } catch (e: Exception) {
            throw FunApiException(0, "Error reading API response: ${e.message ?: e.javaClass.simpleName}", e)
        }

        val body = String(bodyBytes, StandardCharsets.UTF_8)
        if (cacheTtlSeconds > 0L && body.length <= 512_000) {
            val storeNowNanos = System.nanoTime()
            pruneCacheIfNeeded(storeNowNanos)
            textCache[cacheKey] = CacheEntry(body, storeNowNanos + TimeUnit.SECONDS.toNanos(cacheTtlSeconds))
        }
        return body
    }

    fun getJsonObject(
        url: String,
        cacheTtlSeconds: Long = 0L,
        timeoutSeconds: Long = 10L,
        extraHeaders: Map<String, String> = emptyMap()
    ): DataObject {
        val raw = getText(url, cacheTtlSeconds, timeoutSeconds, extraHeaders)
        return try {
            DataObject.fromJson(raw)
        } catch (e: Exception) {
            throw FunApiException(502, "Unexpected JSON object from upstream API", e)
        }
    }

    fun getJsonArray(
        url: String,
        cacheTtlSeconds: Long = 0L,
        timeoutSeconds: Long = 10L,
        extraHeaders: Map<String, String> = emptyMap()
    ): DataArray {
        val raw = getText(url, cacheTtlSeconds, timeoutSeconds, extraHeaders)
        return try {
            DataArray.fromJson(raw)
        } catch (e: Exception) {
            throw FunApiException(502, "Unexpected JSON array from upstream API", e)
        }
    }

    fun postJsonObject(
        url: String,
        jsonBody: String,
        timeoutSeconds: Long = 10L,
        extraHeaders: Map<String, String> = emptyMap()
    ): DataObject {
        val uri = parseHttpUri(url)
        val requestBuilder = HttpRequest.newBuilder()
            .uri(uri)
            .timeout(Duration.ofSeconds(timeoutSeconds))
            .header("User-Agent", USER_AGENT)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
        extraHeaders.forEach { (k, v) -> requestBuilder.setHeader(k, v) }

        val response = try {
            client.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw FunApiException(0, "Request interrupted", e)
        } catch (e: Exception) {
            throw FunApiException(0, "Network error reaching API: ${e.message ?: e.javaClass.simpleName}", e)
        }

        val bodyText = try {
            response.body().use { input ->
                if (response.statusCode() !in 200..299) {
                    throw FunApiException(
                        response.statusCode(),
                        "Upstream API returned HTTP ${response.statusCode()}"
                    )
                }
                String(
                    readBoundedBytes(input, MAX_TEXT_BYTES, "API response exceeds maximum allowed size"),
                    StandardCharsets.UTF_8
                )
            }
        } catch (e: FunApiException) {
            throw e
        } catch (e: Exception) {
            throw FunApiException(0, "Error reading API response: ${e.message ?: e.javaClass.simpleName}", e)
        }

        return try {
            DataObject.fromJson(bodyText)
        } catch (e: Exception) {
            throw FunApiException(502, "Unexpected JSON response from upstream API", e)
        }
    }

    fun getBytes(url: String, timeoutSeconds: Long = 10L): ByteArray {
        val uri = parseHttpUri(url)

        val request = HttpRequest.newBuilder()
            .uri(uri)
            .timeout(Duration.ofSeconds(timeoutSeconds))
            .header("User-Agent", USER_AGENT)
            .GET()
            .build()

        val response = try {
            client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw FunApiException(0, "Image download interrupted", e)
        } catch (e: Exception) {
            throw FunApiException(0, "Failed to download image: ${e.message ?: e.javaClass.simpleName}", e)
        }

        return try {
            response.body().use { input ->
                if (response.statusCode() !in 200..299) {
                    throw FunApiException(response.statusCode(), "Image fetch failed with HTTP ${response.statusCode()}")
                }
                readBoundedBytes(input, MAX_IMAGE_BYTES, "Image exceeds maximum allowed size")
            }
        } catch (e: FunApiException) {
            throw e
        } catch (e: Exception) {
            throw FunApiException(0, "Failed to read image data: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    private fun parseHttpUri(url: String): URI {
        val uri = try {
            URI.create(url)
        } catch (e: IllegalArgumentException) {
            throw FunApiException(400, "Invalid request URL", e)
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") {
            throw FunApiException(400, "Unsupported URL scheme")
        }
        if (uri.host.isNullOrBlank()) {
            throw FunApiException(400, "Invalid request URL: missing host")
        }
        return uri
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int, overflowMessage: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw FunApiException(413, overflowMessage)
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun pruneCacheIfNeeded(nowNanos: Long) {
        if (textCache.size < MAX_CACHE_ENTRIES) return
        textCache.entries.removeIf { it.value.expiresAtNanos - nowNanos <= 0L }
        if (textCache.size >= MAX_CACHE_ENTRIES) {
            val toRemove = textCache.size - (MAX_CACHE_ENTRIES / 2)
            textCache.keys.take(toRemove).forEach { textCache.remove(it) }
        }
    }
}
