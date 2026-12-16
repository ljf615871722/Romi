package eu.kanade.tachiyomi.ui.browse.source.browse

import tachiyomi.domain.manga.model.Manga

/**
 * p48 关键词屏蔽（Boss 2026-12-14 要求，样式照参考软件图2/图3）。
 * 规则持久化在 SourcePreferences：每条编码为「模式 + 分隔符 + 词」，
 * 模式 e=精确（仅英文整词）/ c=包含。匹配字段：标题+作者+画师+标签，
 * 任一命中即屏蔽。纯逻辑无 Android 依赖，verify 有镜像断言。
 */
data class KeywordRule(
    val text: String,
    val exact: Boolean = false,
) {
    fun encode(): String = (if (exact) "e" else "c") + DELIMITER + text

    fun matches(fields: List<String>): Boolean {
        val word = text.trim()
        if (word.isEmpty()) return false
        return fields.any { field ->
            if (exact && isAsciiWord(word)) {
                // 精确仅对英文整词：前后不能紧贴字母/数字，
                // 免得 AI 误伤 SAILOR、BL 误伤 BLACK。
                Regex(
                    "(?<![A-Za-z0-9])" + Regex.escape(word) + "(?![A-Za-z0-9])",
                    RegexOption.IGNORE_CASE,
                ).containsMatchIn(field)
            } else {
                field.contains(word, ignoreCase = true)
            }
        }
    }

    companion object {
        const val DELIMITER = "\u001F"

        fun decode(record: String): KeywordRule? {
            val parts = record.split(DELIMITER, limit = 2)
            val text = parts.getOrNull(1)?.trim().orEmpty()
            if (text.isEmpty()) return null
            return KeywordRule(text = text, exact = parts[0] == "e")
        }

        /** 纯英文单 token 默认精确匹配，其余默认包含。 */
        fun defaultExact(text: String): Boolean = isAsciiWord(text.trim())

        fun isAsciiWord(text: String): Boolean =
            text.isNotEmpty() && text.all { it.isLetterOrDigit() && it.code < 128 }
    }
}

data class KeywordBlockState(
    val enabled: Boolean = true,
    val rules: List<KeywordRule> = emptyList(),
    // 4.7.14：深度标签屏蔽开关（读取详情标签再判断，列表首次加载会慢一点）。
    val deepEnabled: Boolean = true,
) {
    /** AI 内容屏蔽开关状态由 AI 预设组是否整组在列推导，与管理页天然同步。 */
    val aiBlockEnabled: Boolean
        get() = KeywordPresets.aiGroup.rules.all { preset ->
            rules.any { it.text.equals(preset.text, ignoreCase = true) }
        }

    fun isBlocked(manga: Manga): Boolean {
        if (!enabled || rules.isEmpty()) return false
        // 4.7.14 修订二：标签只在深度开关开时参与匹配；深度关时只查标题/作者/画师，
        // 已缓存标签的漫画在关掉深度后重新出现（图源列表与全局搜索一致）。
        val fields = listOfNotNull(
            manga.title,
            manga.author,
            manga.artist,
            if (deepEnabled) manga.genre?.joinToString(" ") else null,
        )
        return rules.any { it.matches(fields) }
    }

    fun isGroupActive(group: KeywordPresetGroup): Boolean =
        group.rules.all { preset ->
            rules.any { it.text.equals(preset.text, ignoreCase = true) }
        }
}

data class KeywordPresetGroup(
    val name: String,
    val rules: List<KeywordRule>,
) {
    val label: String get() = "$name ${rules.size}个"
}

/**
 * 预设组照参考图3 四组。词表按图3 可见词整理、其余按常识补齐，
 * 全表列在 NOTES 供 Boss 增删。英文单 token 自动精确匹配。
 */
object KeywordPresets {
    private fun group(name: String, vararg words: String): KeywordPresetGroup =
        KeywordPresetGroup(
            name = name,
            rules = words.map { KeywordRule(it, exact = KeywordRule.defaultExact(it)) },
        )

    val danmeiGroup = group(
        "耽美相关",
        "BL", "耽美", "耽美花園", "腐向", "男同", "偽娘", "伪娘",
        "偽娘哲學", "性轉換", "扶他", "扶他樂園",
    )

    val aiGroup = group(
        "AI作画",
        "(AI)", "AI", "AIGC", "AI作品", "AI作画", "AI作畫", "AI创作",
        "AI插画", "AI漫画", "AI生成", "AI画作", "AI繪", "AI绘画",
        "AI艺术", "AI绘图", "AI生成内容", "AI图", "人工智能",
        "ComfyUI", "LoRA", "Midjourney", "NovelAI", "Stable Diffusion",
    )

    val ntrGroup = group(
        "NTR相关",
        "NTR", "寝取", "寝取られ", "牛头人", "绿帽", "出轨", "背叛",
        "抢妻", "纯爱破坏",
    )

    val heavyGroup = group(
        "重口味",
        "SM", "強暴", "非人類", "重口", "猎奇",
    )

    val groups: List<KeywordPresetGroup> =
        listOf(danmeiGroup, aiGroup, ntrGroup, heavyGroup)
}
