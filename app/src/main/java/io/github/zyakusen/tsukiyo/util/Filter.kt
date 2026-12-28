package io.github.zyakusen.tsukiyo.util

enum class FilterType(val rawPrefix: String) {
    TAG("tag"),
    CIRCLE("circle"),
    VA("va"),
    DURATION("duration"),
    RATE("rate"),
    PRICE("price"),
    SELL("sell"),
    AGE("age"),
    LANG("lang")
}

data class SearchFilter(
    val type: FilterType,
    val name: String,
    val label: String,
    val isExclude: Boolean = false,
    val includeLowVote: Boolean = false
) {
    /** 是否实际启用了含低愿力标签模式（仅对 [FilterType.TAG] 有效）。 */
    val effectiveLowVote: Boolean get() = type == FilterType.TAG && includeLowVote

    val display: String
        get() = (if (isExclude) "排除 " else "") + label + (if (effectiveLowVote) "·含低愿力" else "")

    val raw: String
        get() {
            val prefix = if (effectiveLowVote) "tagw" else type.rawPrefix
            return "\$" + (if (isExclude) "-" else "") + "$prefix:$name\$"
        }

    fun toggleExclude(): SearchFilter = copy(isExclude = !isExclude)

    fun toggleLowVote(): SearchFilter =
        if (type == FilterType.TAG) copy(includeLowVote = !includeLowVote) else this
}

/** 供其它页面（如作品详情长按标签）向搜索页传递预置筛选条件。 */
object SearchPreset {
    data class Pending(val filter: SearchFilter, val clearExisting: Boolean)
    var pending: Pending? = null
}
