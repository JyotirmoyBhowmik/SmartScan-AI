package com.example.core.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

object ImageUtils {

    /**
     * Compresses the bitmap to quality 85 and ensures the resulting size is ≤ 2MB.
     * Natively strips EXIF metadata through raw bitmap decoding and JPEG re-encoding.
     */
    fun compressImageToBytes(bitmap: Bitmap): ByteArray {
        var quality = 85
        var stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        var bytes = stream.toByteArray()
        
        // Loop to scale down or reduce quality if somehow still > 2MB
        var scaledBitmap = bitmap
        while (bytes.size > 2 * 1024 * 1024 && quality > 40) {
            stream = ByteArrayOutputStream()
            quality -= 10
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            bytes = stream.toByteArray()
        }
        
        // If still > 2MB, downscale the bitmap resolution itself
        while (bytes.size > 2 * 1024 * 1024) {
            val width = (scaledBitmap.width * 0.8).toInt()
            val height = (scaledBitmap.height * 0.8).toInt()
            if (width < 200 || height < 200) break
            
            scaledBitmap = Bitmap.createScaledBitmap(scaledBitmap, width, height, true)
            stream = ByteArrayOutputStream()
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            bytes = stream.toByteArray()
        }
        
        return bytes
    }

    /**
     * Saves a bitmap to local files directory and returns the absolute path.
     */
    fun saveBitmapToFile(context: Context, bitmap: Bitmap, name: String): String {
        val filesDir = context.getExternalFilesDir("documents") ?: context.filesDir
        if (!filesDir.exists()) {
            filesDir.mkdirs()
        }
        val file = File(filesDir, "$name.jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        return file.absolutePath
    }

    /**
     * Fixes bitmap rotation based on EXIF info before saving or processing.
     */
    fun fixBitmapRotation(filePath: String, bitmap: Bitmap): Bitmap {
        try {
            val exif = ExifInterface(filePath)
            val orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                else -> return bitmap
            }
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (e: Exception) {
            return bitmap
        }
    }
}
