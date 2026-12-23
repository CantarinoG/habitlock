package com.habitlock.app.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Shrinks photos to what the model needs: enough to judge, quick to upload. */
object Photos {
    private const val MAX_SIDE = 1024

    suspend fun read(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val factor = MAX_SIDE / maxOf(info.size.width, info.size.height).toFloat()
                if (factor < 1) decoder.setTargetSize((info.size.width * factor).toInt().coerceAtLeast(1), (info.size.height * factor).toInt().coerceAtLeast(1))
            }
            encode(bitmap)
        }.getOrNull()
    }

    suspend fun prepare(bitmap: Bitmap, rotation: Int): ByteArray = withContext(Dispatchers.Default) {
        val factor = (MAX_SIDE / maxOf(bitmap.width, bitmap.height).toFloat()).coerceAtMost(1f)
        val matrix = Matrix().apply { postScale(factor, factor); postRotate(rotation.toFloat()) }
        encode(Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true))
    }

    private fun encode(bitmap: Bitmap) = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}
