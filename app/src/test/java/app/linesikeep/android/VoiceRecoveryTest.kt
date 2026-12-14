package app.linesikeep.android

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class VoiceRecoveryTest {
    private fun frame(payload: Int, crc: Boolean = false): ByteArray {
        val header = if (crc) 9 else 7
        val size = header + payload
        return ByteArray(size) { 0x4f }.apply {
            this[0] = 0xff.toByte()
            this[1] = (if (crc) 0xf0 else 0xf1).toByte()
            this[2] = 0x50
            this[3] = (0x40 or (size shr 11)).toByte()
            this[4] = (size shr 3).toByte()
            this[5] = ((size and 7) shl 5).toByte()
            this[6] = 0
        }
    }

    @Test fun keepsOnlyCompletePlayableFramesAfterProcessDeath() {
        val first = frame(40)
        val second = frame(135, crc = true)
        val next = frame(100)
        for (partial in listOf(0, 3, 7, 45, next.size - 1)) {
            val result = ByteArrayOutputStream()
            val source = first + second + next.copyOf(partial)
            val byteCount = readCompleteAac(source.inputStream()) { data, _, end -> result.write(data, 0, end) }
            assertArrayEquals(first + second, result.toByteArray())
            assertEquals((first.size + second.size).toLong(), byteCount)
        }
    }

    @Test fun brokenOrAbsentFirstFrameDoesNotCreateAnAttachment() {
        listOf(ByteArray(0), frame(16).copyOf(7), ByteArray(100)).forEach { input ->
            assertEquals(0L, readCompleteAac(input.inputStream()) { _, _, _ -> fail("invalid frame") })
        }
    }
}
