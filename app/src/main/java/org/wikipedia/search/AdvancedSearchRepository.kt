package org.wikipedia.search

import org.wikipedia.Constants
import org.wikipedia.dataclient.ServiceFactory
import org.wikipedia.dataclient.WikiSite

/**
 * Search used while advanced search filters are set. The filters only work with
 * full-text search, so the title (prefix) search and the semantic search are skipped.
 * The search term passed in is the query already built from the filters.
 */
class AdvancedSearchRepository(
    private val filters: SearchFilters
) : SearchRepository<StandardSearchResults> {
    override suspend fun search(
        searchTerm: String,
        languageCode: String,
        invokeSource: Constants.InvokeSource,
        continuation: Int?,
        batchSize: Int,
        isPrefixSearch: Boolean
    ): StandardSearchResults {
        val wikiSite = WikiSite.forLanguageCode(languageCode)
        val response = ServiceFactory.get(wikiSite).fullTextSearchFiltered(
            searchTerm = searchTerm,
            gsrLimit = batchSize,
            gsrOffset = continuation,
            namespace = filters.namespace.apiValue,
            sort = filters.sort.apiValue
        )
        val body = response.body()
        val results = SearchResultsViewModel.buildList(body, invokeSource, wikiSite, SearchResult.SearchResultType.FULL_TEXT)
        return StandardSearchResults(
            results = results.distinctBy { it.pageId },
            continuation = body?.continuation?.gsroffset,
            xSearchIdFullText = response.headers()["x-search-id"]
        )
    }
}
