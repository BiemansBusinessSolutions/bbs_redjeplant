package nl.redjeplant.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.redjeplant.core.check.CheckTexts
import nl.redjeplant.core.plantdb.Lang

/**
 * The words of the plant check: from the plant data when that was downloaded, otherwise from the app (assets/checks/, copied
 * from shared/i18n/checks.LANG.json at build time).
 */
class CheckTextStore(private val context: Context, private val plantDb: PlantDbStore) {
    suspend fun texts(lang: Lang): CheckTexts = withContext(Dispatchers.IO) {
        plantDb.downloadedCheckTexts(lang)?.let(::CheckTexts) ?: CheckTexts.parse(context.assets.open("checks/checks.${lang.name}.json").use { it.readBytes().decodeToString() })
    }
}
