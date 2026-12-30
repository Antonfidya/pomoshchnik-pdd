package ru.p10.pdd.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

internal object EvidenceImages {
    const val MAX_BYTES = 20 * 1024 * 1024
    private const val PREVIEW_EDGE = 1024

    fun mime(header: ByteArray): String = when {
        header.startsWith(0xff, 0xd8, 0xff) -> "image/jpeg"
        header.startsWith(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) -> "image/png"
        header.startsWith("GIF87a") || header.startsWith("GIF89a") -> "image/gif"
        header.startsWith("RIFF") && header.startsWith("WEBP", offset = 8) &&
            (header.startsWith("VP8 ", offset = 12) || header.startsWith("VP8L", offset = 12) ||
                header.startsWith("VP8X", offset = 12)) -> "image/webp"
        else -> throw IllegalArgumentException("Формат фотографии не поддерживается")
    }

    fun validateDeclaredMime(declared: String?, actual: String) {
        val normalized = declared?.substringBefore(';')?.trim()?.lowercase()
        require(normalized.isNullOrEmpty() || normalized in setOf("image/*", "application/octet-stream", actual)) {
            "Тип файла не соответствует содержимому"
        }
    }

    fun decode(bytes: ByteArray): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                checkDimensions(info.size.width, info.size.height)
                val sample = sampleSize(info.size.width, info.size.height)
                if (sample > 1) decoder.setTargetSampleSize(sample)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        checkDimensions(options.outWidth, options.outHeight)
        options.inSampleSize = sampleSize(options.outWidth, options.outHeight)
        options.inJustDecodeBounds = false
        return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)) {
            "Фотография повреждена"
        }
    }

    fun preview(bytes: ByteArray): ByteArray {
        val bitmap = decode(bytes)
        try {
            return ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun checkDimensions(width: Int, height: Int) {
        require(width in 1..16000 && height in 1..16000 && width.toLong() * height <= 64_000_000L) {
            "Недопустимый размер изображения"
        }
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        while ((maxOf(width, height) + sample - 1) / sample > PREVIEW_EDGE) sample *= 2
        return sample
    }

    private fun ByteArray.startsWith(vararg signature: Int): Boolean =
        size >= signature.size && signature.indices.all { this[it].toInt() and 0xff == signature[it] }

    private fun ByteArray.startsWith(signature: String, offset: Int = 0): Boolean =
        size >= offset + signature.length && signature.indices.all { this[offset + it].toInt() == signature[it].code }
}

