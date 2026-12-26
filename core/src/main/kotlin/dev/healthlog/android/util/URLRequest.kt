package dev.healthlog.android.util

/**
 * The part of `URLRequest` the app sets. The rules about headers stay in
 * `:core` and testable; `:data` turns the finished request into one of OkHttp.
 */
class URLRequest(var url: URL) {
    var httpMethod: String = "GET"
    var httpBody: ByteArray? = null

    /** Seconds; null leaves it to the session. */
    var timeoutInterval: Double? = null

    /** `.reloadIgnoringLocalAndRemoteCacheData`: asks the server even when an answer is stored. */
    var ignoresCache: Boolean = false

    /** Not sent again on another connection when the first one broke after it was sent. */
    var isOneShot: Boolean = false

    private val fields = sortedMapOf<String, String>(String.CASE_INSENSITIVE_ORDER)

    val allHTTPHeaderFields: Map<String, String>
        get() = fields.toMap()

    /** The name counts without case. Null removes the field. */
    fun setValue(value: String?, forHTTPHeaderField: String) {
        fields.remove(forHTTPHeaderField)
        if (value != null) fields[forHTTPHeaderField] = value
    }

    fun value(forHTTPHeaderField: String): String? = fields[forHTTPHeaderField]

    fun copy(): URLRequest = URLRequest(url).also { copy ->
        copy.httpMethod = httpMethod
        copy.httpBody = httpBody
        copy.timeoutInterval = timeoutInterval
        copy.ignoresCache = ignoresCache
        copy.isOneShot = isOneShot
        copy.fields.putAll(fields)
    }
}

/** What the client reads of an answer besides its body. */
class HTTPURLResponse(val url: URL?, val statusCode: Int, private val headers: List<Pair<String, String>> = emptyList()) {
    fun value(forHTTPHeaderField: String): String? =
        headers.filter { it.first.equals(forHTTPHeaderField, ignoreCase = true) }.map { it.second }.takeIf { it.isNotEmpty() }?.joinToString(", ")
}
