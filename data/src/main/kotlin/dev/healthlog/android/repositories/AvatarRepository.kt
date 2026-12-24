package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.queryItems
import dev.healthlog.android.util.url
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ByteArraySerializer

/** The picture of the account. It lies on the person's own server and nowhere else. */
class AvatarRepository(private val api: APIClientProtocol) {
    @Serializable
    data class UploadResult(val avatarUrl: String, val contentType: String? = null, val updatedAt: WireDate? = null)

    suspend fun upload(imageData: ByteArray, mimeType: String, fileName: String = "avatar.jpg"): UploadResult {
        val boundary = "HLAvatarBoundary-${UUID.randomUUID().toString().uppercase()}"
        return api.send(
            APIRequest<UploadResult>(
                HTTPMethod.post, "/api/user/avatar", body = multipartBody("file", fileName, mimeType, imageData, boundary),
                extraHeaders = mapOf("Content-Type" to "multipart/form-data; boundary=$boundary"),
            ),
        )
    }

    suspend fun delete() = api.sendVoid(APIRequest.delete<EmptyPayload>("/api/user/avatar"))

    /** Null when there is no picture, and for an address that leads to another host. */
    suspend fun fetchImageData(avatarURLPath: String): ByteArray? {
        val (path, query) = splitPathAndQuery(avatarURLPath) ?: return null
        return try {
            api.download(APIRequest(ByteArraySerializer(), HTTPMethod.get, path, query = query, extraHeaders = mapOf("Accept" to "image/*"))).first.takeIf { it.isNotEmpty() }
        } catch (error: HLError.Server) {
            if (error.status == 404) null else throw error
        }
    }

    companion object {
        internal fun splitPathAndQuery(raw: String): Pair<String, List<Pair<String, String>>>? {
            val comps = url(raw)?.takeIf { it.scheme == null && it.host == null } ?: return null
            val path = comps.path?.takeIf { it.startsWith("/") } ?: return null
            return path to comps.queryItems.map { (name, value) -> name to value.orEmpty() }
        }

        internal fun multipartBody(fieldName: String, fileName: String, mimeType: String, payload: ByteArray, boundary: String): ByteArray {
            val crlf = "\r\n"
            return ByteArrayOutputStream().apply {
                write("--$boundary$crlf".encodeToByteArray())
                write("Content-Disposition: form-data; name=\"$fieldName\"; filename=\"$fileName\"$crlf".encodeToByteArray())
                write("Content-Type: $mimeType$crlf$crlf".encodeToByteArray())
                write(payload)
                write("$crlf--$boundary--$crlf".encodeToByteArray())
            }.toByteArray()
        }
    }
}
