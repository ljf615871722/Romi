package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.text.Normalizer
import org.json.JSONArray
import org.json.JSONObject

/**
 * p43 术语/人名表（Boss 2026-12-13 批准）：按书保存
 * 原文 -> 译名，翻译时注入 Sakura/联网 prompt，要求
 * 人名、称呼、专有名词严格按表译，不再一页一个叫法。
 *
 * 存储：SharedPreferences 一书一键（JSON 数组），条目
 * 量级是几十条人名，不值得建表；读写都在调用方线程
 * 做小 IO，UI 侧放 IO 线程。p49：每次增删改版本号+1，
 * 版本号进译图缓存键，改完旧译图自动失效重翻，效果
 * 立刻可见（旧文件靠 LRU 回收，不误删数据）。
 */
data class GlossaryEntry(
    val source: String,
    val target: String,
)

@Inject
@SingleIn(AppScope::class)
class TranslationGlossaryStore(
    private val context: Context,
) {

    private fun prefs() =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun entries(mangaId: Long): List<GlossaryEntry> {
        if (mangaId <= 0L) return emptyList()
        val raw = prefs().getString(key(mangaId), null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val source = item.optString("s").trim()
                    val target = item.optString("t").trim()
                    if (source.isNotEmpty() && target.isNotEmpty()) {
                        add(GlossaryEntry(source, target))
                    }
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 新增或按原文覆盖同名条目，返回最新列表。 */
    @Synchronized
    fun upsert(mangaId: Long, entry: GlossaryEntry): List<GlossaryEntry> {
        val source = entry.source.trim()
        val target = entry.target.trim()
        if (mangaId <= 0L || source.isEmpty() || target.isEmpty()) {
            return entries(mangaId)
        }
        val updated = entries(mangaId)
            .filterNot { it.source == source } + GlossaryEntry(source, target)
        save(mangaId, updated)
        return updated
    }

    @Synchronized
    fun remove(mangaId: Long, source: String): List<GlossaryEntry> {
        val updated = entries(mangaId).filterNot { it.source == source.trim() }
        save(mangaId, updated)
        return updated
    }

    /** p49 术语表版本号：进缓存键，变更即失效旧译图。旧数据有条目无版本按 1。 */
    @Synchronized
    fun version(mangaId: Long): Int {
        if (mangaId <= 0L) return 0
        val v = prefs().getInt(versionKey(mangaId), 0)
        return if (v == 0 && entries(mangaId).isNotEmpty()) 1 else v
    }

    /**
     * p49 自动生成候选：翻译成功页的 OCR 原文里提取高频
     * 片假名专名与带敬称的人名，累计次数存本地，Boss 在
     * 术语表弹窗一键生成建议、确认入库，不用手填。
     */
    @Synchronized
    fun recordCandidates(mangaId: Long, originals: List<String>) {
        if (mangaId <= 0L || originals.isEmpty()) return
        val counts = candidateCounts(mangaId).toMutableMap()
        originals.forEach { text ->
            extractCandidates(text).forEach { term ->
                counts[term] = (counts[term] ?: 0) + 1
            }
        }
        val capped = counts.entries.sortedByDescending { it.value }
            .take(MAX_CANDIDATES)
        val obj = JSONObject()
        capped.forEach { obj.put(it.key, it.value) }
        prefs().edit().putString(candidateKey(mangaId), obj.toString()).apply()
    }

    @Synchronized
    fun candidateCounts(mangaId: Long): Map<String, Int> {
        val raw = prefs().getString(candidateKey(mangaId), null)
            ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { k -> put(k, obj.optInt(k)) }
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun save(mangaId: Long, entries: List<GlossaryEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("s", entry.source)
                    .put("t", entry.target),
            )
        }
        prefs().edit()
            .putString(key(mangaId), array.toString())
            .putInt(versionKey(mangaId), version(mangaId) + 1)
            .apply()
    }

    private fun key(mangaId: Long) = "glossary_$mangaId"

    private fun versionKey(mangaId: Long) = "glossary_version_$mangaId"

    private fun candidateKey(mangaId: Long) = "glossary_candidates_$mangaId"

    companion object {
        private const val PREFS_NAME = "manga_translation_glossary"

        /** prompt 注入上限：条目再多只带前 60 条，防 prompt 膨胀挤占生成预算。 */
        const val MAX_PROMPT_ENTRIES = 60

        private const val MAX_CANDIDATES = 200

        private val KATAKANA_RUN = Regex("[ァ-ヶー]{2,8}")
        private val HONORIFIC_NAME =
            Regex("([一-龯ぁ-んァ-ヶ]{1,4})(さん|ちゃん|くん|様|先生|先輩)")
        private val CANDIDATE_STOP = setOf(
            "です", "ます", "こと", "もの", "それ", "これ", "あれ",
            "ここ", "そこ", "あそこ", "今日", "明日", "昨日",
        )

        /** 从 OCR 原文提取人名/专名候选：片假名串 + 敬称前的人名。 */
        fun extractCandidates(text: String): List<String> {
            val found = LinkedHashSet<String>()
            KATAKANA_RUN.findAll(text).forEach { found.add(it.value) }
            HONORIFIC_NAME.findAll(text).forEach { m ->
                val name = m.groupValues[1]
                if (name !in CANDIDATE_STOP) found.add(name)
            }
            return found.filter { it.length >= 2 && it !in CANDIDATE_STOP }
        }

        /**
         * p49 匹配归一化：NFKC（半角假名→全角）、去空白、
         * 片假名折平假名。OCR 把「レオ」认成「れお」或带
         * 空格时仍能命中术语，不再整词对不上就没效果。
         */
        fun normalizeForMatch(text: String): String {
            val nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC)
            return buildString {
                nfkc.forEach { ch ->
                    when {
                        ch.isWhitespace() -> Unit
                        ch in 'ァ'..'ヶ' -> append(ch - 0x60)
                        else -> append(ch.lowercaseChar())
                    }
                }
            }
        }

        /** 本页命中的术语条目（归一化包含匹配，长词优先，上限 60）。 */
        fun hitEntries(
            texts: List<String>,
            entries: List<GlossaryEntry>,
        ): List<GlossaryEntry> {
            if (entries.isEmpty() || texts.isEmpty()) return emptyList()
            val joined = normalizeForMatch(texts.joinToString("\n"))
            return entries
                .filter {
                    it.source.isNotEmpty() &&
                        joined.contains(normalizeForMatch(it.source))
                }
                .sortedByDescending { it.source.length }
                .take(MAX_PROMPT_ENTRIES)
        }

        /**
         * prompt 术语块（Sakura/联网共用）：只带本页原文
         * 真正命中的条目（原文包含该词才带），无关人名
         * 不进 prompt，避免模型把没出现的名字硬塞进译文；
         * 上限 [MAX_PROMPT_ENTRIES] 条，长词优先（全名
         * 先于简称，避免简称先占位）。
         */
        fun promptBlock(
            texts: List<String>,
            entries: List<GlossaryEntry>,
        ): String {
            val hit = hitEntries(texts, entries)
            if (hit.isEmpty()) return ""
            return buildString {
                append("术语表（人名/称呼/专有名词必须严格按此译，不得改译、音译或省略）：\n")
                hit.forEach { append("${it.source} -> ${it.target}\n") }
            }.trimEnd()
        }

        /** 同一词的平假名/片假名两种写法。 */
        fun kanaVariants(source: String): List<String> {
            val hira = source.map {
                if (it in 'ァ'..'ヶ') it - 0x60 else it
            }.joinToString("")
            val kata = source.map {
                if (it in 'ぁ'..'ゖ') it + 0x60 else it
            }.joinToString("")
            return listOf(source, hira, kata).distinct()
        }

        /**
         * ML Kit 兜底译后替换：ML Kit 没有 prompt，只能
         * 译后纠名。规则（防误伤）：
         * - 只处理原文气泡真包含该术语的条目，原文没
         *   出现的名字绝不往译文里塞；
         * - 译文里出现原文写法（假名/汉字原样残留，
         *   ML Kit 对人名常见）时替换为表内译名；
         * - 译文已是别的译法（如音译成汉字）时无法
         *   可靠定位，不硬替换，避免把普通词改成人名。
         * 长词优先替换，全名先于简称。
         */
        fun applyToMlKit(
            originals: List<String>,
            translated: List<String>,
            entries: List<GlossaryEntry>,
        ): List<String> {
            if (entries.isEmpty()) return translated
            val sorted = entries.sortedByDescending { it.source.length }
            return translated.mapIndexed { index, text ->
                val original = originals.getOrNull(index).orEmpty()
                var out = text
                val normalizedOriginal = normalizeForMatch(original)
                for (entry in sorted) {
                    if (entry.source.isEmpty() ||
                        !normalizedOriginal.contains(
                            normalizeForMatch(entry.source),
                        )
                    ) {
                        continue
                    }
                    // 原文写法与假名变体写法都替换（レオ/れお）。
                    for (form in kanaVariants(entry.source)) {
                        if (out.contains(form)) {
                            out = out.replace(form, entry.target)
                        }
                    }
                }
                out
            }
        }
    }
}
