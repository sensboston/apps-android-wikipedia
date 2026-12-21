package org.wikipedia.search

import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.BrushPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.text.HtmlCompat
import coil3.compose.AsyncImage
import org.wikipedia.Constants
import org.wikipedia.R
import org.wikipedia.commons.FilePageActivity
import org.wikipedia.compose.extensions.toAnnotatedStringWithBoldQuery
import org.wikipedia.compose.theme.BaseTheme
import org.wikipedia.compose.theme.WikipediaTheme
import org.wikipedia.dataclient.WikiSite
import org.wikipedia.dataclient.mwapi.MwParseResponse
import org.wikipedia.dataclient.mwapi.MwQueryPage
import org.wikipedia.page.PageTitle
import org.wikipedia.settings.Prefs
import org.wikipedia.theme.Theme
import org.wikipedia.util.DeviceUtil
import org.wikipedia.util.UriUtil
import org.wikipedia.views.imageservice.ImageService
import kotlin.math.max

// Text style of the snippet and the description. Follows the hyphenation setting of the
// reading theme, with the wiki language, so that words are split by that language's rules.
@Composable
private fun bodyTextStyle(languageCode: String): TextStyle {
    val base = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp)
    val isHyphenationEnabled = remember { Prefs.isTextHyphenationEnabled }
    return remember(base, languageCode, isHyphenationEnabled) {
        if (isHyphenationEnabled) {
            base.copy(
                hyphens = Hyphens.Auto,
                lineBreak = LineBreak.Paragraph,
                localeList = LocaleList(languageCode)
            )
        } else {
            base
        }
    }
}

/**
 * A result of the advanced search, laid out like on the mobile web: collapsed by default,
 * with the title in link color and the text snippet at full width. The arrow on the right
 * expands it to show the image, the description, the sections and the related Commons images.
 */
@Composable
fun AdvancedSearchResultItem(
    modifier: Modifier = Modifier,
    searchResult: SearchResult,
    searchTerm: String?,
    isExpanded: Boolean,
    // Null while the sections are still loading.
    sections: List<MwParseResponse.Section>?,
    // Null until the related Commons images are loaded, and for pages without them.
    relatedImages: RelatedImages? = null,
    onToggleExpanded: () -> Unit,
    onItemClick: (SearchResult) -> Unit,
    onItemLongClick: (View) -> Unit,
) {
    val pageTitle = searchResult.pageTitle
    val redirectFrom = searchResult.redirectFrom
    var anchorView by remember { mutableStateOf<View?>(null) }

    val boldenTitle = remember(pageTitle.displayText, searchTerm) {
        pageTitle.displayText.toAnnotatedStringWithBoldQuery(searchTerm?.trim())
    }
    val highlightColor = WikipediaTheme.colors.primaryColor
    val snippetText = remember(searchResult.snippet, highlightColor) {
        searchResult.snippet?.takeIf { it.isNotBlank() }?.let { snippetToAnnotatedString(it, highlightColor) }
    }
    val hasSnippet = !snippetText.isNullOrBlank()
    val description = pageTitle.description
    val textStyle = bodyTextStyle(pageTitle.wikiSite.languageCode)

    Box {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .combinedClickable(
                    onLongClick = {
                        anchorView?.let {
                            DeviceUtil.hideSoftKeyboard(it)
                            onItemLongClick(it)
                        }
                    },
                    onClick = { onItemClick(searchResult) }
                )
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 4.dp)
                ) {
                    Text(
                        text = boldenTitle,
                        color = WikipediaTheme.colors.progressiveColor,
                        style = MaterialTheme.typography.bodyLarge
                    )

                    if (!redirectFrom.isNullOrEmpty()) {
                        Row(modifier = Modifier.padding(top = 2.dp)) {
                            Image(
                                modifier = Modifier.size(16.dp),
                                painter = painterResource(R.drawable.ic_subdirectory_arrow_right_black_24dp),
                                colorFilter = ColorFilter.tint(color = WikipediaTheme.colors.placeholderColor),
                                contentDescription = null
                            )
                            Text(
                                text = stringResource(R.string.search_redirect_from, redirectFrom),
                                color = WikipediaTheme.colors.secondaryColor,
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (hasSnippet) {
                        // The highlight of the search words is always on in the advanced search.
                        Text(
                            modifier = Modifier.padding(top = 4.dp),
                            text = snippetText!!,
                            color = WikipediaTheme.colors.secondaryColor,
                            style = textStyle
                        )
                    } else if (!description.isNullOrEmpty()) {
                        // Without a snippet, the description takes its place.
                        Text(
                            modifier = Modifier.padding(top = 4.dp),
                            text = description,
                            color = WikipediaTheme.colors.secondaryColor,
                            style = textStyle,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(onClick = onToggleExpanded) {
                    Icon(
                        painter = painterResource(
                            if (isExpanded) R.drawable.ic_expand_less_white_24dp else R.drawable.ic_expand_more_white_24dp
                        ),
                        tint = WikipediaTheme.colors.secondaryColor,
                        contentDescription = stringResource(
                            if (isExpanded) R.string.advanced_search_result_collapse else R.string.advanced_search_result_expand
                        )
                    )
                }
            }

            if (isExpanded) {
                ExpandedDetails(
                    searchResult = searchResult,
                    // The description was already shown in place of the snippet.
                    description = if (hasSnippet) description else null,
                    sections = sections,
                    relatedImages = relatedImages,
                    onSectionClick = { anchor ->
                        onItemClick(searchResult.copy(pageTitle = pageTitle.copy(fragment = anchor)))
                    }
                )
            }
        }

        // Invisible anchor view for the long press menu, as in SearchResultPageItem.
        AndroidView(
            factory = { ctx -> View(ctx).apply { anchorView = this } },
            modifier = Modifier
                .fillMaxWidth()
                .size(0.dp)
        )
    }
}

@Composable
private fun ExpandedDetails(
    searchResult: SearchResult,
    description: String?,
    sections: List<MwParseResponse.Section>?,
    relatedImages: RelatedImages?,
    onSectionClick: (String) -> Unit
) {
    val context = LocalContext.current
    val thumbUrl = searchResult.pageTitle.thumbUrl
    // Only the top level sections, like the chips on the mobile web.
    val topSections = remember(sections) {
        sections?.filter { it.toclevel == 1 && it.anchor.isNotEmpty() }
            ?.map { it.anchor to HtmlCompat.fromHtml(it.line, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim() }
            ?.filter { it.second.isNotEmpty() }
    }

    // Like on the mobile web: the image, then the description and the sections in bordered boxes
    // of the same height, then the related Commons images, in a row that scrolls sideways.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 8.dp)
            .height(STRIP_HEIGHT)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!thumbUrl.isNullOrEmpty()) {
            // The width follows the image, but not narrower than on the mobile web.
            var aspectRatio by remember(thumbUrl) { mutableFloatStateOf(MIN_IMAGE_ASPECT_RATIO) }
            AsyncImage(
                model = ImageService.getRequest(context, url = thumbUrl),
                placeholder = BrushPainter(SolidColor(WikipediaTheme.colors.borderColor)),
                error = BrushPainter(SolidColor(WikipediaTheme.colors.borderColor)),
                contentScale = ContentScale.Crop,
                contentDescription = null,
                onSuccess = { state ->
                    val image = state.result.image
                    if (image.width > 0 && image.height > 0) {
                        aspectRatio = max(MIN_IMAGE_ASPECT_RATIO, image.width.toFloat() / image.height)
                    }
                },
                modifier = Modifier
                    .size(width = STRIP_HEIGHT * aspectRatio, height = STRIP_HEIGHT)
                    .clip(RoundedCornerShape(2.dp))
            )
        }

        if (!description.isNullOrEmpty()) {
            ExpandedCard(width = 174.dp) {
                Text(
                    text = description,
                    color = WikipediaTheme.colors.primaryColor,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 25.6.sp),
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        ExpandedCard(width = SECTIONS_CARD_WIDTH) {
            when {
                topSections == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = WikipediaTheme.colors.progressiveColor,
                            strokeWidth = 2.dp
                        )
                    }
                }
                topSections.isNotEmpty() -> {
                    Text(
                        modifier = Modifier.padding(bottom = 6.dp),
                        text = stringResource(
                            if (searchResult.pageTitle.namespace().talk()) R.string.advanced_search_result_topics
                            else R.string.advanced_search_result_sections
                        ),
                        color = WikipediaTheme.colors.primaryColor,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp, lineHeight = 22.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val shownCount = remember(topSections) { mutableIntStateOf(topSections.size) }
                    // The chips take all the room of the card left between the heading and the link.
                    SectionChipsFlow(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 6.dp),
                        sections = topSections,
                        shownCount = shownCount,
                        onSectionClick = onSectionClick
                    )
                    val hidden = topSections.size - shownCount.intValue
                    // The line of the link is always kept, so the room for the chips doesn't change.
                    // As on the mobile web, the link opens the article at the first hidden section.
                    Text(
                        modifier = Modifier
                            .alpha(if (hidden > 0) 1f else 0f)
                            .clickable(enabled = hidden > 0) { onSectionClick(topSections[shownCount.intValue].first) },
                        text = pluralStringResource(R.plurals.advanced_search_result_more_sections, max(hidden, 1), max(hidden, 1)),
                        color = WikipediaTheme.colors.progressiveColor,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        maxLines = 1
                    )
                }
            }
        }

        if (relatedImages != null && relatedImages.images.isNotEmpty()) {
            RelatedCommonsImages(
                relatedImages = relatedImages,
                onImageClick = { page ->
                    context.startActivity(FilePageActivity.newIntent(context, PageTitle(page.title, Constants.commonsWikiSite)))
                },
                onMoreClick = {
                    UriUtil.visitInExternalBrowser(context, relatedImages.searchLink.toUri())
                }
            )
        }
    }
}

// "Related images from Wikimedia Commons" of the mobile web: three images and a "View more images" link.
@Composable
private fun RelatedCommonsImages(
    relatedImages: RelatedImages,
    onImageClick: (MwQueryPage) -> Unit,
    onMoreClick: () -> Unit
) {
    val context = LocalContext.current
    // The heading is as wide as the images and is cut with an ellipsis, as on the mobile web.
    Column(modifier = Modifier.width(IntrinsicSize.Min)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                modifier = Modifier
                    .padding(end = 7.dp)
                    .size(16.dp),
                painter = painterResource(R.drawable.ic_commons_logo),
                tint = Color.Unspecified,
                contentDescription = null
            )
            Text(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.advanced_search_result_commons_images),
                color = WikipediaTheme.colors.primaryColor,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp, lineHeight = 22.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                relatedImages.images.forEach { page ->
                    val info = page.imageInfo()
                    val ratio = if (info != null && info.thumbWidth > 0 && info.thumbHeight > 0) {
                        info.thumbWidth.toFloat() / info.thumbHeight
                    } else 1f
                    AsyncImage(
                        model = ImageService.getRequest(context, url = info?.thumbUrl),
                        placeholder = BrushPainter(SolidColor(WikipediaTheme.colors.borderColor)),
                        error = BrushPainter(SolidColor(WikipediaTheme.colors.borderColor)),
                        contentScale = ContentScale.Crop,
                        contentDescription = page.title,
                        modifier = Modifier
                            .size(width = COMMONS_IMAGE_HEIGHT * ratio, height = COMMONS_IMAGE_HEIGHT)
                            .clickable { onImageClick(page) }
                    )
                }
            }
            if (relatedImages.hasMoreImages) {
                Text(
                    modifier = Modifier
                        .padding(start = 10.dp, end = 26.dp)
                        .width(74.dp)
                        .clickable { onMoreClick() },
                    text = stringResource(R.string.advanced_search_result_more_images),
                    color = WikipediaTheme.colors.progressiveColor,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp, lineHeight = 22.sp),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

// A bordered box of the expanded result, like the boxes on the mobile web.
@Composable
private fun ExpandedCard(width: Dp, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier
            .width(width)
            .fillMaxHeight(),
        shape = RoundedCornerShape(2.dp),
        color = WikipediaTheme.colors.paperColor,
        border = BorderStroke(width = 1.dp, color = WikipediaTheme.colors.borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            content()
        }
    }
}

// The section chips wrap into lines, as many as fit into the height given to the list.
// The number of chips that fit is written to shownCount.
@Composable
private fun SectionChipsFlow(
    modifier: Modifier = Modifier,
    sections: List<Pair<String, String>>,
    shownCount: MutableIntState,
    onSectionClick: (String) -> Unit
) {
    Layout(
        modifier = modifier,
        content = {
            sections.forEach { (anchor, name) ->
                SectionChip(title = name, onClick = { onSectionClick(anchor) })
            }
        }
    ) { measurables, constraints ->
        val gap = CHIP_GAP.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val maxWidth = constraints.maxWidth

        // Positions of the chips that fit into the height.
        val positions = mutableListOf<IntOffset>()
        var x = 0
        var y = 0
        var lineHeight = 0
        for (p in placeables) {
            if (x > 0 && x + p.width > maxWidth) {
                x = 0
                y += lineHeight + gap
                lineHeight = 0
            }
            if (y + p.height > constraints.maxHeight) {
                break
            }
            positions.add(IntOffset(x, y))
            x += p.width + gap
            lineHeight = max(lineHeight, p.height)
        }
        if (shownCount.intValue != positions.size) {
            shownCount.intValue = positions.size
        }
        val height = positions.indices.maxOfOrNull { positions[it].y + placeables[it].height } ?: 0
        layout(maxWidth, constraints.constrainHeight(height)) {
            positions.forEachIndexed { i, pos -> placeables[i].place(pos) }
        }
    }
}

@Composable
private fun SectionChip(title: String, onClick: () -> Unit) {
    // A clickable Surface would be at least 48dp tall, so the click is on the modifier instead.
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = WikipediaTheme.colors.paperColor,
        border = BorderStroke(width = 1.dp, color = WikipediaTheme.colors.borderColor)
    ) {
        Text(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            text = title,
            color = WikipediaTheme.colors.primaryColor,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 13.sp, lineHeight = 18.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// Sizes of the expanded result on the mobile web.
private val STRIP_HEIGHT = 174.dp
private const val MIN_IMAGE_ASPECT_RATIO = 0.85f
private val COMMONS_IMAGE_HEIGHT = 142.dp
private val SECTIONS_CARD_WIDTH = 260.dp
private val CHIP_GAP = 6.dp

@Preview
@Composable
private fun AdvancedSearchResultItemPreview() {
    BaseTheme(currentTheme = Theme.LIGHT) {
        AdvancedSearchResultItem(
            searchResult = SearchResult(
                pageTitle = PageTitle("Креатин", WikiSite.preview("ru"), null, "химическое соединение", "Креатин"),
                searchResultType = SearchResult.SearchResultType.FULL_TEXT,
                snippet = "<span class=\"searchmatch\">Креатин</span> - азотсодержащая карбоновая кислота, которая встречается у позвоночных"
            ),
            searchTerm = "креатин",
            isExpanded = true,
            sections = listOf(
                MwParseResponse.Section(toclevel = 1, line = "История", anchor = "История"),
                MwParseResponse.Section(toclevel = 1, line = "Биосинтез", anchor = "Биосинтез"),
                MwParseResponse.Section(toclevel = 1, line = "Функции", anchor = "Функции")
            ),
            onToggleExpanded = {},
            onItemClick = {},
            onItemLongClick = {}
        )
    }
}

private val SEARCH_MATCH_REGEX = Regex("<span class=\"searchmatch\">(.*?)</span>", RegexOption.DOT_MATCHES_ALL)

// Converts a MediaWiki search snippet (HTML with <span class="searchmatch">) into
// an AnnotatedString where matched words are bold and colored.
private fun snippetToAnnotatedString(html: String, highlightColor: Color): AnnotatedString {
    fun plain(part: String): String =
        HtmlCompat.fromHtml(part, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ")
    return buildAnnotatedString {
        var last = 0
        SEARCH_MATCH_REGEX.findAll(html).forEach { m ->
            append(plain(html.substring(last, m.range.first)))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = highlightColor)) {
                append(plain(m.groupValues[1]))
            }
            last = m.range.last + 1
        }
        append(plain(html.substring(last)))
    }
}
