package io.github.seeramsujay.errands.core

import java.net.URI

/**
 * Unencrypted (http/ws) connections are only allowed to hosts on the local
 * network. Android's network security config can't express IP ranges like
 * 192.168.0.0/16, so the platform allows cleartext and this check enforces
 * the actual rule before any connection (and the HA token) goes out.
 */
object UrlPolicy {
    private val localSuffixes = listOf(".local", ".lan", ".home", ".home.arpa", ".internal", ".localdomain")

    fun isLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().trim('[', ']').lowercase().trimEnd('.')
        if (host.isEmpty()) return false
        if (host == "localhost" || localSuffixes.any { host.endsWith(it) }) return true
        if (':' in host) return isLocalIpv6(host)
        val parts = host.split('.')
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            val (a, b) = parts.map { it.toInt() }
            return a == 10 || a == 127 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 169 && b == 254) ||
                (a == 100 && b in 64..127) // CGNAT / Tailscale
        }
        // Single-label names ("homeassistant") only resolve on the LAN.
        return '.' !in host
    }

    private fun isLocalIpv6(h: String) =
        h == "::1" || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")

    /** Null if [url] may be used; otherwise a message for the user. */
    fun cleartextProblem(url: String): String? {
        val u = runCatching { URI(if ("://" in url) url.trim() else "http://${url.trim()}") }.getOrNull()
            ?: return "That address doesn't look right."
        val host = u.host ?: return "That address has no host name."
        val secure = u.scheme == "https" || u.scheme == "wss"
        return if (secure || isLocalHost(host)) null
        else "$host isn't on your home network, so use https:// — otherwise your data travels unencrypted."
    }
}
