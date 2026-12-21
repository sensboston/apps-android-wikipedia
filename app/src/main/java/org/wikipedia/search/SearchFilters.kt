package org.wikipedia.search

import androidx.annotation.StringRes
import kotlinx.serialization.Serializable
import org.wikipedia.R
import org.wikipedia.settings.Prefs

/**
 * Filters of the advanced search, similar to Special:Search on the website.
 * The text fields are turned into CirrusSearch operators, while the namespace and
 * the sort order are sent as API parameters.
 */
@Serializable
data class SearchFilters(
    // The words to search for; wordsMode says how they are searched.
    val words: String = "",
    val wordsMode: WordsMode = WordsMode.ALL,
    val excludeWords: String = "",
    val inTitle: String = "",
    val namespace: Namespace = Namespace.ARTICLES,
    val sort: Sort = Sort.RELEVANCE,
    // Set only by the Apply button of the advanced search sheet: the advanced search is on only then.
    val isApplied: Boolean = false
) {
    // Values of gsrnamespace; ALL lists the content and project namespaces explicitly.
    enum class Namespace(val apiValue: String, @StringRes val labelRes: Int) {
        ARTICLES("0", R.string.advanced_search_namespace_articles),
        CATEGORIES("14", R.string.advanced_search_namespace_categories),
        TEMPLATES("10", R.string.advanced_search_namespace_templates),
        FILES("6", R.string.advanced_search_namespace_files),
        PROJECT("4", R.string.advanced_search_namespace_project),
        HELP("12", R.string.advanced_search_namespace_help),
        ALL("0|4|6|10|12|14", R.string.advanced_search_namespace_all),
        // Articles together with their talk pages, like "Talk" on the web's search form.
        ARTICLES_AND_TALK("0|1", R.string.advanced_search_namespace_articles_talk)
    }

    // How the words field is searched: all words as typed (like the website), the exact phrase in quotes,
    // or any of the words.
    enum class WordsMode {
        ALL, EXACT, ANY
    }

    // Values of gsrsort; null keeps the default relevance order.
    enum class Sort(val apiValue: String?, @StringRes val labelRes: Int) {
        RELEVANCE(null, R.string.advanced_search_sort_relevance),
        LAST_EDIT("last_edit_desc", R.string.advanced_search_sort_last_edit),
        CREATED("create_timestamp_desc", R.string.advanced_search_sort_created)
    }

    val activeCount: Int
        get() = listOf(words, excludeWords, inTitle).count { it.isNotBlank() } +
                (if (namespace != Namespace.ARTICLES) 1 else 0) +
                (if (sort != Sort.RELEVANCE) 1 else 0)

    val isActive get() = isApplied

    // True when a word field is filled; the page type and sort order alone don't start a search.
    val hasWordFilters get() = listOf(words, excludeWords, inTitle).any { it.isNotBlank() }

    // Clears the word fields, but keeps the remembered words mode, page type and sort order.
    // The advanced search stays on only while the page type or the sort order is not the default.
    fun withoutWords() = SearchFilters(wordsMode = wordsMode, namespace = namespace, sort = sort,
        isApplied = isApplied && (namespace != Namespace.ARTICLES || sort != Sort.RELEVANCE))

    // True when the words field holds two words or more; only then the words mode matters.
    val hasSeveralWords get() = splitWords(words).size > 1

    // A single word is always searched as typed, without quotes. The chosen mode is kept for longer text.
    private val effectiveWordsMode get() = if (hasSeveralWords) wordsMode else WordsMode.ALL

    // Saves the words mode, the page type and the sort order for the next searches.
    fun remember() {
        Prefs.advancedSearchWordsMode = wordsMode.name
        Prefs.advancedSearchNamespace = namespace.name
        Prefs.advancedSearchSort = sort.name
    }

    // Builds the CirrusSearch query from the typed search term and the text filters.
    // The search bar shows the words while they are set, so the typed term is not added again then.
    // Only the exact phrase is sent in quotes.
    fun buildQuery(term: String?): String {
        val parts = mutableListOf<String>()
        if (words.isBlank()) {
            term?.trim()?.let { if (it.isNotEmpty()) parts.add(it) }
        }

        when (effectiveWordsMode) {
            WordsMode.ALL -> cleanPhrase(words).let { if (it.isNotEmpty()) parts.add(it) }
            WordsMode.EXACT -> cleanPhrase(words).let { if (it.isNotEmpty()) parts.add("\"$it\"") }
            WordsMode.ANY -> splitWords(words).let { list ->
                when {
                    list.size == 1 -> parts.add(list.first())
                    list.size > 1 -> parts.add(list.joinToString(" OR "))
                }
            }
        }

        splitWords(excludeWords).forEach { parts.add("-" + it.trimStart('-')) }

        splitWords(inTitle).forEach { parts.add("intitle:$it") }

        return parts.joinToString(" ")
    }

    companion object {
        private val WHITESPACE = Regex("\\s+")

        // The filters a new search starts with: no words, and the words mode, page type and sort order used last time.
        fun remembered(): SearchFilters {
            return SearchFilters(
                wordsMode = WordsMode.entries.firstOrNull { it.name == Prefs.advancedSearchWordsMode } ?: WordsMode.ALL,
                namespace = Namespace.entries.firstOrNull { it.name == Prefs.advancedSearchNamespace } ?: Namespace.ARTICLES,
                sort = Sort.entries.firstOrNull { it.name == Prefs.advancedSearchSort } ?: Sort.RELEVANCE
            )
        }

        private fun splitWords(text: String): List<String> {
            return text.replace("\"", " ").trim().split(WHITESPACE).filter { it.isNotEmpty() && it != "-" }
        }

        private fun cleanPhrase(text: String): String {
            return text.replace("\"", " ").trim().replace(WHITESPACE, " ")
        }
    }
}
