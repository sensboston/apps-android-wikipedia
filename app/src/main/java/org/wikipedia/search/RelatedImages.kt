package org.wikipedia.search

import android.net.Uri
import org.wikipedia.Constants
import org.wikipedia.dataclient.ServiceFactory
import org.wikipedia.dataclient.mwapi.MwQueryPage

/**
 * Related images on Wikimedia Commons for an expanded advanced search result, found the same way
 * as on the mobile web: files that depict the Wikidata item of the page or are linked from it.
 */
class RelatedImages(
    val images: List<MwQueryPage>,
    val hasMoreImages: Boolean,
    // The Commons media search with the same query, for "View more images".
    val searchLink: String
) {
    companion object {
        // The mobile web shows three images.
        private const val IMAGES_TO_SHOW = 3

        suspend fun load(wikiBaseItem: String, pageThumbUrl: String?): RelatedImages {
            val searchTerm = "custommatch:depicts_or_linked_from=$wikiBaseItem"
            val response = ServiceFactory.get(Constants.commonsWikiSite)
                .relatedCommonsImages("filetype:bitmap|drawing -fileres:0 $searchTerm")
            val images = response.query?.pages.orEmpty()
                .sortedBy { it.index }
                .filter { it.imageInfo()?.thumbUrl.orEmpty().isNotEmpty() }
                // Drop the image that is already shown as the page image.
                .filterNot { page -> isPageImage(page, pageThumbUrl) }
            return RelatedImages(
                images = images.take(IMAGES_TO_SHOW),
                hasMoreImages = images.size > IMAGES_TO_SHOW || response.continuation != null,
                searchLink = Uri.parse(Constants.commonsWikiSite.url() + "/wiki/Special:MediaSearch").buildUpon()
                    .appendQueryParameter("search", searchTerm).build().toString()
            )
        }

        private fun isPageImage(page: MwQueryPage, pageThumbUrl: String?): Boolean {
            // An original is ".../commons/a/ab/Name.jpg" and its thumbnail ".../commons/thumb/a/ab/Name.jpg/320px-Name.jpg".
            val path = page.imageInfo()?.originalUrl.orEmpty().substringAfter("/commons/", "")
            return path.isNotEmpty() && pageThumbUrl.orEmpty().contains(path)
        }
    }
}
