package dev.healthlog.android.util

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URISyntaxException

/** Swift's `URL`. `java.net.URL` would ask the network whether two addresses are equal. */
typealias URL = URI

/** `URL(string:)`: null instead of an exception. */
fun url(string: String): URL? = try {
    URI(string)
} catch (_: URISyntaxException) {
    null
}

private val authorityPattern = Regex("(?:[^@]*@)?(\\[[^]]*]|[^:]*)(?::(\\d*))?")

/** `host`. Also for names with an underscore, for which `java.net.URI` has none, and without the brackets of an IPv6 address. */
val URL.hostName: String?
    get() = rawAuthority?.let { authorityPattern.matchEntire(it)?.groupValues?.get(1) }?.removeSurrounding("[", "]")?.takeIf { it.isNotEmpty() }

/** `port`: null when the address names none. */
val URL.portNumber: Int?
    get() = rawAuthority?.let { authorityPattern.matchEntire(it)?.groupValues?.get(2) }?.toIntOrNull()

/** `absoluteString` */
val URL.absoluteString: String
    get() = toString()

fun URL.appendingPathComponent(component: String): URL = URI("${absoluteString.removeSuffix("/")}/${component.removePrefix("/")}")

/** `URLComponents.queryItems`. A plus sign stays a plus sign. */
val URL.queryItems: List<Pair<String, String?>>
    get() = rawQuery?.split('&').orEmpty().filter { it.isNotEmpty() }.map { item ->
        val name = item.substringBefore('=')
        percentDecode(name) to if ('=' in item) percentDecode(item.substringAfter('=')) else null
    }

/** The same address with this query instead of its own. */
fun URL.withQueryItems(items: List<Pair<String, String>>): URL {
    val query = items.joinToString("&") { (name, value) ->
        "${percentEncode(name, queryItemAllowed)}=${percentEncode(value, queryItemAllowed)}"
    }
    return URI("${absoluteString.substringBefore('?')}?$query")
}

private const val unreserved = "-._~"
private const val queryItemAllowed = "$unreserved!$'()*+,:@/?"

/** `CharacterSet.urlPathAllowed`, without letters and digits. */
const val urlPathAllowed = "$unreserved!$&'()*+,=:@/"

/** `addingPercentEncoding(withAllowedCharacters:)`. Letters and digits are always allowed. */
fun percentEncode(text: String, allowed: String): String = buildString {
    for (byte in text.encodeToByteArray()) {
        val char = (byte.toInt() and 0xFF).toChar()
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in allowed) {
            append(char)
        } else {
            append('%').append((byte.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
        }
    }
}

fun percentDecode(text: String): String {
    val bytes = ByteArrayOutputStream()
    var index = 0
    while (index < text.length) {
        val code = if (text[index] == '%' && index + 2 < text.length) text.substring(index + 1, index + 3).toIntOrNull(16) else null
        if (code != null) {
            bytes.write(code)
            index += 3
        } else {
            val end = text.offsetByCodePoints(index, 1)
            bytes.write(text.substring(index, end).encodeToByteArray())
            index = end
        }
    }
    return bytes.toByteArray().decodeToString()
}
