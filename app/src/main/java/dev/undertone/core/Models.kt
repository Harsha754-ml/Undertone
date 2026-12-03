package dev.undertone.core

import java.text.Normalizer
import java.util.Locale

data class Recording(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val year: String = "",
    val language: String = "",
    val durationMs: Long = 0,
    val artwork: String = "",
    val preview: String = "",
    val external: String = "",
    val isrc: String = "",
    val mbid: String = "",
    val evidence: String = ""
)

data class SourceResult(
    val recording: Recording,
    val provider: String,
    val resource: String = "",
    val preview: String = "",
    val external: String = "",
    val quality: String = "",
    val artwork: String = ""
)

data class Discovery(val original: Recording, val alternatives: List<Recording>)

private val latinMarks = Regex("(\\p{IsLatin})\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{N}\\p{M}]+")

internal fun normalized(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKD)
        .replace(latinMarks, "$1")
        .lowercase(Locale.ROOT)
        .replace(separators, " ")
        .trim()

internal fun sameRecording(original: Recording, candidate: Recording): Boolean {
    if (original.mbid.isNotBlank() && candidate.mbid.isNotBlank()) {
        return original.mbid.equals(candidate.mbid, true)
    }
    if (original.isrc.isNotBlank() && candidate.isrc.isNotBlank()) {
        return original.isrc.replace("-", "").equals(candidate.isrc.replace("-", ""), true)
    }
    val sameTitle = normalized(original.title).isNotEmpty() && normalized(original.title) == normalized(candidate.title)
    val sameArtist = normalized(original.artist).isNotEmpty() && normalized(original.artist) == normalized(candidate.artist)
    val sameAlbum = normalized(original.album).isNotEmpty() && normalized(original.album) == normalized(candidate.album)
    val sameDuration = original.durationMs > 0 && candidate.durationMs > 0 &&
        kotlin.math.abs(original.durationMs - candidate.durationMs) <= 2_000
    return sameTitle && sameArtist && sameAlbum && sameDuration
}

internal fun languageName(code: String): String = when (code.lowercase(Locale.ROOT)) {
    "tel", "te" -> "Telugu"
    "tam", "ta" -> "Tamil"
    "kan", "kn" -> "Kannada"
    "hin", "hi" -> "Hindi"
    "mal", "ml" -> "Malayalam"
    "eng", "en" -> "English"
    "zxx", "mis", "mul", "und", "" -> ""
    else -> code.takeIf { it.matches(Regex("[a-z]{2,3}")) }
        ?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) }
        ?.takeUnless { it.equals(code, true) }.orEmpty()
}

internal fun searchRank(query: String, vararg fields: String): Int {
    val phrase = normalized(query)
    if (phrase.isEmpty()) return 1
    val values = fields.map(::normalized)
    if (values.firstOrNull() == phrase) return 100
    if (values.any { it.startsWith(phrase) }) return 80
    if (values.any { phrase in it }) return 65
    val words = values.flatMap { it.split(' ') }.filter(String::isNotBlank)
    if (phrase.split(' ').all { token -> words.any { it.startsWith(token) } }) return 45
    if (phrase.split(' ').all { token -> words.any { oneEditAway(token, it) } }) return 25
    return 0
}

private fun oneEditAway(left: String, right: String): Boolean {
    if (left == right) return true
    if (minOf(left.length, right.length) < 4 || kotlin.math.abs(left.length - right.length) > 1) return false
    val short = if (left.length <= right.length) left else right
    val long = if (left.length <= right.length) right else left
    var offset = 0
    var edits = 0
    for (index in short.indices) {
        if (short[index] == long[index + offset]) continue
        if (++edits > 1) return false
        if (short.length != long.length) {
            offset = 1
            if (short[index] != long[index + offset]) return false
        }
    }
    return true
}
