package org.wikipedia.search

import androidx.annotation.StringRes
import kotlinx.serialization.Serializable
import org.wikipedia.R

/**
 * Filters of the advanced search, similar to Special:Search on the website.
 * The text fields are turned into CirrusSearch operators, while the namespace and
 * the sort order are sent as API parameters.
 */
@Serializable
data class SearchFilters(
    val exactPhrase: String = "",
    val excludeWords: String = "",
    val anyWords: String = "",
    val inTitle: String = "",
    val namespace: Namespace = Namespace.ARTICLES,
    val sort: Sort = Sort.RELEVANCE
) {
    // Values of gsrnamespace; ALL lists the content and project namespaces explicitly.
    enum class Namespace(val apiValue: String, @StringRes val labelRes: Int) {
        ARTICLES("0", R.string.advanced_search_namespace_articles),
        CATEGORIES("14", R.string.advanced_search_namespace_categories),
        TEMPLATES("10", R.string.advanced_search_namespace_templates),
        FILES("6", R.string.advanced_search_namespace_files),
        PROJECT("4", R.string.advanced_search_namespace_project),
        HELP("12", R.string.advanced_search_namespace_help),
        ALL("0|4|6|10|12|14", R.string.advanced_search_namespace_all)
    }

    // Values of gsrsort; null keeps the default relevance order.
    enum class Sort(val apiValue: String?, @StringRes val labelRes: Int) {
        RELEVANCE(null, R.string.advanced_search_sort_relevance),
        LAST_EDIT("last_edit_desc", R.string.advanced_search_sort_last_edit),
        CREATED("create_timestamp_desc", R.string.advanced_search_sort_created)
    }

    val activeCount: Int
        get() = listOf(exactPhrase, excludeWords, anyWords, inTitle).count { it.isNotBlank() } +
                (if (namespace != Namespace.ARTICLES) 1 else 0) +
                (if (sort != Sort.RELEVANCE) 1 else 0)

    val isActive get() = activeCount > 0

    // Builds the CirrusSearch query from the typed search term and the text filters.
    // The search bar shows the exact phrase while it is set, so the typed term is not added again then.
    fun buildQuery(term: String?): String {
        val parts = mutableListOf<String>()
        if (exactPhrase.isBlank()) {
            term?.trim()?.let { if (it.isNotEmpty()) parts.add(it) }
        }

        cleanPhrase(exactPhrase).let { if (it.isNotEmpty()) parts.add("\"$it\"") }

        words(anyWords).let { list ->
            when {
                list.size == 1 -> parts.add(list.first())
                list.size > 1 -> parts.add(list.joinToString(" OR "))
            }
        }

        words(excludeWords).forEach { parts.add("-" + it.trimStart('-')) }

        words(inTitle).forEach { parts.add("intitle:$it") }

        return parts.joinToString(" ")
    }

    companion object {
        private val WHITESPACE = Regex("\\s+")

        private fun words(text: String): List<String> {
            return text.replace("\"", " ").trim().split(WHITESPACE).filter { it.isNotEmpty() && it != "-" }
        }

        private fun cleanPhrase(text: String): String {
            return text.replace("\"", " ").trim().replace(WHITESPACE, " ")
        }
    }
}
