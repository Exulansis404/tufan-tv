package live.tufan.app.net

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

object Urls {
    private const val ALLOWED = "-._~:/?#@!$&'()*+,;=%"

    /**
     * Makes a URL safe for HTTP clients: encodes spaces and any non-ASCII or
     * otherwise illegal characters, but leaves existing %XX escapes untouched.
     */
    fun safe(url: String): String {
        val s = url.trim()
        val sb = StringBuilder(s.length + 16)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '%' && i + 2 < s.length && isHex(s[i + 1]) && isHex(s[i + 2]) -> sb.append(c)
                c == '%' -> sb.append("%25")
                c.code in 0x21..0x7E && (c.isLetterOrDigit() || ALLOWED.indexOf(c) >= 0) -> sb.append(c)
                else -> {
                    val bytes = c.toString().toByteArray(Charsets.UTF_8)
                    // handle surrogate pairs
                    if (Character.isHighSurrogate(c) && i + 1 < s.length) {
                        val pair = s.substring(i, i + 2).toByteArray(Charsets.UTF_8)
                        pair.forEach { b -> sb.append('%').append(String.format("%02X", b.toInt() and 0xFF)) }
                        i += 2
                        continue
                    }
                    bytes.forEach { b -> sb.append('%').append(String.format("%02X", b.toInt() and 0xFF)) }
                }
            }
            i++
        }
        return sb.toString()
    }

    private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    fun resolve(base: String, href: String): String = try {
        URI(safe(base)).resolve(safe(href)).toString()
    } catch (e: Exception) {
        if (href.startsWith("http")) href else base.trimEnd('/') + "/" + href.trimStart('/')
    }

    fun decode(s: String): String = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (e: Exception) {
        s
    }

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Last path segment, decoded, without trailing slash. */
    fun name(url: String): String {
        val p = url.substringBefore('?').trimEnd('/')
        return decode(p.substringAfterLast('/'))
    }

    fun parent(url: String): String {
        val p = url.substringBefore('?').trimEnd('/')
        return p.substringBeforeLast('/') + "/"
    }

    fun origin(url: String): String = try {
        val u = URI(safe(url))
        "${u.scheme}://${u.rawAuthority}"
    } catch (e: Exception) {
        url
    }
}
