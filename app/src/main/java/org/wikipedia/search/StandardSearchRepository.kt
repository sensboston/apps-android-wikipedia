package org.wikipedia.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.wikipedia.Constants
import org.wikipedia.WikipediaApp
import org.wikipedia.database.AppDatabase
import org.wikipedia.dataclient.ServiceFactory
import org.wikipedia.dataclient.WikiSite
import org.wikipedia.dataclient.mwapi.MwQueryResponse
import org.wikipedia.settings.Prefs
import org.wikipedia.util.StringUtil

class StandardSearchRepository : SearchRepository<StandardSearchResults> {
    override suspend fun search(
        searchTerm: String,
        languageCode: String,
        invokeSource: Constants.InvokeSource,
        continuation: Int?,
        batchSize: Int,
        isPrefixSearch: Boolean,
        countsPerLanguageCode: MutableList<Pair<String, Int>>
    ): StandardSearchResults {
        val wikiSite = WikiSite.forLanguageCode(languageCode)
        val resultList = mutableListOf<SearchResult>()
        var response: MwQueryResponse? = null
        var currentContinuation = continuation
        var lastXSearchIdPrefix: String? = null
        var lastXSearchIdFullText: String? = null
        var isFullTextLoaded = false

        if (isPrefixSearch) {
            if (searchTerm.length >= 2 && invokeSource != Constants.InvokeSource.PLACES) {
                withContext(Dispatchers.IO) {
                    listOf(async {
                        getSearchResultsFromTabs(wikiSite, searchTerm)
                    }, async {
                        AppDatabase.instance.historyEntryWithImageDao().findHistoryItem(wikiSite, searchTerm)
                    }, async {
                        AppDatabase.instance.readingListPageDao().findPageForSearchQueryInAnyList(wikiSite, searchTerm)
                    }).awaitAll().forEach {
                        resultList.addAll(it.results.take(1))
                    }
                }
            }
            if (Prefs.isSearchSnippetsEnabled) {
                // Run title (prefix) search and full-text search in parallel, so that
                // text snippets with the search term are shown while typing.
                val (prefixResponse, fullTextResponse) = withContext(Dispatchers.IO) {
                    val prefixDeferred = async { ServiceFactory.get(wikiSite).prefixSearchResponse(searchTerm, batchSize, 0) }
                    val fullTextDeferred = async { ServiceFactory.get(wikiSite).fullTextSearchResponse(searchTerm, batchSize, null) }
                    prefixDeferred.await() to fullTextDeferred.await()
                }
                lastXSearchIdPrefix = prefixResponse.headers()["x-search-id"]
                lastXSearchIdFullText = fullTextResponse.headers()["x-search-id"]
                response = fullTextResponse.body()
                currentContinuation = response?.continuation?.gsroffset
                val prefixResults = SearchResultsViewModel.buildList(prefixResponse.body(), invokeSource, wikiSite, SearchResult.SearchResultType.PREFIX)
                val fullTextResults = SearchResultsViewModel.buildList(response, invokeSource, wikiSite, SearchResult.SearchResultType.FULL_TEXT)
                val snippetsByTitle = fullTextResults.filter { !it.snippet.isNullOrBlank() }.associateBy { it.pageTitle.prefixedText }
                // Title matches keep opening the article top, but borrow the text snippet if there is one.
                resultList.addAll(prefixResults.map { result ->
                    val match = snippetsByTitle[result.pageTitle.prefixedText]
                    if (result.snippet.isNullOrBlank() && match != null) result.copy(snippet = match.snippet) else result
                })
                resultList.addAll(fullTextResults)
                isFullTextLoaded = true
            } else {
                val prefixResponse = ServiceFactory.get(wikiSite).prefixSearchResponse(searchTerm, batchSize, 0)
                lastXSearchIdPrefix = prefixResponse.headers()["x-search-id"]
                response = prefixResponse.body()
                currentContinuation = 0
            }
        }

        if (!isFullTextLoaded) {
            resultList.addAll(SearchResultsViewModel.buildList(response, invokeSource, wikiSite, SearchResult.SearchResultType.PREFIX))
        }

        if (!isFullTextLoaded && resultList.size < batchSize) {
            val fullTextResponse = ServiceFactory.get(wikiSite)
                .fullTextSearchResponse(searchTerm, batchSize, currentContinuation)
            lastXSearchIdFullText = fullTextResponse.headers()["x-search-id"]
            response = fullTextResponse.body()
            currentContinuation = response?.continuation?.gsroffset
            resultList.addAll(SearchResultsViewModel.buildList(response, invokeSource, wikiSite, SearchResult.SearchResultType.FULL_TEXT))
        }

        if (resultList.isEmpty() && response?.continuation == null) {
            countsPerLanguageCode.clear()
            WikipediaApp.instance.languageState.appLanguageCodes.forEach { langCode ->
                var countResultSize = 0
                if (langCode != languageCode) {
                    val prefixSearchResponse = ServiceFactory.get(WikiSite.forLanguageCode(langCode))
                        .prefixSearch(searchTerm, batchSize, 0)
                    prefixSearchResponse.query?.pages?.let {
                        countResultSize = it.size
                    }
                    if (countResultSize == 0) {
                        val fullTextSearchResponse = ServiceFactory.get(WikiSite.forLanguageCode(langCode))
                            .fullTextSearch(searchTerm, batchSize, null)
                        countResultSize = fullTextSearchResponse.query?.pages?.size ?: 0
                    }
                }
                countsPerLanguageCode.add(langCode to countResultSize)
            }
        }

        return StandardSearchResults(
            results = resultList.distinctBy { it.pageTitle.prefixedText }.toMutableList(),
            continuation = currentContinuation,
            xSearchIdPrefix = lastXSearchIdPrefix,
            xSearchIdFullText = lastXSearchIdFullText
        )
    }

    private fun getSearchResultsFromTabs(wikiSite: WikiSite, searchTerm: String): SearchResults {
        WikipediaApp.instance.tabList.forEach { tab ->
            tab.backStackPositionTitle?.let {
                if (wikiSite == it.wikiSite && StringUtil.fromHtml(it.displayText).contains(searchTerm, true)) {
                    return SearchResults(mutableListOf(SearchResult(it, SearchResult.SearchResultType.TAB_LIST)))
                }
            }
        }
        return SearchResults()
    }
}

data class StandardSearchResults(
    var results: List<SearchResult>,
    val continuation: Int?,
    val xSearchIdPrefix: String? = null,
    val xSearchIdFullText: String? = null
)
