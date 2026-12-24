package nl.redjeplant.core.sync

import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Locale

/**
 * The plant code: twelve plant names that open a garden (shared/sync/SPEC.md §1). [names] is shared/sync/plants.txt.
 * A port of apps/web/src/lib/sync/code.ts.
 */
class PlantCode(names: String) {
    val plants: List<String> = names.trimEnd().lines()

    init {
        require(plants.size == 1 shl BITS)
    }

    sealed interface Reading {
        class Good(val entropy: ByteArray) : Reading
        /** Too few or too many names. */
        data class Count(val count: Int) : Reading
        /** Not in the list. */
        data class Unknown(val word: String) : Reading
        /** One name is another, or the order is. */
        data object Check : Reading
    }

    /** The twelve names of a code. */
    fun names(entropy: ByteArray): List<String> {
        require(entropy.size == BYTES)
        val bits = java.math.BigInteger(1, entropy + checksum(entropy))
        return List(LENGTH) { i -> plants[bits.shiftRight(BITS * (LENGTH - 1 - i)).toInt() and (plants.size - 1)] }
    }

    fun link(entropy: ByteArray): String = LINK + names(entropy).joinToString("-").lowercase(Locale.ROOT)

    /** The names in the list that start with what somebody typed so far. */
    fun suggest(typed: String): List<String> {
        val start = plain(typed.trim())
        return if (start.isEmpty()) emptyList() else plants.filter { it.startsWith(start, ignoreCase = true) }
    }

    /** The plant that a word means: four letters are enough, and more letters have to fit. */
    fun find(word: String): String? = plain(word).takeIf { it.length >= 4 }?.let { w -> plants.find { it.startsWith(w, ignoreCase = true) } }

    fun read(text: String): Reading {
        val numbers = words(text).map { word -> plants.indexOf(find(word) ?: return Reading.Unknown(word)) }
        if (numbers.size != LENGTH) return Reading.Count(numbers.size)
        val all = numbers.fold(java.math.BigInteger.ZERO) { bits, n -> bits.shiftLeft(BITS).or(java.math.BigInteger.valueOf(n.toLong())) }
        val bytes = ByteArray(BYTES + 1) { i -> all.shiftRight(8 * (BYTES - i)).toByte() }
        val entropy = bytes.copyOf(BYTES)
        return if (checksum(entropy) == bytes[BYTES]) Reading.Good(entropy) else Reading.Check
    }

    companion object {
        const val LENGTH = 12
        const val LINK = "https://redjeplant.nl/sync#"
        private const val BYTES = 14
        private const val BITS = 10
        private val MARKS = Regex("\\p{M}+")
        private val BETWEEN = Regex("[^\\p{L}]+")

        fun newEntropy(): ByteArray = ByteArray(BYTES).also(SecureRandom()::nextBytes)

        /** The words in what somebody typed or pasted: a list with numbers, one name per line, or the link. */
        fun words(text: String): List<String> = withoutMarks(text.substringAfter('#')).split(BETWEEN).filter { it.isNotEmpty() }

        private fun withoutMarks(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "")
        private fun plain(text: String) = withoutMarks(text).lowercase(Locale.ROOT)
        private fun checksum(entropy: ByteArray): Byte = MessageDigest.getInstance("SHA-256").digest(entropy)[0]
    }
}
