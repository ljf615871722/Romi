package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import org.json.JSONArray
import org.json.JSONObject

/**
 * p43 术语/人名表（Boss 2026-12-13 批准）：按书保存
 * 原文 -> 译名，翻译时注入 Sakura/联网 prompt，要求
 * 人名、称呼、专有名词严格按表译，不再一页一个叫法。
 *
 * 存储：SharedPreferences 一书一键（JSON 数组），条目
 * 量级是几十条人名，不值得建表；读写都在调用方线程
 * 做小 IO，UI 侧放 IO 线程。变更不自动清译文缓存
 * （避免误删整本已译页），已译页保持旧译名，新翻页
 * 起生效；想让旧页也换名，手动「清除翻译版本」或
 * 详情里「重新翻译」。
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

    private fun save(mangaId: Long, entries: List<GlossaryEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("s", entry.source)
                    .put("t", entry.target),
            )
        }
        prefs().edit().putString(key(mangaId), array.toString()).apply()
    }

    private fun key(mangaId: Long) = "glossary_$mangaId"

    companion object {
        private const val PREFS_NAME = "manga_translation_glossary"

        /** prompt 注入上限：条目再多只带前 60 条，防 prompt 膨胀挤占生成预算。 */
        const val MAX_PROMPT_ENTRIES = 60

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
            if (entries.isEmpty() || texts.isEmpty()) return ""
            val joined = texts.joinToString("\n")
            val hit = entries
                .filter { it.source.isNotEmpty() && joined.contains(it.source) }
                .sortedByDescending { it.source.length }
                .take(MAX_PROMPT_ENTRIES)
            if (hit.isEmpty()) return ""
            return buildString {
                append("术语表（人名/称呼/专有名词必须严格按此译，不得改译、音译或省略）：\n")
                hit.forEach { append("${it.source} -> ${it.target}\n") }
            }.trimEnd()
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
                for (entry in sorted) {
                    if (entry.source.isNotEmpty() &&
                        original.contains(entry.source) &&
                        out.contains(entry.source)
                    ) {
                        out = out.replace(entry.source, entry.target)
                    }
                }
                out
            }
        }
    }
}
