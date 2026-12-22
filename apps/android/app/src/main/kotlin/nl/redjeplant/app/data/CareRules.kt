package nl.redjeplant.app.data

import android.content.Context
import nl.redjeplant.core.care.CareEngine
import nl.redjeplant.core.care.Rule

/** The shared care rules (assets/care-rules/, copied from shared/care-rules/rules/ at build time). */
class CareRules(context: Context) {
    val all: List<Rule> by lazy {
        context.assets.list("care-rules").orEmpty().sorted().flatMap { name ->
            CareEngine.parseRules(context.assets.open("care-rules/$name").use { it.readBytes().decodeToString() })
        }.also { check(it.isNotEmpty()) { "no care rules in the app" } }
    }
}
