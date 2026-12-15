package com.starport.defense.mr.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory cached asset bitmap loader shared by SpatialUI Compose panels.
 * Gracefully returns null if an optional asset is absent instead of crashing.
 */
object ArtRepository {
    private val imageCache = ConcurrentHashMap<String, ImageBitmap>()

    fun loadImageBitmap(context: Context, assetPath: String): ImageBitmap? {
        imageCache[assetPath]?.let { return it }
        return try {
            context.assets.open(assetPath).use { stream ->
                val bmp = BitmapFactory.decodeStream(stream) ?: return null
                bmp.asImageBitmap().also { imageCache[assetPath] = it }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeRawBitmap(context: Context, assetPath: String): Bitmap? = try {
        context.assets.open(assetPath).use { stream ->
            BitmapFactory.decodeStream(stream)
        }
    } catch (_: Throwable) {
        null
    }
}
