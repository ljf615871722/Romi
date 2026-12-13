package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import tachiyomi.core.common.util.system.logcat

/**
 * p17 联网翻译可选引擎（Boss 批准，默认关）：OpenAI 兼容
 * chat/completions，整页编号一次调用，只发 OCR 文本不发图。
 * 预设 Index-Translate（免 Key）与自定义接口（智谱 GLM 等
 * 通吃，Key 只存本地设置、绝不进日志/诊断）。
 */
@Inject
@SingleIn(AppScope::class)
class OnlineTranslationEngine(private val context: Context) {

    data class Config(val baseUrl: String, val apiKey: String, val model: String, val label: String)

    private fun prefs() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var customBaseUrl: String
        get() = prefs().getString(KEY_BASE_URL, DEFAULT_CUSTOM_BASE_URL).orEmpty()
        set(value) { prefs().edit().putString(KEY_BASE_URL, value.trim()).apply() }

    var customApiKey: String
        get() = prefs().getString(KEY_API_KEY, "").orEmpty()
        set(value) { prefs().edit().putString(KEY_API_KEY, value.trim()).apply() }

    var customModel: String
        get() = prefs().getString(KEY_MODEL, DEFAULT_CUSTOM_MODEL).orEmpty()
        set(value) { prefs().edit().putString(KEY_MODEL, value.trim()).apply() }

    fun configFor(choice: CompositeTranslationEngine.EngineChoice): Config? = when (choice) {
        CompositeTranslationEngine.EngineChoice.IndexTranslate ->
            Config(INDEX_BASE_URL, "", INDEX_MODEL, "Index-Translate")
        CompositeTranslationEngine.EngineChoice.CustomOnline ->
            if (customBaseUrl.isBlank() || customModel.isBlank()) {
                null
            } else {
                Config(customBaseUrl, customApiKey, customModel, "自定义联网")
            }
        else -> null
    }

    /** 整页编号一次调用；失败返回空列表由 Composite 直接 ML Kit 补（p18 不退 Sakura）。 */
    suspend fun translate(
        texts: List<String>,
        config: Config,
        timeoutMs: Long,
    ): List<String> = withContext(Dispatchers.IO) {
        val numbered = texts.mapIndexed { i, t ->
            "【${i + 1}】" + t.replace(Regex("\\s+"), " ").trim()
        }.joinToString("\n")
        val body = JSONObject()
            .put("model", config.model)
            .put("temperature", 0.1)
            .put(
                "messages",
                JSONArray()
                    .put(
                        JSONObject().put("role", "system").put(
                            "content",
                            "你是一个轻小说翻译模型，可以流畅通顺地以日本轻小说的风格" +
                                "将日文翻译成简体中文，译文只用简体中文，" +
                                "不要输出罗马音、拼音或日文假名。",
                        ),
                    )
                    .put(
                        JSONObject().put("role", "user").put(
                            "content",
                            "将下面的日文文本翻译成中文，保持【编号】逐行对应输出：\n$numbered",
                        ),
                    ),
            )
            // Index-Translate 必须关思考，否则慢且输出带推理。
            .put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
        val url = config.baseUrl.trimEnd('/') +
            if (config.baseUrl.trimEnd('/').endsWith("/chat/completions")) {
                ""
            } else {
                "/chat/completions"
            }
        val request = Request.Builder()
            .url(url)
            // 浏览器 UA 防 412 风控（实测无 UA 大面积 412）。
            .header("User-Agent", BROWSER_UA)
            .apply {
                if (config.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${config.apiKey}")
                }
            }
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        val client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(timeoutMs.coerceIn(1_000L, 20_000L), TimeUnit.MILLISECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    // 只记状态码，绝不记 Key/请求体/响应体。
                    logcat(LogPriority.WARN) { "Online translate HTTP ${response.code}" }
                    return@withContext texts.map { "" }
                }
                val raw = response.body?.string().orEmpty()
                val content = JSONObject(raw)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .optString("content")
                SakuraPrompt.parseOutput(content, texts.size)
                    .map { it.orEmpty() }
            }
        } catch (e: Throwable) {
            logcat(LogPriority.WARN) {
                "Online translate failed: ${e.javaClass.simpleName}"
            }
            texts.map { "" }
        }
    }

    companion object {
        const val PREFS_NAME = "manga_translation"
        const val KEY_BASE_URL = "online_base_url"
        const val KEY_API_KEY = "online_api_key"
        const val KEY_MODEL = "online_model"
        const val INDEX_BASE_URL = "https://index-translate.bilibili.com/v1"
        const val INDEX_MODEL = "Index-Translate-35B-A3B"
        const val DEFAULT_CUSTOM_BASE_URL = "https://open.bigmodel.cn/api/paas/v4"
        const val DEFAULT_CUSTOM_MODEL = "glm-4.7-flash"
        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
