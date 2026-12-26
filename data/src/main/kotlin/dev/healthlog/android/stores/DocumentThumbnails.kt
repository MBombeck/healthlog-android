package dev.healthlog.android.stores

import android.graphics.Bitmap
import android.util.LruCache
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.thumbnail
import dev.healthlog.android.services.AvatarImageProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The preview pictures of the documents on the screen, in memory only: the
 * server marks them `no-store`, and they show health records. They belong to one
 * record of one account. The store wipes them with everything else on a sign-out
 * and on a change of the record, and a picture still on its way then is dropped.
 */
class DocumentThumbnails {
    private val cache = LruCache<String, Bitmap>(countLimit)

    /** Moves with every wipe. A load remembers it and may keep its picture only while it still holds. */
    var epoch = 0
        private set

    fun image(id: String): Bitmap? = cache.get(id)

    /** Keeps [image] unless the pictures were wiped since [epoch], and says whether it did. */
    fun keep(image: Bitmap, id: String, epoch: Int): Boolean {
        if (epoch != this.epoch) return false
        cache.put(id, image)
        return true
    }

    fun wipe() {
        epoch += 1
        cache.evictAll()
    }

    companion object {
        /** The long side in pixels: a page in the column of the symbols at its largest on a dense screen. */
        const val maxPixelSize = 256
        private const val countLimit = 300
    }
}

/**
 * The preview picture of [for], from memory or from the server. Null where there
 * is none, so the row keeps its symbol. A failure is not remembered: the row asks
 * again when it comes on the screen the next time.
 */
suspend fun DocumentsStore.thumbnail(`for`: InboundDocument): Bitmap? {
    if (!`for`.hasThumbnail) return null
    thumbnails.image(`for`.id)?.let { return it }
    val lease = captureAuthenticatedSessionLease() ?: return null
    val epoch = thumbnails.epoch
    val image = try {
        val data = repository.thumbnail(id = `for`.id)
        withContext(Dispatchers.Default) { AvatarImageProcessor.decode(data, maxDimension = DocumentThumbnails.maxPixelSize) }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }
    if (image == null || !lease.isCurrent()) return null
    return image.takeIf { thumbnails.keep(it, id = `for`.id, epoch = epoch) }
}
