package app.linesikeep.android

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

/** The Y plane of YUV_420_888 has pixel stride 1. Row padding varies by camera. */
internal fun nextcloudFrame(plane: ByteBuffer, width: Int, height: Int, stride: Int): PlanarYUVLuminanceSource {
    val size = minOf(width, height)
    val pixels = ByteArray(size * size)
    val start = plane.position() + (height - size) / 2 * stride + (width - size) / 2
    for (row in 0 until size) {
        plane.position(start + row * stride)
        plane.get(pixels, row * size, size)
    }
    return PlanarYUVLuminanceSource(pixels, size, size, 0, 0, size, size, false)
}

internal fun readNextcloudQr(frame: PlanarYUVLuminanceSource): String? = try {
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(frame)), mapOf(DecodeHintType.CHARACTER_SET to "UTF-8")).text
} catch (_: ReaderException) {
    // No readable QR in this frame. Keep scanning.
    null
}
