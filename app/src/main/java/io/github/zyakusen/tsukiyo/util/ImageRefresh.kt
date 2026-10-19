package io.github.zyakusen.tsukiyo.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 图片"重新请求"信号。
 *
 * 为什么需要：Coil 对**失败**的请求不做缓存，但加载失败的 painter 会一直停在错误状态，
 * 仅靠重组不会重新发请求。于是"闲置一段时间后网络恢复"或"手动刷新"时，
 * 那些已经变灰的封面会一直灰着（用户看到的就是"等半天还是不行，只有重启才行"）。
 *
 * 网络变化 / 手动刷新时 [bump] 一下，[io.github.zyakusen.tsukiyo.ui.components.CoverImage]
 * 会因此构造新的请求（磁盘缓存命中，代价很小）。
 */
object ImageRefresh {

    private val _key = MutableStateFlow(0)
    val key: StateFlow<Int> = _key.asStateFlow()

    fun bump() {
        _key.value++
    }
}
