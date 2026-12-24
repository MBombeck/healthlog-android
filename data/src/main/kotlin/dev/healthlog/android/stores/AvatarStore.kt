package dev.healthlog.android.stores

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.repositories.AvatarRepository
import dev.healthlog.android.services.AvatarImageProcessor
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The picture of the account. Held in memory for one session, never written to the device. */
class AvatarStore(private val repo: AvatarRepository, private val refreshProfile: suspend () -> Unit) : LogoutClearable {
    var image: Bitmap? by mutableStateOf(null)
        private set
    var isUploading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    private var loadedKey: String? = null

    /** A profile that has not caught up names the old picture: the new one stays. */
    private var lastUploadedKey: String? = null

    suspend fun load(avatarURLPath: String?, force: Boolean = false) {
        if (avatarURLPath.isNullOrEmpty()) {
            forget()
            return
        }
        if (!force) {
            if (lastUploadedKey != null && avatarURLPath != lastUploadedKey) return
            if (avatarURLPath == loadedKey && image != null) return
        }
        try {
            image = repo.fetchImageData(avatarURLPath)?.let { data -> withContext(Dispatchers.Default) { AvatarImageProcessor.thumbnail(data) } }
            loadedKey = avatarURLPath
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            HLLog.cache.debug("Avatar fetch failed; using initials fallback")
        }
    }

    suspend fun upload(picked: Bitmap): Boolean {
        error = null
        val encoded = withContext(Dispatchers.Default) { AvatarImageProcessor.encode(picked) }
        if (encoded == null) {
            error = HLError.Unknown("Could not process the selected image.")
            return false
        }
        val (data, mime) = encoded
        return working {
            val result = repo.upload(data, mimeType = mime)
            withContext(Dispatchers.Default) { AvatarImageProcessor.thumbnail(data) }?.let {
                image = it
                loadedKey = result.avatarUrl
                lastUploadedKey = result.avatarUrl
            }
            refreshProfile()
        }
    }

    suspend fun remove(): Boolean {
        error = null
        return working {
            repo.delete()
            forget()
            refreshProfile()
        }
    }

    private suspend fun working(body: suspend () -> Unit): Boolean {
        isUploading = true
        var ok = false
        try {
            reporting({ error = it }) {
                body()
                ok = true
            }
        } finally {
            isUploading = false
        }
        return ok
    }

    private fun forget() {
        image = null
        loadedKey = null
        lastUploadedKey = null
    }

    override fun clearOnLogout() {
        forget()
        error = null
        isUploading = false
    }
}

// omitted: AvatarCache, cachedBytes, storeBytes, clearMemory, preWarm, clearAll: held the bytes of one picture for a second store of iOS; here there is one store, and it holds the picture
// inlined: makeImage, decodedImage, thumbnailCGImage, thumbnailMaxPixelSize, makeImageOffMain: AvatarImageProcessor.thumbnail
// omitted: screenScale, displayScale: a picture is drawn in pixels here
