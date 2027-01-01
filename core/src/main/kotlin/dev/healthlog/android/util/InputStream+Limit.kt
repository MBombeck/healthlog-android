package dev.healthlog.android.util

import java.io.IOException
import java.io.InputStream
import okio.Buffer
import okio.ByteString
import okio.source

/** More than whoever asked for the file would take. */
class FileTooLarge(val limit: Long) : IOException("more than $limit bytes")

/**
 * A file somebody picked, read no further than its reader would take it. A
 * film chosen by mistake is larger than the memory of the app, and running out
 * of memory ends the app: no `catch` for a failed read holds it.
 */
fun InputStream.readWithin(limit: Long): ByteString {
    val bytes = Buffer()
    source().use { source ->
        while (source.read(bytes, 64L * 1024) >= 0) if (bytes.size > limit) throw FileTooLarge(limit)
    }
    return bytes.readByteString()
}
