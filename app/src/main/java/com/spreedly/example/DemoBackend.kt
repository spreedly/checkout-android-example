package com.spreedly.example

import com.spreedly.app.BuildConfig
import io.ktor.client.plugins.ResponseException

/** `demoBackendUrl` in app/build.gradle.kts is missing or has no scheme and host. */
class DemoBackendConfigurationException(message: String) : IllegalStateException(message)

/** Base URL of the demo merchant backend, from `demoBackendUrl` in app/build.gradle.kts. */
object DemoBackend {

    // URL schemes are case-insensitive, so HTTPS://host is as valid as https://host. The host is a
    // name, IPv4 address or bracketed IPv6 address with an optional numeric port. User info is
    // rejected rather than sent on every request, though the value is still compiled into
    // BuildConfig, so keep credentials out of demoBackendUrl.
    private val BASE_URL = Regex(
        """(?<scheme>https?)://(?<host>[A-Za-z0-9.-]+|\[[0-9A-Fa-f:.]+])(?::\d{1,5})?(?:/[^\s?#]*)?""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The configured base URL without a trailing slash.
     *
     * @throws DemoBackendConfigurationException when `demoBackendUrl` is missing, has no scheme
     *   and host, or uses plain http for anything but a local host in a debug build
     */
    fun baseUrl(): String = validate(BuildConfig.DEMO_BACKEND_URL)

    /**
     * Absolute URL for [path] under [baseUrl], or under the configured `demoBackendUrl` when
     * [baseUrl] is null. A path prefix in the base URL is kept, so every client resolves the
     * same endpoint.
     *
     * @throws DemoBackendConfigurationException when the base URL is missing, malformed or
     *   uses plain http where that is not allowed
     */
    fun url(path: String, baseUrl: String? = null): String {
        require(path.startsWith("/")) { "path must start with /" }
        return (baseUrl?.let { validate(it) } ?: baseUrl()) + path
    }

    /**
     * Payment-method tokens and auth parameters travel over this URL, so it must be https. Plain
     * http is accepted only for a local host (emulator, loopback, private network) and only when
     * [allowLocalCleartext] is true, which it is for debug builds; the OS still needs a cleartext
     * exception in the app's network security config before it sends any.
     */
    internal fun validate(raw: String, allowLocalCleartext: Boolean = BuildConfig.DEBUG): String {
        val url = raw.trim().trimEnd('/')
        val match = BASE_URL.matchEntire(url)
            ?: throw DemoBackendConfigurationException("Set demoBackendUrl (scheme and host) in app/build.gradle.kts")
        val cleartext = match.groups["scheme"]?.value.orEmpty().equals("http", ignoreCase = true)
        val host = match.groups["host"]?.value.orEmpty()
        if (cleartext && !(allowLocalCleartext && isLocalHost(host))) {
            throw DemoBackendConfigurationException(
                "Use https for demoBackendUrl; plain http is allowed only for a local host in debug builds",
            )
        }
        return url
    }

    private fun isLocalHost(host: String): Boolean {
        val name = host.lowercase()
        if (name == "localhost" || name.endsWith(".localhost") || name.endsWith(".local") || name == "[::1]") {
            return true
        }
        val octets = name.split('.')
        val numeric = octets.size == 4 &&
            octets.all { it.isNotEmpty() && it.length <= 3 && it.all(Char::isDigit) && it.toInt() <= 255 }
        if (!numeric) return false
        val first = octets[0].toInt()
        val second = octets[1].toInt()
        return first == 127 || first == 10 || (first == 192 && second == 168) || (first == 172 && second in 16..31)
    }
}

/**
 * The setup hint for a [DemoBackendConfigurationException] found in [this] or its [Throwable.cause]
 * chain, otherwise [fallback]. Some callers wrap the exception (`SpreedlyHelper` hands the Java
 * screens `Exception(it.message, it)`), so the chain is checked rather than only [this].
 */
fun Throwable.demoBackendConfigurationMessage(fallback: String): String {
    var current: Throwable? = this
    var steps = 0
    while (current != null && steps < MAX_CAUSE_CHAIN_DEPTH) {
        if (current is DemoBackendConfigurationException) return current.message ?: fallback
        val next = current.cause
        if (next === current) break
        current = next
        steps++
    }
    return fallback
}

/**
 * A failure text that is safe to show or log. Only two kinds of failure keep their own wording: a request the backend
 * rejected gives its status, and a [DemoBackendConfigurationException] gives its setup hint. Anything else gives
 * [fallback] and the class name of the innermost cause, never the message: an exception's text can quote what it
 * failed on, for example a decode error of the auth answer quotes the JSON input, which holds the nonce and the
 * signature. The cause chain is checked, because some callers copy the message into a wrapper (`SpreedlyHelper` hands
 * the Java screens `Exception(it.message, it)`).
 */
fun Throwable.safeFailureMessage(fallback: String): String {
    var current: Throwable? = this
    var innermost: Throwable = this
    var steps = 0
    while (current != null && steps < MAX_CAUSE_CHAIN_DEPTH) {
        if (current is ResponseException) return "Request failed with status ${current.response.status.value}"
        if (current is DemoBackendConfigurationException) return current.message ?: fallback
        innermost = current
        val next = current.cause
        if (next === current) break
        current = next
        steps++
    }
    return "$fallback (${innermost.javaClass.simpleName})"
}

private const val MAX_CAUSE_CHAIN_DEPTH = 10
