package org.wikipedia.search

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import org.wikipedia.R
import org.wikipedia.activity.FragmentUtil
import org.wikipedia.databinding.DialogAdvancedSearchBinding
import org.wikipedia.json.JsonUtil
import org.wikipedia.page.ExtendedBottomSheetDialogFragment

/**
 * Bottom sheet with the advanced search filters, similar to Special:Search on the website.
 */
class AdvancedSearchDialog : ExtendedBottomSheetDialogFragment(startExpanded = true) {

    interface Callback {
        fun onSearchFiltersChanged(filters: SearchFilters)
    }

    private var _binding: DialogAdvancedSearchBinding? = null
    private val binding get() = _binding!!

    private var selectedNamespace = SearchFilters.Namespace.ARTICLES
    private var selectedSort = SearchFilters.Sort.RELEVANCE
    private var searchTerm: String? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = DialogAdvancedSearchBinding.inflate(inflater, container, false)
        searchTerm = requireArguments().getString(ARG_SEARCH_TERM)

        val filters = JsonUtil.decodeFromString<SearchFilters>(requireArguments().getString(ARG_FILTERS)) ?: SearchFilters()
        if (savedInstanceState == null) {
            showFilters(filters)
        } else {
            selectedNamespace = SearchFilters.Namespace.entries.getOrNull(savedInstanceState.getInt(STATE_NAMESPACE)) ?: filters.namespace
            selectedSort = SearchFilters.Sort.entries.getOrNull(savedInstanceState.getInt(STATE_SORT)) ?: filters.sort
        }

        setUpDropdowns()

        listOf(binding.advancedSearchWords, binding.advancedSearchExcludeWords, binding.advancedSearchInTitle).forEach {
            it.doAfterTextChanged { updatePreview() }
        }
        binding.advancedSearchWordsMode.setOnCheckedChangeListener { _, _ -> updatePreview() }
        binding.advancedSearchWords.doAfterTextChanged { updateWordsModeVisibility() }
        updateWordsModeVisibility()

        binding.advancedSearchReset.setOnClickListener {
            showFilters(SearchFilters())
            setUpDropdowns()
            updatePreview()
        }
        binding.advancedSearchApply.setOnClickListener {
            FragmentUtil.getCallback(this, Callback::class.java)?.onSearchFiltersChanged(readFilters().copy(isApplied = true))
            dismiss()
        }

        // Keep the last field above the navigation bar and the keyboard.
        val basePaddingBottom = binding.advancedSearchContent.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.advancedSearchContent) { view, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()).bottom
            view.updatePadding(bottom = basePaddingBottom + bottom)
            insets
        }

        updatePreview()
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        // Keep the fields above the keyboard.
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_NAMESPACE, selectedNamespace.ordinal)
        outState.putInt(STATE_SORT, selectedSort.ordinal)
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun showFilters(filters: SearchFilters) {
        binding.advancedSearchWords.setText(filters.words)
        binding.advancedSearchWordsMode.check(when (filters.wordsMode) {
            SearchFilters.WordsMode.ALL -> R.id.advanced_search_words_all
            SearchFilters.WordsMode.EXACT -> R.id.advanced_search_words_exact
            SearchFilters.WordsMode.ANY -> R.id.advanced_search_words_any
        })
        binding.advancedSearchExcludeWords.setText(filters.excludeWords)
        binding.advancedSearchInTitle.setText(filters.inTitle)
        selectedNamespace = filters.namespace
        selectedSort = filters.sort
    }

    private fun setUpDropdowns() {
        val namespaces = SearchFilters.Namespace.entries
        binding.advancedSearchNamespace.setAdapter(ArrayAdapter(requireContext(),
            android.R.layout.simple_list_item_1, namespaces.map { getString(it.labelRes) }))
        // The text is set without filtering, so that the whole list is still shown on the next tap.
        binding.advancedSearchNamespace.setText(getString(selectedNamespace.labelRes), false)
        binding.advancedSearchNamespace.setOnItemClickListener { _, _, position, _ ->
            selectedNamespace = namespaces[position]
            updatePreview()
        }

        val sorts = SearchFilters.Sort.entries
        binding.advancedSearchSort.setAdapter(ArrayAdapter(requireContext(),
            android.R.layout.simple_list_item_1, sorts.map { getString(it.labelRes) }))
        binding.advancedSearchSort.setText(getString(selectedSort.labelRes), false)
        binding.advancedSearchSort.setOnItemClickListener { _, _, position, _ ->
            selectedSort = sorts[position]
            updatePreview()
        }
    }

    private fun readFilters(): SearchFilters {
        return SearchFilters(
            words = binding.advancedSearchWords.text?.toString()?.trim().orEmpty(),
            wordsMode = when (binding.advancedSearchWordsMode.checkedRadioButtonId) {
                R.id.advanced_search_words_exact -> SearchFilters.WordsMode.EXACT
                R.id.advanced_search_words_any -> SearchFilters.WordsMode.ANY
                else -> SearchFilters.WordsMode.ALL
            },
            excludeWords = binding.advancedSearchExcludeWords.text?.toString()?.trim().orEmpty(),
            inTitle = binding.advancedSearchInTitle.text?.toString()?.trim().orEmpty(),
            namespace = selectedNamespace,
            sort = selectedSort
        )
    }

    // With a single word there is nothing to choose, so the radio buttons are shown only for two words or more.
    // The checked button stays as it is while they are hidden.
    private fun updateWordsModeVisibility() {
        binding.advancedSearchWordsMode.isVisible = readFilters().hasSeveralWords
    }

    private fun updatePreview() {
        val query = readFilters().buildQuery(searchTerm)
        binding.advancedSearchQueryPreview.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
        binding.advancedSearchQueryPreview.text = getString(R.string.advanced_search_query_preview, query)
    }

    companion object {
        private const val ARG_FILTERS = "filters"
        private const val ARG_SEARCH_TERM = "searchTerm"
        private const val STATE_NAMESPACE = "namespace"
        private const val STATE_SORT = "sort"

        fun newInstance(filters: SearchFilters, searchTerm: String?): AdvancedSearchDialog {
            return AdvancedSearchDialog().apply {
                arguments = bundleOf(ARG_FILTERS to JsonUtil.encodeToString(filters), ARG_SEARCH_TERM to searchTerm)
            }
        }
    }
}
