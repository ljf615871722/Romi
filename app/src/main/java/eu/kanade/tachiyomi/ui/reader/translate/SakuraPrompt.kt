package eu.kanade.tachiyomi.ui.reader.translate

/**
 * Sakura v1.0 官方 prompt 拼装与整页编号解析（纯逻辑，无 Android 依赖，
 * 本地 Python 复刻验证见 translate-sakura/verify/）。
 *
 * 官方格式（SakuraLLM README「推理」v1.0，术语表为空的推荐式）：
 * <|im_start|>system\n你是一个轻小说翻译模型……<|im_end|>\n
 * <|im_start|>user\n将下面的日文文本翻译成中文：{japanese}<|im_end|>\n
 * <|im_start|>assistant\n
 * 采样：temperature 0.1 / top_p 0.3 / repetition_penalty 1。
 *
 * 整页多气泡：Sakura 训练就是多行上下文一起翻、逐行对应输出。
 * 这里把气泡按阅读顺序编号成行送入，要求同编号逐行输出，
 * 解析时按编号回填；编号缺失/错乱的那条回退 ML Kit，不整页失败。
 * 编号用全角括号「【1】」降低与台词内数字混淆。
 */
object SakuraPrompt {

    const val SYSTEM_PROMPT =
        "你是一个轻小说翻译模型，可以流畅通顺地以日本轻小说的风格将日文翻译成简体中文，" +
            "并联系上下文正确使用人称代词，不擅自添加原文中没有的代词。" +
            "译文只用简体中文，不要输出罗马音、拼音或日文假名。"

    /** 编号行：【1】原文。原文内部换行压成空格，防串行。 */
    fun buildPrompt(
        texts: List<String>,
        glossary: List<GlossaryEntry> = emptyList(),
    ): String {
        val numbered = texts.mapIndexed { index, text ->
            "【${index + 1}】" + text.replace(Regex("\\s+"), " ").trim()
        }.joinToString("\n")
        // p43 术语表注入 user 段（只带本页命中的条目）：
        // 人名/称呼严格按表译，跨页叫法一致。
        val glossaryBlock =
            TranslationGlossaryStore.promptBlock(texts, glossary)
        val glossaryPart =
            if (glossaryBlock.isEmpty()) "" else "$glossaryBlock\n"
        return "<|im_start|>system\n$SYSTEM_PROMPT<|im_end|>\n" +
            "<|im_start|>user\n${glossaryPart}将下面的日文文本翻译成中文：\n$numbered<|im_end|>\n" +
            "<|im_start|>assistant\n"
    }

    // 编号容忍 【1】/[1]/1./1、 三种写法，模型偶尔换格式。
    private val LINE_REGEX = Regex("^(?:【(\\d+)】|\\[(\\d+)\\]|(\\d+)[.、)])\\s*(.*)$")

    /**
     * 解析模型输出。返回与输入等长的列表，解析不到/为空的位置为 null
     * （调用方逐条回退）。容忍：编号行后跟续行（并入上一条）、
     * 全角/半角空格、输出尾部 <|im_end|> 残留。
     */
    fun parseOutput(output: String, expected: Int): List<String?> {
        val result = arrayOfNulls<String>(expected)
        var current = -1
        for (rawLine in output.lineSequence()) {
            val line = rawLine.replace("<|im_end|>", "").trim()
            if (line.isEmpty()) continue
            val match = LINE_REGEX.matchEntire(line)
            if (match != null) {
                val number = match.groupValues.drop(1).take(3)
                    .firstOrNull { it.isNotEmpty() }
                val index = number?.toIntOrNull()?.minus(1) ?: -1
                // 裸数字编号（1.）只认顺序下一条，防台词续行以数字
                // 开头（如「1.5倍」）被误认成编号覆盖上一条。
                val plainNumber = match.groupValues[3].isNotEmpty()
                val accepted = index in 0 until expected &&
                    (!plainNumber || index == current + 1)
                if (!accepted && plainNumber && current >= 0) {
                    // 数字开头续行并回上一条，不丢字。
                    val prev = result[current]
                    result[current] = if (prev.isNullOrEmpty()) line else prev + line
                } else {
                    current = if (accepted) index else -1
                    if (current >= 0) {
                        val text = match.groupValues[4].trim()
                        result[current] = if (text.isEmpty()) null else text
                    }
                }
            } else if (current >= 0 && !isExplanationLine(line)) {
                // 无编号续行并入上一条（模型偶尔把长句折行）。
                val prev = result[current]
                result[current] = if (prev.isNullOrEmpty()) line else prev + line
            }
        }
        return result.map { it?.let(::cleanTranslation)?.ifEmpty { null } }
    }

    /** 解释性废话行（注：/说明：/译者注）不并入译文。 */
    private fun isExplanationLine(line: String): Boolean =
        EXPLANATION_PREFIXES.any { line.startsWith(it) }

    /**
     * 译文清洗：去编号残留、去「译文：」前缀、去整句包裹引号。
     * 只剥最外层，不动句中标点。
     */
    private fun cleanTranslation(text: String): String {
        var cleaned = text.trim()
            .replace(Regex("^【\\d+】\\s*"), "")
            .replace(Regex("^(译文|翻译|中文)[:：]\\s*"), "")
        val quotePairs = listOf("「" to "」", "『" to "』", "\"" to "\"", "“" to "”")
        for ((open, close) in quotePairs) {
            if (cleaned.length > open.length + close.length &&
                cleaned.startsWith(open) && cleaned.endsWith(close)
            ) {
                cleaned = cleaned.removePrefix(open).removeSuffix(close).trim()
                break
            }
        }
        return cleaned
    }

    private val EXPLANATION_PREFIXES = listOf("注：", "注:", "说明：", "说明:", "译者注", "（注", "(注")
}
