// The only place where requests to the Valetudo API are built and their responses validated. Address,
// sign-in, timeouts, retry and error mapping thus apply equally to all endpoints, including the map and its
// event stream.
// iOS counterpart: Main/ValetudoHTTP.swift.

package de.moritzclauss.kyklop.main

import java.io.EOFException
import java.net.SocketException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.coroutines.executeAsync

/** Builds, sends and validates HTTP requests to a Valetudo robot. */
object ValetudoHTTP {
    /** Timeout for ordinary requests. */
    val defaultTimeout: Duration = 15.seconds

    /**
     * Timeout for status requests. Valetudo answers immediately on the home network; a short limit reveals a
     * lost connection quickly instead of leaving stale state on screen.
     */
    val statusTimeout: Duration = 5.seconds

    /** Shared JSON settings. Missing values are omitted instead of being sent as null, as in Swift. */
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    /** Media type of all request bodies. */
    private val jsonMediaType = "application/json".toMediaType()

    /**
     * Shared client; variants with a different timeout share connections and threads. Only created on the
     * first request so that e.g. previews work without a network stack.
     */
    private val client: OkHttpClient by lazy { OkHttpClient.Builder().addNetworkInterceptor(RedirectGuard).build() }

    /** Builds the full URL from the configured address and an API path. */
    fun url(path: String, configuration: RobotConfiguration): HttpUrl {
        val trimmed = configuration.address.trim()
        val value = if (trimmed.contains("://")) trimmed else "http://$trimmed"
        // toHttpUrlOrNull only accepts http and https with a host.
        val base = value.toHttpUrlOrNull() ?: throw ValetudoConnectionError.InvalidAddress()
        // OkHttp replaces an empty last segment (trailing slash) when appending.
        return base.newBuilder().addPathSegments(path.trim('/')).build()
    }

    /**
     * Builds a request for [path] relative to the robot address; Basic authentication is added when
     * credentials are configured.
     */
    fun request(
        path: String,
        configuration: RobotConfiguration,
        method: String = "GET",
        body: String? = null,
    ): Request {
        val builder = Request.Builder()
            .url(url(path, configuration))
            .header("Accept", "application/json")
            .method(method, body?.toRequestBody(jsonMediaType))
        if (configuration.username.isNotEmpty() || configuration.password.isNotEmpty()) {
            builder.header("Authorization", Credentials.basic(configuration.username, configuration.password, Charsets.UTF_8))
        }
        return builder.build()
    }

    /** Sends a GET request and decodes the JSON response. */
    suspend inline fun <reified T> get(
        path: String,
        configuration: RobotConfiguration,
        timeout: Duration = defaultTimeout,
    ): T {
        val text = send(request(path, configuration), timeout)
        return decode(text)
    }

    /** Decodes JSON; a malformed response becomes an invalid-response error. */
    inline fun <reified T> decode(text: String): T = try {
        json.decodeFromString<T>(text)
    } catch (error: IllegalArgumentException) {
        // SerializationException extends IllegalArgumentException.
        throw ValetudoConnectionError.InvalidResponse(error)
    }

    /** Sends [body] as JSON and ignores the response body. */
    suspend inline fun <reified Body> sendJSON(
        path: String,
        method: String,
        body: Body,
        configuration: RobotConfiguration,
        timeout: Duration = defaultTimeout,
    ) {
        send(request(path, configuration, method, json.encodeToString(body)), timeout)
    }

    /** Sends the request; a GET is retried once after a brief connection drop. */
    suspend fun send(request: Request, timeout: Duration = defaultTimeout): String = try {
        sendOnce(request, timeout)
    } catch (error: Exception) {
        if (request.method != "GET" || !error.isShortConnectionLoss) throw error
        kotlin.coroutines.coroutineContext.ensureActive()
        sendOnce(request, timeout)
    }

    /** Opens a continuous data stream, e.g. for server-sent events. The caller must close the response. */
    suspend fun stream(request: Request, timeout: Duration): Response {
        val response = client(timeout).newCall(request).executeAsync()
        try {
            validate(response)
        } catch (error: Exception) {
            response.close()
            throw error
        }
        return response
    }

    /** Sends the request once and returns the response body. */
    private suspend fun sendOnce(request: Request, timeout: Duration): String {
        client(timeout).newCall(request).executeAsync().use { response ->
            validate(response)
            return withContext(Dispatchers.IO) { response.body.string() }
        }
    }

    /** Client with the given timeout for connecting, reading and writing. */
    private fun client(timeout: Duration): OkHttpClient {
        // As with timeoutInterval in iOS, the limit bounds the wait for data, not the total duration.
        val duration = timeout.toJavaDuration()
        return client.newBuilder()
            .connectTimeout(duration)
            .readTimeout(duration)
            .writeTimeout(duration)
            .build()
    }

    /** Maps non-2xx status codes to connection errors; 401 and 403 mean authentication is required. */
    private fun validate(response: Response) {
        when (response.code) {
            in 200..299 -> return
            401, 403 -> throw ValetudoConnectionError.AuthenticationRequired()
            else -> throw ValetudoConnectionError.ServerError(response.code)
        }
    }

    /** Corresponds to `networkConnectionLost` and `cannotConnectToHost` in iOS. */
    private val Throwable.isShortConnectionLoss: Boolean
        get() = this is SocketException || cause is EOFException || this is EOFException
}

/**
 * Follows redirects only within the same host and never from HTTPS to HTTP. Otherwise a device at the robot's
 * address could direct the credentials to a foreign server. Valetudo itself does not redirect. A disallowed
 * redirect loses its target; OkHttp then does not follow it, and the response fails as a server error.
 */
internal object RedirectGuard : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isRedirect) return response
        val source = response.request.url
        val target = response.header("Location")?.let { source.resolve(it) }
        val allowed = target != null &&
            target.host.equals(source.host, ignoreCase = true) &&
            (target.scheme == source.scheme || target.scheme == "https")
        return if (allowed) response else response.newBuilder().removeHeader("Location").build()
    }
}
