package io.github.zyakusen.tsukiyo.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.zyakusen.tsukiyo.data.AppContainer
import io.github.zyakusen.tsukiyo.data.model.Work
import io.github.zyakusen.tsukiyo.util.SearchFilter
import io.github.zyakusen.tsukiyo.util.SearchPreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 搜索页状态：跨导航保留关键词、筛选、排序与显式分页位置（对齐首页体验）。
 */
class SearchViewModel(private val container: AppContainer) : ViewModel() {

    var keyword by mutableStateOf("")
        private set

    var submitted by mutableStateOf("")
        private set

    var sortKey by mutableStateOf("release")
        private set

    var sortAsc by mutableStateOf(false)
        private set

    var appliedSubtitlesOnly by mutableStateOf<Boolean?>(null)

    val filters = mutableStateListOf<SearchFilter>()

    var items by mutableStateOf<List<Work>>(emptyList())
        private set

    var currentPage by mutableIntStateOf(1)
        private set

    var totalCount by mutableIntStateOf(0)
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    var failedPage by mutableStateOf<Int?>(null)
        private set

    /** 每次翻页或发起新搜索回到第 1 页时递增，通知列表滚动回顶部（从详情页返回时不递增，保留原位置）。 */
    var scrollResetVersion by mutableIntStateOf(0)
        private set

    private val pageSize = 40

    val totalPages: Int
        get() = ((totalCount + pageSize - 1) / pageSize).coerceAtLeast(1)

    val query: String
        get() = buildString {
            if (submitted.isNotBlank()) append(submitted.trim())
            filters.forEach { append(' ').append(it.raw) }
        }.trim()

    private var debounceJob: Job? = null
    private var loadJob: Job? = null

    fun applyPendingPreset() {
        val p = SearchPreset.pending ?: return
        SearchPreset.pending = null
        if (p.clearExisting) {
            keyword = ""
            submitted = ""
            filters.clear()
        }
        val idx = filters.indexOfFirst { it.type == p.filter.type && it.name == p.filter.name }
        if (idx >= 0) filters[idx] = p.filter else filters.add(p.filter)
        refresh()
    }

    fun updateKeyword(value: String) {
        keyword = value
    }

    fun clearSearch() {
        keyword = ""
        submitted = ""
        refresh()
    }

    fun commitSearch() {
        submitted = keyword
        refresh()
    }

    fun setSort(key: String) {
        if (sortKey != key || key == "betterRandom") {
            sortKey = key
            refreshDebounced()
        }
    }

    fun toggleSortAsc() {
        sortAsc = !sortAsc
        refreshDebounced()
    }

    fun addFilter(filter: SearchFilter) {
        val idx = filters.indexOfFirst { it.type == filter.type && it.name == filter.name }
        if (idx >= 0) filters[idx] = filter else filters.add(filter)
        refresh()
    }

    fun toggleFilter(filter: SearchFilter) {
        val idx = filters.indexOfFirst { it.raw == filter.raw }
        if (idx >= 0) {
            filters[idx] = filter.toggleExclude()
            refresh()
        }
    }

    fun toggleLowVote(filter: SearchFilter) {
        val idx = filters.indexOfFirst { it.raw == filter.raw }
        if (idx >= 0) {
            filters[idx] = filter.toggleLowVote()
            refresh()
        }
    }

    fun removeFilter(filter: SearchFilter) {
        filters.removeAll { it.raw == filter.raw }
        refresh()
    }

    /** 回到第 1 页重新加载（新搜索、修改筛选或排序时调用）。 */
    fun refresh() {
        startLoadPage(1, resetScroll = true)
    }

    /** 刷新当前页（顶栏刷新按钮，不把用户踢回第 1 页）。 */
    fun refreshCurrentPage() {
        if (query.isNotBlank()) {
            startLoadPage(currentPage, resetScroll = false)
        }
    }

    /** 重试失败页或当前页。 */
    fun retry() {
        if (query.isNotBlank()) {
            startLoadPage(failedPage ?: currentPage, resetScroll = false)
        }
    }

    fun goToPage(page: Int) {
        if (query.isNotBlank()) {
            startLoadPage(page.coerceIn(1, totalPages), resetScroll = true)
        }
    }

    fun nextPage() {
        if (currentPage < totalPages) goToPage(currentPage + 1)
    }

    fun prevPage() {
        if (currentPage > 1) goToPage(currentPage - 1)
    }

    private fun refreshDebounced() {
        debounceJob?.cancel()
        debounceJob = viewModelScope.launch {
            delay(400)
            startLoadPage(1, resetScroll = true)
        }
    }

    private fun startLoadPage(page: Int, resetScroll: Boolean) {
        debounceJob?.cancel()
        loadJob?.cancel()
        val q = query
        if (q.isBlank()) {
            items = emptyList()
            totalCount = 0
            currentPage = 1
            loading = false
            error = null
            failedPage = null
            return
        }
        loadJob = viewModelScope.launch {
            loading = true
            error = null
            try {
                val resp = container.repository.search(
                    query = q,
                    order = sortKey,
                    sort = if (sortAsc) "asc" else "desc",
                    page = page,
                    pageSize = pageSize
                )
                items = resp.works ?: emptyList()
                totalCount = resp.pagination?.totalCount ?: 0
                val pageChanged = currentPage != page
                currentPage = page
                failedPage = null
                if (resetScroll || pageChanged) {
                    scrollResetVersion++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "加载失败"
                failedPage = page
            } finally {
                loading = false
            }
        }
    }
}
