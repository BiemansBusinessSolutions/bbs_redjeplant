package nl.redjeplant.core.care

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * An evaluator for the JsonLogic subset that care rules may use (shared/care-rules/README.md, "Allowed
 * operators and exact semantics"). It mirrors json-logic-js for that subset. Values are null, Boolean,
 * Double, String or List<Any?>.
 */
object JsonLogic {
    class UnsupportedOperator(op: String) : IllegalArgumentException("JsonLogic operator \"$op\" is not supported")

    fun apply(logic: JsonElement, data: Map<String, Any?>): Any? = when (logic) {
        is JsonNull -> null
        is JsonPrimitive -> literal(logic)
        is JsonArray -> logic.map { apply(it, data) }
        is JsonObject -> operation(logic, data)
    }

    /** JavaScript truthiness: false, null, 0, NaN, "" and [] are falsy. */
    fun truthy(value: Any?): Boolean = when (value) {
        null -> false
        is Boolean -> value
        is Double -> value != 0.0 && !value.isNaN()
        is String -> value.isNotEmpty()
        is List<*> -> value.isNotEmpty()
        else -> true
    }

    private fun literal(p: JsonPrimitive): Any? = when {
        p.isString -> p.content
        p.booleanOrNull != null -> p.booleanOrNull
        else -> p.doubleOrNull ?: throw IllegalArgumentException("bad literal $p")
    }

    private fun operation(node: JsonObject, data: Map<String, Any?>): Any? {
        require(node.size == 1) { "a JsonLogic operation has exactly one key, got ${node.keys}" }
        val (op, raw) = node.entries.first()
        if (op == "var") {
            val name = (raw as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw IllegalArgumentException("\"var\" must name a fact as a plain string")
            return data[name]
        }
        // json-logic-js wraps a single non-array argument in an array.
        val args: List<JsonElement> = if (raw is JsonArray) raw else listOf(raw)
        return when (op) {
            "and" -> {
                var last: Any? = null
                for (arg in args) {
                    last = apply(arg, data)
                    if (!truthy(last)) return last
                }
                last
            }
            "or" -> {
                var last: Any? = null
                for (arg in args) {
                    last = apply(arg, data)
                    if (truthy(last)) return last
                }
                last
            }
            "!" -> !truthy(apply(args.first(), data))
            "===" -> strictEquals(apply(args[0], data), apply(args[1], data))
            "!==" -> !strictEquals(apply(args[0], data), apply(args[1], data))
            "<", "<=", ">", ">=" -> compare(op, apply(args[0], data), apply(args[1], data))
            "*" -> args.fold(1.0) { product, arg -> product * toNumber(apply(arg, data)) }
            "in" -> {
                val needle = apply(args[0], data)
                when (val haystack = apply(args[1], data)) {
                    is List<*> -> haystack.any { strictEquals(needle, it) }
                    is String -> haystack.contains(toJsString(needle))
                    else -> false
                }
            }
            else -> throw UnsupportedOperator(op)
        }
    }

    /** JavaScript ===: no coercion; numbers by value (NaN never equal); arrays by identity. */
    private fun strictEquals(a: Any?, b: Any?): Boolean = when {
        a is Double && b is Double -> a == b && !a.isNaN()
        a is List<*> || b is List<*> -> a === b
        else -> a == b
    }

    /** JavaScript relational comparison: two strings compare by UTF-16 code units, everything else as numbers. */
    private fun compare(op: String, a: Any?, b: Any?): Boolean {
        val c: Int = if (a is String && b is String) {
            a.compareTo(b)
        } else {
            val x = toNumber(a)
            val y = toNumber(b)
            if (x.isNaN() || y.isNaN()) return false
            x.compareTo(y)
        }
        return when (op) {
            "<" -> c < 0
            "<=" -> c <= 0
            ">" -> c > 0
            else -> c >= 0
        }
    }

    /** JavaScript ToNumber for the value kinds used here. */
    private fun toNumber(v: Any?): Double = when (v) {
        null -> 0.0
        is Boolean -> if (v) 1.0 else 0.0
        is Double -> v
        is String -> v.trim().let { if (it.isEmpty()) 0.0 else it.toDoubleOrNull() ?: Double.NaN }
        is List<*> -> if (v.isEmpty()) 0.0 else if (v.size == 1) toNumber(v[0]) else Double.NaN
        else -> Double.NaN
    }

    private fun toJsString(v: Any?): String = when (v) {
        null -> "null"
        is Double -> if (v == Math.rint(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
        is List<*> -> v.joinToString(",") { if (it == null) "" else toJsString(it) }
        else -> v.toString()
    }
}
