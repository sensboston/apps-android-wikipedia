package org.wikipedia.search

import android.app.Activity.RESULT_OK
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.location.Location
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.launch
import org.wikipedia.Constants
import org.wikipedia.Constants.InvokeSource
import org.wikipedia.R
import org.wikipedia.WikipediaApp
import org.wikipedia.analytics.eventplatform.PlacesEvent
import org.wikipedia.database.AppDatabase
import org.wikipedia.databinding.FragmentSearchBinding
import org.wikipedia.dataclient.WikiSite
import org.wikipedia.extensions.instrument
import org.wikipedia.history.HistoryEntry
import org.wikipedia.json.JsonUtil
import org.wikipedia.page.ExclusiveBottomSheetPresenter
import org.wikipedia.page.Namespace
import org.wikipedia.page.PageActivity
import org.wikipedia.page.PageTitle
import org.wikipedia.places.PlacesActivity
import org.wikipedia.readinglist.SaveArticleSheetDialog
import org.wikipedia.search.db.RecentSearch
import org.wikipedia.search.interleave.InterleaveSearchAbTest
import org.wikipedia.search.semantic.SemanticSearchInfoDialog
import org.wikipedia.settings.Prefs
import org.wikipedia.settings.languages.WikipediaLanguagesActivity
import org.wikipedia.settings.languages.WikipediaLanguagesFragment
import org.wikipedia.talk.TalkTopicsActivity
import org.wikipedia.util.DeviceUtil
import org.wikipedia.util.FeedbackUtil
import org.wikipedia.util.ResourceUtil
import org.wikipedia.views.LanguageScrollView
import java.util.Locale

class SearchFragment : Fragment(), SearchResultCallback, RecentSearchesFragment.Callback, LanguageScrollView.Callback,
    AdvancedSearchDialog.Callback {
    private var _binding: FragmentSearchBinding? = null
    private val binding get() = _binding!!
    private var app = WikipediaApp.instance
    private var langBtnClicked = false
    private var isSearchActive = false
    private var articleTitle: String? = null
    private var query: String? = null
    private var returnLink = false
    private lateinit var recentSearchesFragment: RecentSearchesFragment
    private lateinit var searchResultsFragment: SearchResultsFragment
    private lateinit var invokeSource: InvokeSource
    private lateinit var initialLanguageList: String
    var searchLanguageCode = app.languageState.appLanguageCode
        private set

    private val searchCloseListener = View.OnClickListener {
        requireActivity().instrument?.submitInteraction("click", elementId = "search_close")
        InterleaveSearchAbTest().runIfEligible(invokeSource) {
            requireActivity().instrument?.submitInteraction("click", elementId = "close_result_button")
        }
        closeSearch()
        setSearchText("")
    }

    private val searchQueryListener = object : SearchView.OnQueryTextListener {
        override fun onQueryTextSubmit(queryText: String): Boolean {
            DeviceUtil.hideSoftKeyboard(requireActivity())
            return true
        }

        override fun onQueryTextChange(queryText: String): Boolean {
            binding.searchCabView.setCloseButtonVisibility(queryText)
            // Not trimmed, as on iOS: a trailing space changes the prefix search, so it starts a new search.
            startSearch(queryText, force = false)
            return true
        }
    }

    private val requestAddLanguageLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) {
            var position = 0
            val finalLanguageList = JsonUtil.encodeToString(app.languageState.appLanguageCodes)
            if (finalLanguageList != initialLanguageList) {
                requireActivity().setResult(RESULT_LANG_CHANGED)
            }
            it.data?.let { intent ->
                if (intent.hasExtra(WikipediaLanguagesFragment.ACTIVITY_RESULT_LANG_POSITION_DATA)) {
                    position = intent.getIntExtra(WikipediaLanguagesFragment.ACTIVITY_RESULT_LANG_POSITION_DATA, 0)
                } else if (app.languageState.appLanguageCodes.contains(searchLanguageCode)) {
                    position = app.languageState.appLanguageCodes.indexOf(searchLanguageCode)
                }
            }
            Prefs.selectedLanguagePositionInSearch = position
            setUpLanguageScroll(Prefs.selectedLanguagePositionInSearch)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleIntent(requireActivity().intent)
        }
        invokeSource = requireArguments().getSerializable(Constants.INTENT_EXTRA_INVOKE_SOURCE) as InvokeSource
        query = requireArguments().getString(ARG_QUERY)
        articleTitle = requireArguments().getString(SearchActivity.EXTRA_TITLE)
        returnLink = requireArguments().getBoolean(SearchActivity.EXTRA_RETURN_LINK, false)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSearchBinding.inflate(inflater, container, false)
        val childFragmentManager = childFragmentManager
        recentSearchesFragment = childFragmentManager.findFragmentById(
                R.id.search_panel_recent) as RecentSearchesFragment
        recentSearchesFragment.callback = this
        searchResultsFragment = childFragmentManager.findFragmentById(
                R.id.fragment_search_results) as SearchResultsFragment
        searchResultsFragment.setInvokeSource(invokeSource)
        // A new search screen starts with the page type and sort order used last time.
        if (savedInstanceState == null && invokeSource != InvokeSource.PLACES) {
            searchResultsFragment.updateFilters(SearchFilters.remembered())
        }
        (activity as? AppCompatActivity)?.setSupportActionBar(binding.searchToolbar)
        binding.searchToolbar.setNavigationOnClickListener {

            requireActivity().instrument?.submitInteraction("click", elementId = "search_back")

            requireActivity().supportFinishAfterTransition()
        }
        initialLanguageList = JsonUtil.encodeToString(app.languageState.appLanguageCodes).orEmpty()
        binding.searchContainer.setOnClickListener { onSearchContainerClick() }
        binding.searchLangButton.setOnClickListener { onLangButtonClick() }
        binding.searchFilterButton.setOnClickListener { showAdvancedSearchDialog() }
        binding.searchFiltersChip.setOnClickListener { showAdvancedSearchDialog() }
        binding.searchFiltersChip.setOnCloseIconClickListener { onSearchFiltersChanged(SearchFilters()) }
        binding.searchFiltersChip.closeIconContentDescription = getString(R.string.advanced_search_clear)
        initSearchView()
        if (invokeSource == InvokeSource.PLACES) {
            Prefs.selectedLanguagePositionInSearch = app.languageState.appLanguageCodes.indexOf(Prefs.placesWikiCode)
            PlacesEvent.logImpression("search_view")
        }

        // The language tabs are set up later, so the wiki of the first events is read from the saved tab.
        val initialSearchLanguageCode = app.languageState.appLanguageCodes.getOrNull(Prefs.selectedLanguagePositionInSearch) ?: searchLanguageCode
        requireActivity().instrument?.setDefaultMediaWikiData(WikiSite.forLanguageCode(initialSearchLanguageCode).dbName())

        InterleaveSearchAbTest().runIfEligible(invokeSource) {
            requireActivity().instrument?.submitInteraction("impression",
                actionSubtype = invokeSource.value
            )
        }

        return binding.root
    }

    override fun onStart() {
        super.onStart()
        val languagePosition = Prefs.selectedLanguagePositionInSearch

        setUpLanguageScroll(languagePosition)
        startSearch(query, langBtnClicked)
        binding.searchCabView.setCloseButtonVisibility(query)
        recentSearchesFragment.binding.namespacesContainer.isVisible = invokeSource != InvokeSource.PLACES
        updateFiltersView()
        if (!query.isNullOrBlank() || hasSearchFilters) {
            showPanel(PANEL_SEARCH_RESULTS)
        }
    }

    override fun onPause() {
        super.onPause()
        Prefs.selectedLanguagePositionInSearch = binding.searchLanguageScrollView.selectedPosition
    }

    private fun handleIntent(intent: Intent) {
        if (Intent.ACTION_SEND == intent.action && Constants.PLAIN_TEXT_MIME_TYPE == intent.type) {
            requireArguments().putString(ARG_QUERY, intent.getStringExtra(Intent.EXTRA_TEXT))
            requireArguments().putSerializable(Constants.INTENT_EXTRA_INVOKE_SOURCE, InvokeSource.INTENT_SHARE)
        } else if (Intent.ACTION_PROCESS_TEXT == intent.action && Constants.PLAIN_TEXT_MIME_TYPE == intent.type) {
            requireArguments().putString(ARG_QUERY, intent.getStringExtra(Intent.EXTRA_PROCESS_TEXT))
            requireArguments().putSerializable(Constants.INTENT_EXTRA_INVOKE_SOURCE, InvokeSource.INTENT_PROCESS_TEXT)
        }
    }

    fun setUpLanguageScroll(position: Int) {
        var pos = position
        searchLanguageCode = app.languageState.appLanguageCode
        if (app.languageState.appLanguageCodes.size > 1) {
            pos = if (app.languageState.appLanguageCodes.size > pos) pos else 0
            binding.searchLanguageScrollViewContainer.visibility = View.VISIBLE
            binding.searchLanguageScrollView.setUpLanguageScrollTabData(app.languageState.appLanguageCodes, pos, this)
            binding.searchLangButton.visibility = View.GONE
            val initialLangCode = app.languageState.appLanguageCodes.getOrNull(pos) ?: searchLanguageCode
            updateImeHintLocale(initialLangCode)
        } else {
            binding.searchLanguageScrollViewContainer.visibility = View.GONE
            binding.searchLangButton.visibility = View.VISIBLE
            initLangButton()
            recentSearchesFragment.reloadRecentSearches()
        }
    }

    override fun onDestroyView() {
        binding.searchCabView.setOnCloseListener(null)
        binding.searchCabView.setOnQueryTextListener(null)
        _binding = null
        super.onDestroyView()
    }

    override fun switchToSearch(text: String) {
        startSearch(term = text, force = true, isFromRecentSearch = true)
        binding.searchCabView.setOnQueryTextListener(null)
        binding.searchCabView.setQuery(text, false)
        binding.searchCabView.setOnQueryTextListener(searchQueryListener)
        binding.searchCabView.setCloseButtonVisibility(text)
    }

    override fun onAddLanguageClicked() {
        onLangButtonClick()
    }

    override fun getLangCode(): String {
        return searchLanguageCode
    }

    override fun setSearchText(text: String) {
        switchToSearch(text)
    }

    override fun navigateToTitle(item: PageTitle, inNewTab: Boolean, position: Int, location: Location?, highlightText: String?) {
        if (!isAdded) {
            return
        }

        if (returnLink && (if (invokeSource == InvokeSource.PLACES) location != null else true)) {
            if (invokeSource == InvokeSource.PLACES) {
                PlacesEvent.logAction("search_result_click", "search_view")
            }
            val intent = Intent().putExtra(SearchActivity.EXTRA_RETURN_LINK_TITLE, item)
                .putExtra(PlacesActivity.EXTRA_LOCATION, location)
            requireActivity().setResult(SearchActivity.RESULT_LINK_SUCCESS, intent)
            requireActivity().finish()
        } else if (item.namespace() === Namespace.TALK || item.namespace() === Namespace.USER_TALK) {
            // Talk pages open in the app's own talk screen, at the matching topic if the result names one.
            startActivity(TalkTopicsActivity.newIntent(requireContext(), item, InvokeSource.SEARCH))
        } else {
            val historyEntry = HistoryEntry(item, HistoryEntry.SOURCE_SEARCH)
            val intent = if (inNewTab) PageActivity.newIntentForNewTab(requireContext(), historyEntry, historyEntry.title)
            else PageActivity.newIntentForCurrentTab(requireContext(), historyEntry, historyEntry.title, false)
            startActivity(
                intent
                    .putExtra(PageActivity.EXTRA_HIGHLIGHT_TEXT, highlightText)
            )
        }
        closeSearch()
        DeviceUtil.hideSoftKeyboard(requireView())
    }

    override fun onSearchSavePage(entry: HistoryEntry) {
        SaveArticleSheetDialog.show(childFragmentManager, entry.title)
    }

    override fun onSearchProgressBar(enabled: Boolean) {
        binding.searchProgressBar.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    override fun showSemanticSearchInfoDialog() {
        DeviceUtil.hideSoftKeyboard(requireActivity())
        ExclusiveBottomSheetPresenter.show(childFragmentManager, SemanticSearchInfoDialog.newInstance(searchLanguageCode))
    }

    override fun onSearchFiltersChanged(filters: SearchFilters) {
        if (!isAdded) {
            return
        }
        searchResultsFragment.updateFilters(filters)
        filters.remember()
        updateFiltersView()
        // The search bar shows the words field, so that the two never differ.
        val phrase = filters.words.trim()
        if (phrase.isNotEmpty() && phrase != query?.trim()) {
            binding.searchCabView.setOnQueryTextListener(null)
            binding.searchCabView.setQuery(phrase, false)
            binding.searchCabView.setOnQueryTextListener(searchQueryListener)
            binding.searchCabView.setCloseButtonVisibility(phrase)
            query = phrase
        }
        if (filters.isActive && (filters.hasWordFilters || !query.isNullOrBlank())) {
            showPanel(PANEL_SEARCH_RESULTS)
            searchResultsFragment.startSearch(query, force = false, isFromRecentSearch = false)
        } else if (query.isNullOrBlank()) {
            showPanel(PANEL_RECENT_SEARCHES)
        }
    }

    // Only the word fields let a search run with an empty search bar.
    private val hasSearchFilters get() = searchResultsFragment.filters.hasWordFilters

    private fun showAdvancedSearchDialog() {
        DeviceUtil.hideSoftKeyboard(requireActivity())
        val filters = searchResultsFragment.filters
        val term = query?.trim().orEmpty()
        // On the first open, the typed text goes into the words field. Once filters are set,
        // an empty words field was cleared on purpose, so the typed text stays plain words.
        val dialogFilters = if (!filters.hasWordFilters && term.isNotEmpty()) filters.copy(words = term) else filters
        ExclusiveBottomSheetPresenter.show(childFragmentManager,
            AdvancedSearchDialog.newInstance(dialogFilters, query))
    }

    // While the words field is set, it follows what is typed in the search bar.
    // Clearing the search bar starts a new search, so the word fields are reset then.
    // The page type and the sort order stay, as they are remembered.
    private fun syncWords(term: String?) {
        if (_binding == null) {
            return
        }
        val filters = searchResultsFragment.filters
        val text = term?.trim().orEmpty()
        val previous = query?.trim().orEmpty()
        if (text.isEmpty() && previous.isNotEmpty() && filters.hasWordFilters) {
            searchResultsFragment.updateFilters(filters.withoutWords())
            updateFiltersView()
            return
        }
        if (filters.words.isNotBlank() && filters.words != text) {
            searchResultsFragment.updateFilters(filters.copy(words = text))
            updateFiltersView()
        }
    }

    private fun updateFiltersView() {
        val filters = searchResultsFragment.filters
        binding.searchFilterButton.isVisible = invokeSource != InvokeSource.PLACES
        binding.searchFilterButton.setColorFilter(ResourceUtil.getThemedColor(requireContext(),
            if (filters.isActive) R.attr.progressive_color else R.attr.placeholder_color))
        binding.searchFiltersContainer.isVisible = filters.isActive
        binding.searchFiltersChip.text = getString(R.string.advanced_search_chip, filters.activeCount)
    }

    private fun onSearchContainerClick() {
        // Give the root container view an empty click handler, so that click events won't
        // get passed down to any underlying views (e.g. a PageFragment on top of which
        // this fragment is shown)
    }

    private fun onLangButtonClick() {
        langBtnClicked = true
        requestAddLanguageLauncher.launch(WikipediaLanguagesActivity.newIntent(requireActivity(), InvokeSource.SEARCH))
    }

    private fun startSearch(term: String?, force: Boolean, isFromRecentSearch: Boolean = false) {
        syncWords(term)
        if (!isSearchActive) {
            openSearch()
        }
        // With advanced search filters set, the results are shown even with no typed term.
        if (term.isNullOrBlank() && !hasSearchFilters) {
            showPanel(PANEL_RECENT_SEARCHES)
            searchResultsFragment.clearSearch()
        } else if (activePanel == PANEL_RECENT_SEARCHES) {
            // start with title search...
            showPanel(PANEL_SEARCH_RESULTS)
        }
        query = term
        if (term.isNullOrBlank() && !force && !hasSearchFilters) {
            return
        }
        binding.searchContainer.postDelayed({
            if (!isAdded) {
                return@postDelayed
            }
            when (activePanel) {
                PANEL_SEARCH_RESULTS -> {
                    searchResultsFragment.startSearch(term, force, isFromRecentSearch)
                }
            }
        }, if (invokeSource == InvokeSource.PLACES || invokeSource == InvokeSource.VOICE || invokeSource == InvokeSource.INTENT_SHARE || invokeSource == InvokeSource.INTENT_PROCESS_TEXT) INTENT_DELAY_MILLIS else 0)
    }

    private fun openSearch() {
        isSearchActive = true
        binding.searchCabView.isIconified = false
        // if we already have a previous search query, then put it into the SearchView, and it will
        // automatically trigger the showing of the corresponding search results.
        if (!query.isNullOrBlank()) {
            binding.searchCabView.setQuery(query, false)
        }
    }

    private fun closeSearch() {
        isSearchActive = false
        addRecentSearch(query?.trim())
    }

    private fun showPanel(panel: Int) {
        when (panel) {
            PANEL_RECENT_SEARCHES -> {
                searchResultsFragment.hide()
                recentSearchesFragment.show()
            }
            PANEL_SEARCH_RESULTS -> {
                recentSearchesFragment.hide()
                searchResultsFragment.show()
            }
        }
    }

    // otherwise, the recent searches must be showing:
    private val activePanel: Int
        get() = if (searchResultsFragment.isShowing) {
            PANEL_SEARCH_RESULTS
        } else {
            // otherwise, the recent searches must be showing:
            PANEL_RECENT_SEARCHES
        }

    private fun initSearchView() {
        binding.searchCabView.setOnQueryTextListener(searchQueryListener)
        binding.searchCabView.setCloseButtonClickListener(searchCloseListener)
        binding.searchCabView.setSearchHintTextColor(ResourceUtil.getThemedColor(requireContext(),
                R.attr.secondary_color))

        binding.searchCabView.queryHint =
            if (invokeSource == InvokeSource.PLACES) {
                getString(R.string.places_search_hint)
            } else {
                getString(R.string.search_hint)
            }

        // remove focus line from search plate
        val searchEditPlate = binding.searchCabView
                .findViewById<View>(androidx.appcompat.R.id.search_plate)
        searchEditPlate.setBackgroundColor(Color.TRANSPARENT)
    }

    private fun initLangButton() {
        binding.searchLangButton.setLangCode(app.languageState.appLanguageCode.uppercase(Locale.ENGLISH))
        FeedbackUtil.setButtonTooltip(binding.searchLangButton)
    }

    private fun addRecentSearch(title: String?) {
        if (!title.isNullOrBlank()) {
            lifecycleScope.launch(CoroutineExceptionHandler { _, throwable -> throwable.printStackTrace() }) {
                AppDatabase.instance.recentSearchDao().insertRecentSearch(RecentSearch(text = title))
                recentSearchesFragment.updateList()
            }
        }
    }

    override fun onLanguageTabSelected(selectedLanguageCode: String) {
        if (langBtnClicked) {
            // We need to skip an event when we return back from 'add languages' screen,
            // because it triggers two events while re-drawing the UI
            langBtnClicked = false
        }
        searchLanguageCode = selectedLanguageCode
        updateImeHintLocale(selectedLanguageCode)
        recentSearchesFragment.reloadRecentSearches()
        startSearch(query, false)
    }

    private fun updateImeHintLocale(langCode: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val editText = binding.searchCabView.findViewById<EditText>(androidx.appcompat.R.id.search_src_text) ?: return
            editText.setImeHintLocales(LocaleList(java.util.Locale.forLanguageTag(langCode)))
            editText.post {
                editText.requestFocus()
                val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.restartInput(editText)
            }
        }
    }

    override fun onLanguageButtonClicked() {
        onLangButtonClick()
    }

    companion object {
        private const val ARG_QUERY = "lastQuery"
        private const val PANEL_RECENT_SEARCHES = 0
        private const val PANEL_SEARCH_RESULTS = 1
        private const val INTENT_DELAY_MILLIS = 500L
        const val RESULT_LANG_CHANGED = 98

        fun newInstance(source: InvokeSource, query: String?, returnLink: Boolean = false, title: String? = null): SearchFragment =
                SearchFragment().apply {
                    arguments = Bundle().apply {
                        putSerializable(Constants.INTENT_EXTRA_INVOKE_SOURCE, source)
                        putString(ARG_QUERY, query)
                        putBoolean(SearchActivity.EXTRA_RETURN_LINK, returnLink)
                        putString(SearchActivity.EXTRA_TITLE, title)
                    }
                }
    }
}
