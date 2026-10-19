package io.github.zyakusen.tsukiyo.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 一个作品的"显示译文/原文"状态（标题、文件名、预览字幕各自独立）。 */
data class WorkTranslationUi(
    val title: String? = null,
    val showTitle: Boolean = false,
    val names: Map<String, String> = emptyMap(),
    val showNames: Boolean = false,
    /**
     * 预览的译文与显示状态：**按文件 URL 分别记录**。
     * 之前只存一份，导致"翻译 A → 打开 B → 再打开 A"就退回原文了。
     */
    val previewTranslations: Map<String, String> = emptyMap(),
    val previewShow: Map<String, Boolean> = emptyMap()
) {
    fun previewTranslation(url: String?): String? = url?.let { previewTranslations[it] }

    fun isPreviewShowing(url: String?): Boolean = url != null && previewShow[url] == true
}

data class ActiveWorkTranslation(
    val workId: Long? = null,
    val ui: WorkTranslationUi = WorkTranslationUi()
)

/**
 * 翻译显示状态的**生命周期**管理（只存"当前看的是原文还是译文"，译文本体在缓存里）。
 *
 * 规则（用户要求）：
 *  * 停留在**当前作品详情页**期间一直保持；
 *  * **离开详情页后**，只要播放的还是**这个作品**的音频，也保持（回来还是译文）；
 *  * 一旦离开详情页**并且**播放的音频属于**别的作品**（或没在播放），恢复默认原文。
 *
 * 恢复原文**不会删缓存**，下次点翻译按钮仍能立刻显示译文。
 */
class TranslationUiStore {

    private val _state = MutableStateFlow(ActiveWorkTranslation())
    val state: StateFlow<ActiveWorkTranslation> = _state.asStateFlow()

    /** 取某个作品的显示状态（不是当前作品就给一份干净的默认值）。 */
    fun uiFor(workId: Long): WorkTranslationUi {
        val active = _state.value
        return if (active.workId == workId) active.ui else WorkTranslationUi()
    }

    /** 进入作品详情页：换作品则重置；同一作品保持原状态。 */
    fun enterWork(workId: Long) {
        if (_state.value.workId == workId) return
        _state.value = ActiveWorkTranslation(workId, WorkTranslationUi())
    }

    /**
     * 离开作品详情页：**只有在播放该作品音频时**才保留状态，否则恢复原文。
     * @param playingWorkId 当前正在播放的曲目所属作品（没在播放传 null）
     */
    fun leaveWork(workId: Long, playingWorkId: Long?) {
        if (_state.value.workId != workId) return
        if (playingWorkId == workId) return
        _state.value = ActiveWorkTranslation(null, WorkTranslationUi())
    }

    /** 修改当前作品的显示状态（不是当前作品则忽略）。 */
    fun update(workId: Long, block: (WorkTranslationUi) -> WorkTranslationUi) {
        val active = _state.value
        if (active.workId != workId) return
        _state.value = active.copy(ui = block(active.ui))
    }

    /** 记录某个预览文件的译文（并切到译文显示）。 */
    fun putPreviewTranslation(workId: Long, url: String?, text: String) {
        if (url.isNullOrBlank()) return
        update(workId) { ui ->
            ui.copy(
                previewTranslations = ui.previewTranslations + (url to text),
                previewShow = ui.previewShow + (url to true)
            )
        }
    }

    /** 切换某个预览文件显示原文 / 译文。 */
    fun setPreviewShowing(workId: Long, url: String?, showing: Boolean) {
        if (url.isNullOrBlank()) return
        update(workId) { ui -> ui.copy(previewShow = ui.previewShow + (url to showing)) }
    }
}
