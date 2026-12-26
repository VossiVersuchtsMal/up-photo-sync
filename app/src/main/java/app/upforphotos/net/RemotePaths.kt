package app.upforphotos.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object RemotePaths {
    /** Characters that PhotoPrism neither indexes nor imports, plus separators and control characters. */
    private val unsafe = Regex("[|\"?*%<>{}:~$\\\\/\\u0000-\\u001f]")

    /** Makes one path segment safe. Leading ".", "@" and "_" can mark a file as hidden for PhotoPrism. */
    fun segment(name: String): String {
        val clean = name.replace(unsafe, "_").trim().trimEnd('.')
        val hidden = clean.startsWith(".") || clean.startsWith("@") || clean.startsWith("_")
        return (if (hidden) "x$clean" else clean).ifEmpty { "x" }
    }

    fun folder(path: String): List<String> = path.split('/').filter { it.isNotBlank() }.map(::segment)

    /** IMG.jpg + 1a2b3c4d -> IMG_1a2b3c4d.jpg */
    fun withSuffix(name: String, suffix: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) "${name}_$suffix" else "${name.substring(0, dot)}_$suffix${name.substring(dot)}"
    }

    /** Accepts what people paste: bare hosts, the web address of the library, or the WebDAV address. */
    fun parseServer(input: String): HttpUrl? {
        val text = input.trim()
        if (text.isEmpty()) return null
        val host = text.substringBefore('/').substringAfterLast('@').substringBefore(':')
        val withScheme = if (text.contains("://")) text else (if (isPrivate(host)) "http://" else "https://") + text
        val url = withScheme.toHttpUrlOrNull() ?: return null
        val base = url.pathSegments.filter { it.isNotEmpty() }
            .takeWhile { it != "library" && it != "originals" && it != "import" }
        return url.newBuilder().username("").password("").query(null).fragment(null)
            .encodedPath("/").apply { base.forEach { addPathSegment(it) } }.build()
    }

    /** PhotoPrism shows its WebDAV address as http://name@host/originals/. */
    fun userIn(input: String): String? =
        Regex("^[a-z]+://([^/@:]+)(:[^/@]*)?@", RegexOption.IGNORE_CASE).find(input.trim())?.groupValues?.get(1)

    /** True for addresses in the home network, where plain HTTP is common. */
    fun isPrivate(host: String): Boolean {
        if (!host.contains('.') && !host.contains(':')) return true
        if (listOf(".local", ".lan", ".home.arpa", ".fritz.box").any(host::endsWith)) return true
        val p = host.split('.').map { it.toIntOrNull() ?: return false }
        if (p.size != 4) return false
        return p[0] == 10 || p[0] == 127 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31
    }
}
