package com.mlcoach.offline.net

/** Memeriksa alamat backend yang diketik pengguna. */
object ServerAddress {

    /** @return alamat WebSocket yang siap dipakai, atau null bila tidak aman atau tidak sah. */
    fun normalize(input: String): String? {
        var text = input.trim().trimEnd('/')
        if (text.isEmpty() || text.endsWith(':')) return null
        text = when {
            text.startsWith("https://") -> "wss://" + text.removePrefix("https://")
            text.startsWith("http://") -> "ws://" + text.removePrefix("http://")
            "://" !in text -> (if (isLocal(host(text))) "ws://" else "wss://") + text
            else -> text
        }
        val secure = text.startsWith("wss://")
        if (!secure && !text.startsWith("ws://")) return null
        val rest = text.substringAfter("://")
        val host = host(rest)
        if (host.isEmpty() || !host.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        // Token dan gambar tidak boleh lewat internet tanpa enkripsi.
        if (!secure && !isLocal(host)) return null
        return if ('/' in rest) text else "$text/ws"
    }

    private fun host(rest: String) = rest.substringBefore('/').substringBefore(':')

    private fun isLocal(host: String): Boolean {
        if (host == "localhost") return true
        val parts = host.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        return parts[0] == 10 || parts[0] == 127 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && parts[1] in 16..31)
    }
}
