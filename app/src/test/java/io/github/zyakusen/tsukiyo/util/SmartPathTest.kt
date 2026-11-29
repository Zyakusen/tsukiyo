package io.github.zyakusen.tsukiyo.util

import io.github.zyakusen.tsukiyo.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 智能路径的行为锁定测试。
 *
 * 这些用例是「改算法前先确认没踩坏旧行为」的保险：SmartPath 的五阶段过滤 + 七条 tie-break
 * 全靠隐式顺序，改一行就可能静默改变选目录结果（不报错、只选错）。
 */
class SmartPathTest {

    private fun track(title: String) = Track(
        type = "audio", title = title, hash = null, work = null, workTitle = null,
        mediaStreamUrl = null, mediaDownloadUrl = null, streamLowQualityUrl = null,
        duration = null, size = null, children = null
    )

    private fun folder(title: String, children: List<Track>) = Track(
        type = "folder", title = title, hash = null, work = null, workTitle = null,
        mediaStreamUrl = null, mediaDownloadUrl = null, streamLowQualityUrl = null,
        duration = null, size = null, children = children
    )

    private fun titles(path: List<Track>) = path.map { it.title }

    /**
     * F1 回归：RJ01588205 那类「根目录 WAV 正篇 + 若干【赠品】mp3 + 子目录里是 mp3 全篇」的结构。
     * 格式判定若被赠品 mp3 带偏，根目录会被当成 mp3 目录，在「mp3 优先」下靠 depth 侥幸赢下，
     * 用户就进了混装大目录。用正片扩展名判定后，mp3 优先时应该进中文 mp3 目录。
     */
    @Test
    fun `root with wav main plus bonus mp3 is not judged by the bonus files`() {
        val nodes = listOf(
            track("01_本編.wav"),
            track("【赠品】おまけ1.mp3"),
            track("【赠品】おまけ2.mp3"),
            folder("简体中文", listOf(track("01_本編.mp3")))
        )

        // mp3 优先：根目录的正片是 wav，中文目录是 mp3 → 应进中文目录
        assertEquals(
            listOf("简体中文"),
            titles(findSmartPath(nodes, SmartPathPrefs(audioTypeOrder = listOf("mp3", "wav"))).path)
        )

        // 默认顺序（flac > wav > opus > m4a > aac > mp3）：根目录的 wav 更优 → 停在根
        assertTrue(findSmartPath(nodes, SmartPathPrefs()).path.isEmpty())
    }

    /** 显式标注无 SE 的目录，在「要 SE」模式下必须被剔除（哪怕它不是更优的格式）。 */
    @Test
    fun `WITH mode drops the explicit no-SE folder`() {
        val nodes = listOf(
            folder("SEなし", listOf(track("01.wav"))),
            folder("通常", listOf(track("01.wav")))
        )
        val result = findSmartPath(nodes, SmartPathPrefs(seMode = SeMode.WITH))
        assertEquals(listOf("通常"), titles(result.path))
        assertTrue(result.reason.contains("drop-noSE"))
    }

    /** 全作品只有含 SE 的目录时，「只要无 SE」模式要回退，而不是什么都不选。 */
    @Test
    fun `WITHOUT mode falls back instead of returning nothing`() {
        val nodes = listOf(folder("SEあり", listOf(track("01.wav"))))
        val result = findSmartPath(nodes, SmartPathPrefs(seMode = SeMode.WITHOUT))
        assertEquals(listOf("SEあり"), titles(result.path))
        assertTrue(result.reason.contains("se-fallback"))
    }

    /** 格式优先级是主证据：flac 目录优先于 wav / mp3 目录。 */
    @Test
    fun `format order decides between sibling folders`() {
        val nodes = listOf(
            folder("A_flac", listOf(track("01.flac"))),
            folder("B_wav", listOf(track("01.wav"))),
            folder("C_mp3", listOf(track("01.mp3")))
        )
        assertEquals(listOf("A_flac"), titles(findSmartPath(nodes, SmartPathPrefs()).path))
        assertEquals(
            listOf("C_mp3"),
            titles(findSmartPath(nodes, SmartPathPrefs(audioTypeOrder = listOf("mp3", "flac"))).path)
        )
    }

    /** 文档化既有顺序：格式阶段在 tie-break 之前，所以「本編」标记压不过格式更优的兄弟目录。 */
    @Test
    fun `format priority is applied before the main-volume marker`() {
        val nodes = listOf(
            folder("本編", listOf(track("01.mp3"))),
            folder("通常", listOf(track("01.flac")))
        )
        assertEquals(listOf("通常"), titles(findSmartPath(nodes, SmartPathPrefs()).path))
    }

    /** 整棵树只有非正片（特典等）时，进入非正片目录比停在根目录更有用。 */
    @Test
    fun `tree with only bonus folders falls back to them`() {
        val nodes = listOf(folder("特典", listOf(track("01.mp3"))))
        val result = findSmartPath(nodes, SmartPathPrefs())
        assertEquals(listOf("特典"), titles(result.path))
        assertTrue(result.reason.contains("nonmain-fallback"))
    }

    @Test
    fun `empty tree returns the root with no-candidate reason`() {
        val result = findSmartPath(emptyList(), SmartPathPrefs())
        assertTrue(result.path.isEmpty())
        assertEquals("no-candidate", result.reason)
    }

    /** 内容键忽略 SE 与音质标记，用于识别「同一个内容的多个版本」。 */
    @Test
    fun `content key ignores SE and quality markers`() {
        assertEquals("01", contentKey("01_SEあり.wav"))
        assertEquals("01", contentKey("01_SEなし.flac"))
        assertEquals("01", contentKey("01_高音質.mp3"))
        assertEquals("02", contentKey("02.wav"))
    }

    /** 同内容的多个版本只保留格式优先级最高的一份；ANY 模式原样返回。 */
    @Test
    fun `selectContent keeps the best format per content key`() {
        val files = listOf("01_SEあり.flac", "01_SEなし.mp3", "02.mp3")
        assertEquals(
            listOf("01_SEあり.flac", "02.mp3"),
            selectContent(files, SeMode.WITH, listOf("flac", "mp3"))
        )
        assertEquals(files, selectContent(files, SeMode.ANY))
    }

    /**
     * RJ01723364 回归：多语种 Free Talk 合集。
     * 过去只有日文 `フリートーク` 命中 NON_MAIN 被单方面淘汰，其余语言靠字典序让 `02英語` 胜出；
     * 现在多语种杂谈对称识别后走 nonmain-fallback，并按语言偏好选 `03簡体字`（繁体偏好选 `04繁体字`）。
     */
    @Test
    fun `multilingual free talk collection prefers Chinese instead of English`() {
        val nodes = listOf(
            folder("02英語", listOf(
                folder("01：mp3", listOf(track("trackEX1_Rin Mitaka's Free Talk.mp3"))),
                folder("02：wav", listOf(track("trackEX1_Rin Mitaka's Free Talk.wav")))
            )),
            folder("05韓国語", listOf(
                folder("01：mp3", listOf(track("trackEX1_미타카 린 님 프리 토크.mp3"))),
                folder("02：wav", listOf(track("trackEX1_미타카 린 님 프리 토크.wav")))
            )),
            folder("01日本語", listOf(
                folder("01：mp3", listOf(track("trackEX1_みたかりんフリートーク.mp3"))),
                folder("02：wav", listOf(track("trackEX1_みたかりんフリートーク.wav")))
            )),
            folder("04繁体字", listOf(
                folder("01：mp3", listOf(track("trackEX1_みたかりん的自由談話.mp3"))),
                folder("02：wav", listOf(track("trackEX1_みたかりん的自由談話.wav")))
            )),
            folder("03簡体字", listOf(
                folder("01：mp3", listOf(track("trackEX1_みたかりん老师的自由谈话.mp3"))),
                folder("02：wav", listOf(track("trackEX1_みたかりん老师的自由谈话.wav")))
            ))
        )
        val mp3First = SmartPathPrefs(audioTypeOrder = listOf("mp3", "wav"), preferTraditional = false)
        assertEquals(listOf("03簡体字", "01：mp3"), titles(findSmartPath(nodes, mp3First).path))

        val hantPrefs = SmartPathPrefs(audioTypeOrder = listOf("mp3", "wav"), preferTraditional = true)
        assertEquals(listOf("04繁体字", "01：mp3"), titles(findSmartPath(nodes, hantPrefs).path))
    }

    /** 无数字前缀的多语种目录：不能因 ASCII 字典序 'E' 靠前而误进 English。 */
    @Test
    fun `unnumbered multilingual folders do not pick English by ASCII order`() {
        val nodes = listOf(
            folder("English", listOf(track("01.wav"))),
            folder("日本語", listOf(track("01.wav")))
        )
        assertEquals(listOf("日本語"), titles(findSmartPath(nodes, SmartPathPrefs()).path))
    }

    /**
     * RJ01409639 / RJ432880 回归：
     * 外层 `1 正篇` 下放了 `0 注意事项.wav`（或序章），内部还有 `1 正篇（推荐！）/有效果音` 与 `2 分段音轨/有效果音`。
     * 不得被外层壳目录截胡停在第一层，且同层内二次标注正篇+推荐的分支优先。
     */
    @Test
    fun `nested main folder with outer notice or intro audio enters inner recommended main`() {
        val cnNodes = listOf(
            folder("1 正篇", listOf(
                track("0 注意事项.wav"),
                folder("2 分段音轨", listOf(
                    folder("无效果音", listOf(track("1.wav"), track("2.wav"))),
                    folder("有效果音", listOf(track("1.wav"), track("2.wav"), track("3.wav")))
                )),
                folder("1 正篇（推荐！）", listOf(
                    folder("无效果音", listOf(track("全篇.wav"))),
                    folder("有效果音", listOf(track("全篇.wav")))
                ))
            )),
            folder("2 赠品", listOf(track("促销PV.mp4")))
        )
        assertEquals(
            listOf("1 正篇", "1 正篇（推荐！）", "有效果音"),
            titles(findSmartPath(cnNodes, SmartPathPrefs()).path)
        )

        // 即便外层放的不是「注意事项」而是未命中 NON_MAIN 的引导轨，壳容器让位规则同样穿透到内层正篇
        val jpIntroVariant = listOf(
            folder("1_本編", listOf(
                track("00_導入.wav"),
                folder("2_個別トラック", listOf(
                    folder("SEあり", listOf(track("01.wav"), track("02.wav")))
                )),
                folder("1_本編（オススメ！）", listOf(
                    folder("SEあり", listOf(track("全編通し.wav")))
                ))
            ))
        )
        assertEquals(
            listOf("1_本編", "1_本編（オススメ！）", "SEあり"),
            titles(findSmartPath(jpIntroVariant, SmartPathPrefs()).path)
        )
    }

    /** 反向安全回归：外层 `本編` 已是真正正片、内层普通子目录无 SE 分流也无二次正篇标记时，保持停在外层。 */
    @Test
    fun `normal main folder is not bypassed by plain subfolder`() {
        val nodes = listOf(
            folder("本編", listOf(
                track("01.wav"),
                track("02.wav"),
                track("03.wav"),
                folder("バイノーラルテスト", listOf(track("test.wav")))
            ))
        )
        assertEquals(listOf("本編"), titles(findSmartPath(nodes, SmartPathPrefs()).path))
    }
}
