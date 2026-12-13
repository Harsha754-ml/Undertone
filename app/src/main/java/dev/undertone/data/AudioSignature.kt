package dev.undertone.data

internal fun audioContainer(header: ByteArray, count: Int): String? {
    if (count < 12) return null
    fun has(index: Int, signature: String) = signature.indices.all {
        index + it < count && header[index + it] == signature[it].code.toByte()
    }
    val first = header[0].toInt() and 255
    val second = header[1].toInt() and 255
    return when {
        (has(0, "RIFF") || has(0, "RF64")) && has(8, "WAVE") -> "audio/wav"
        has(0, "fLaC") -> "audio/flac"
        has(0, "OggS") -> "audio/ogg"
        header.copyOfRange(0, 4).contentEquals(byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte())) -> "audio/webm"
        has(4, "ftyp") -> "audio/mp4"
        has(0, "ID3") || (first == 255 && second and 224 == 224 && second and 6 != 0) -> "audio/mpeg"
        first == 255 && second and 246 == 240 -> "audio/aac"
        else -> null
    }
}
