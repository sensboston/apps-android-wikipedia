package org.wikipedia.translation

import android.util.Log
import java.util.Locale

/**
 * Translates table-of-contents titles in one go, independently of element.js (which only
 * translates headings once they are scrolled into view). Google is fast and handles any
 * language pair directly; LibreTranslate is the fallback, but pivots non-English sources
 * through English and can take tens of seconds on long articles.
 */
object SectionTitleTranslator {
    private const val MAX_TITLES_PER_REQUEST = 50
    private val google = GoogleTranslationProvider()

    suspend fun translate(titles: List<String>, sourceLang: String, targetLang: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for (batch in titles.distinct().chunked(MAX_TITLES_PER_REQUEST)) {
            val translated = try {
                translateWithGoogle(batch, sourceLang, targetLang)
            } catch (e: Exception) {
                Log.w("ElJs", "Google titles translation failed: ${e.message}")
                null
            } ?: try {
                LibreTranslateProvider.translateBatch(batch, sourceLang, targetLang)
            } catch (e: Exception) {
                Log.w("ElJs", "LibreTranslate titles translation failed: ${e.message}")
                emptyMap()
            }
            result.putAll(translated)
        }
        val locale = Locale.forLanguageTag(targetLang)
        return result.mapValues { (_, title) -> title.trim().replaceFirstChar { it.titlecase(locale) } }
    }

    private suspend fun translateWithGoogle(titles: List<String>, sourceLang: String, targetLang: String): Map<String, String>? {
        val lines = google.translate(titles.joinToString("\n"), sourceLang, targetLang, "").split("\n")
        if (lines.size != titles.size) return null
        return titles.zip(lines).filter { (_, translated) -> translated.isNotBlank() }.toMap()
    }
}
