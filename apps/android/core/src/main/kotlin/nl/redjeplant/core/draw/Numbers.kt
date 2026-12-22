package nl.redjeplant.core.draw

// Numbers as the TypeScript renderer prints them. StrictMath gives the same result on every device.

internal fun sin(a: Double) = StrictMath.sin(a)
internal fun cos(a: Double) = StrictMath.cos(a)
internal fun rad(degrees: Double) = degrees * Math.PI / 180

/** At most one decimal: keeps the markup short. Halves go up, also below zero. */
internal fun n(v: Number): String = decimals(v, 10)
internal fun n2(v: Number): String = decimals(v, 100)
internal fun n3(v: Number): String = decimals(v, 1000)

private fun decimals(v: Number, factor: Int): String {
    val rounded = Math.round(v.toDouble() * factor)
    val whole = Math.abs(rounded) / factor
    val rest = Math.abs(rounded) % factor
    if (rest == 0L) return if (rounded < 0) "-$whole" else "$whole"
    val digits = rest.toString().padStart(factor.toString().length - 1, '0').trimEnd('0')
    return "${if (rounded < 0) "-" else ""}$whole.$digits"
}

/** A number as it is, without ".0". */
internal fun raw(v: Number): String {
    val d = v.toDouble()
    return if (d == Math.rint(d)) d.toLong().toString() else d.toString()
}
