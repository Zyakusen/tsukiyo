package io.github.zyakusen.tsukiyo.data

/**
 * OpenAI 兼容接口的翻译提示词管理。
 *
 * 将提示词拆为两层：
 * ① 用户可编辑的核心翻译提示词（角色设定、语气风格、忠实度与格式保留规则），支持 `{{target}}` 占位符；
 * ② 程序按场景自动拼接的协议尾注（批量 JSON 输入输出协议、纯文本换行保留、术语表约束），
 *    避免用户自定义提示词时误改结构化字幕的 JSON 协议导致解析失败。
 */
object TranslationPrompt {

    const val TARGET_PLACEHOLDER = "{{target}}"

    val DEFAULT: String = """
        你是专业的日文→{{target}}翻译。规则：
        1. 只输出译文本身：不要解释、不要加引号、不要省略、不要改写或审查内容；
        2. 逐字翻译，保留原文语气与露骨措辞，不要"净化"或回避；
        3. WAV/MP3、RJ号、CV.、数字编号等格式标记保持原样。
    """.trimIndent()

    /** 将模板中的 `{{target}}` 替换为目标语言名；空白模板自动回退为内置默认。 */
    fun resolve(template: String, targetLangName: String): String {
        val base = template.trim().ifBlank { DEFAULT }
        return base.replace(TARGET_PLACEHOLDER, targetLangName)
    }

    /** 单条翻译（标题 / 单个文件名 / 测试）的 system 提示词。 */
    fun buildSingleSystemPrompt(
        template: String,
        targetLangName: String,
        kindName: String,
        glossaryLine: String
    ): String = buildString {
        append(resolve(template, targetLangName))
        append("\n当前待译内容类型：")
        append(kindName)
        append("，译文要简洁。")
        append(glossaryLine)
    }

    /** 纯文本整段翻译（`.txt` 等）的 system 提示词。 */
    fun buildPlainSystemPrompt(
        template: String,
        targetLangName: String,
        glossaryLine: String
    ): String = buildString {
        append(resolve(template, targetLangName))
        append("\n请将用户给出的整段文本翻译成")
        append(targetLangName)
        append("，保留原有的换行与空行结构，只输出译文本身。")
        append(glossaryLine)
    }

    /** 结构化字幕 / 批量文件名翻译的 system 提示词（附加固定 JSON 协议尾注）。 */
    fun buildBatchSystemPrompt(
        template: String,
        targetLangName: String,
        glossaryLine: String,
        strictJson: Boolean
    ): String = buildString {
        append(resolve(template, targetLangName))
        append("\n输出格式要求（必须严格遵守）：\n")
        append("输入是一个 JSON 对象：键是行号，值是原文。请**只输出一个 JSON 对象**：")
        append("键与输入完全相同，值是对应的译文。\n")
        append("示例输入：{\"1\":\"おはよう\",\"2\":\"またね\"}\n")
        append("示例输出：{\"1\":\"早上好\",\"2\":\"再见\"}\n")
        append("不要输出解释、不要代码块或额外文字、不要省略任何键；")
        append("每条译文**不要包含换行**；占位符 {{0}} 这类原样保留。")
        append(glossaryLine)
        if (strictJson) {
            append("\n上次输出不符合要求：这次必须是**纯 JSON**，以 { 开头、以 } 结尾，")
            append("不要 markdown 代码块标记，不要任何前后缀文字。")
        }
    }
}
