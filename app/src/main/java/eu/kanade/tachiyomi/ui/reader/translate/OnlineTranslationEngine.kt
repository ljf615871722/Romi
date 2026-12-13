package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.TimeUnit as JavaTimeUnit
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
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

    /** p20：失败原因随结果返回（HTTP 码/超时/异常类），不许只剩空串。 */
    data class Result(val texts: List<String>, val error: String = "")

    // p21 本页优先：智谱免费档并发约1，预翻译/后台重译的
    // 联网请求与本页同时发会在服务端排队，本页陪等到超时。
    // 登记在途请求：本页到达立即取消后台请求让路；后台见
    // 本页在跑直接放弃不发。
    private val activeCalls = ConcurrentHashMap<Call, TranslationPriority>()
    private val foregroundOnlineActive = java.util.concurrent.atomic.AtomicInteger(0)

    // p22 B站连翻3页后转圈：本页+预翻译下两页+后台重译
    // 三路打免费接口（连翻3页约9个请求），触发限流/服务端
    // 排队，后续请求陪等到预算。联网全局串行：同一时刻只
    // 一个请求在途；后台拿不到锁直接放弃不排队，本页取消
    // 后台后等锁封顶3s，拿不到快速退 ML Kit 不转圈。
    private val onlineMutex = Mutex()
    // p22 连续失败短熔断：连败2次熔断30s（HTTP412/429
    // 限流信号立即熔断45s），熔断期直接返回走 ML Kit，
    // 不再每页陪等8s转圈；成功清零。按接口地址分开计，
    // B站熔断不连坐智谱。
    private val consecutiveFailures = ConcurrentHashMap<String, Int>()
    private val circuitOpenUntilMs = ConcurrentHashMap<String, Long>()
    // p22 请求间隔：上一请求结束至少间隔1s再发下一请求，
    // 给免费接口喘息；后台间隔未到直接放弃，本页最多等
    // 间隔剩余（<=1s）不额外转圈。
    @Volatile private var lastOnlineFinishedMs = 0L

    // p21 看门狗：预算+0.5s 仍无回调（OkHttp 回调线程被占/
    // socket 假死）强制 resume 超时结果并断 call，不靠
    // callTimeout 单点。单线程调度器常驻，任务量极小。
    private val watchdog = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "online-translate-watchdog").apply { isDaemon = true }
    }

    // p21 共享 client：旧实现每请求新建 OkHttpClient，各自
    // 一套 Dispatcher 线程池，预翻译连发时线程只增不减（闲置
    // 60s 才回收），与 IO 池僵尸叠加抢线程。共享后每请求
    // newBuilder 只改 callTimeout，Dispatcher/连接池共用。
    private val sharedClient = OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .build()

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

    /**
     * 整页编号一次调用；失败返回空串+原因由 Composite 直接
     * ML Kit 补（p18 不退 Sakura）。
     *
     * p20 真机 UI超时30s 零产出根因：旧实现 Dispatchers.IO
     * 阻塞 execute()，Composite 的 withTimeoutOrNull(8s) 取消
     * 不了阻塞 socket 读（协程取消是协作式的），且 OkHttp
     * 没设 callTimeout——readTimeout 只是包间隔空闲超时，
     * 服务端慢滴/思考长生成/连接重试都能把总时长拖过 30s，
     * 预算封顶形同虚设，ML Kit 回退根本轮不到。
     * 现改 enqueue 异步 + invokeOnCancellation 真取消
     * call.cancel()，并设 callTimeout 整呼叫墙钟封顶、
     * 关连接重试，预算到点必返回走回退。
     */
    suspend fun translate(
        texts: List<String>,
        config: Config,
        timeoutMs: Long,
        priority: TranslationPriority = TranslationPriority.Foreground,
    ): Result {
        val circuitKey = config.baseUrl
        val openUntil = circuitOpenUntilMs[circuitKey] ?: 0L
        val nowMs = System.currentTimeMillis()
        if (nowMs < openUntil) {
            val leftSec = (openUntil - nowMs + 999L) / 1000L
            return Result(texts.map { "" }, "联网熔断中(剩${leftSec}s)")
        }
        // p21 后台让路：本页联网在跑时后台不发请求抢并发。
        if (priority == TranslationPriority.Background &&
            foregroundOnlineActive.get() > 0
        ) {
            return Result(texts.map { "" }, "后台让路本页")
        }
        if (priority == TranslationPriority.Foreground) {
            foregroundOnlineActive.incrementAndGet()
            // 取消在途后台请求，服务端并发立刻让给本页。
            activeCalls.entries
                .filter { it.value == TranslationPriority.Background }
                .forEach { it.key.cancel() }
        }
        var locked = false
        try {
            // p22 全局串行：后台 tryLock 拿不到直接放弃；
            // 本页等锁封顶3s（后台已被取消，正常毫秒级释放），
            // 超时快速退 ML Kit，绝不排队转圈。
            locked = if (priority == TranslationPriority.Background) {
                onlineMutex.tryLock()
            } else {
                withTimeoutOrNull(3_000L) { onlineMutex.lock(); true } ?: false
            }
            if (!locked) {
                return Result(
                    texts.map { "" },
                    if (priority == TranslationPriority.Background) {
                        "后台让路本页"
                    } else {
                        "联网排队超时"
                    },
                )
            }
            // p22 请求间隔1s：后台未到直接放弃，本页等剩余。
            val gapMs = MIN_REQUEST_GAP_MS -
                (System.currentTimeMillis() - lastOnlineFinishedMs)
            if (gapMs > 0L && lastOnlineFinishedMs > 0L) {
                if (priority == TranslationPriority.Background) {
                    return Result(texts.map { "" }, "后台让路本页")
                }
                delay(gapMs)
            }
            val result = translateInternal(texts, config, timeoutMs, priority)
            recordOnlineOutcome(circuitKey, result)
            return result
        } finally {
            if (locked) {
                lastOnlineFinishedMs = System.currentTimeMillis()
                onlineMutex.unlock()
            }
            if (priority == TranslationPriority.Foreground) {
                foregroundOnlineActive.decrementAndGet()
            }
        }
    }

    /** p22 熔断记账：成功清零；连败2次熔断30s，412/429立即45s。 */
    private fun recordOnlineOutcome(circuitKey: String, result: Result) {
        val got = result.texts.count { it.isNotBlank() }
        if (got > 0) {
            consecutiveFailures.remove(circuitKey)
            circuitOpenUntilMs.remove(circuitKey)
            return
        }
        // 被本页取消的后台请求不记失败，不连坐熔断。
        if (result.error.contains("Canceled") ||
            result.error.contains("后台让路")
        ) {
            return
        }
        val fails = (consecutiveFailures[circuitKey] ?: 0) + 1
        consecutiveFailures[circuitKey] = fails
        val rateLimited = result.error == "HTTP412" ||
            result.error == "HTTP429"
        if (rateLimited || fails >= 2) {
            val openMs = if (rateLimited) 45_000L else 30_000L
            circuitOpenUntilMs[circuitKey] =
                System.currentTimeMillis() + openMs
            logcat(LogPriority.WARN) {
                "Online circuit open ${openMs}ms fails=$fails " +
                    "error=${result.error}"
            }
        }
    }

    private suspend fun translateInternal(
        texts: List<String>,
        config: Config,
        timeoutMs: Long,
        priority: TranslationPriority,
    ): Result {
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
            // p20：输出封顶防长生成拖满预算（整页译文远小于此）。
            .put("max_tokens", 2048)
        // p20：智谱 GLM 不认 chat_template_kwargs，思考走
        // thinking.type=disabled；不关思考时首字前可拖十几秒，
        // 正是联网挂满预算的来源之一。
        if (config.baseUrl.contains("bigmodel.cn")) {
            body.put("thinking", JSONObject().put("type", "disabled"))
        }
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
        // p21 硬顶 8s：无论调用方预算多大（14 气泡自适应
        // 预算可达 17s+），联网段绝不超 8s，到点退 ML Kit。
        val budgetMs = timeoutMs.coerceIn(1_000L, 8_000L)
        val client = sharedClient.newBuilder()
            // p20 整呼叫墙钟：DNS/连接/TLS/写/读全含在内，
            // 到点 OkHttp 自己断，不靠协程取消阻塞调用。
            .callTimeout(budgetMs, TimeUnit.MILLISECONDS)
            .connectTimeout(minOf(5_000L, budgetMs), TimeUnit.MILLISECONDS)
            .readTimeout(budgetMs, TimeUnit.MILLISECONDS)
            .writeTimeout(minOf(5_000L, budgetMs), TimeUnit.MILLISECONDS)
            .build()
        val call = client.newCall(request)
        activeCalls[call] = priority
        return suspendCancellableCoroutine { cont ->
            // p24 真机 IllegalStateException 快速失败根因：
            // CancellableContinuation.invokeOnCancellation 只能
            // 注册一次，p21 看门狗追加的第二次注册直接抛
            // IllegalStateException，enqueue 还没执行请求就
            // 没发出去（译0.3s 回退 ML Kit）。现合并为唯一
            // 取消回调；看门狗任务经 AtomicReference 传递。
            val resumed = AtomicBoolean(false)
            val watchdogTaskRef = AtomicReference<ScheduledFuture<*>?>()
            // p24 防 Already resumed：看门狗/回调/取消三路
            // 竞态只许一路 resume，其余静默丢弃，绝不抛
            // IllegalStateException 杀整页。
            fun finish(result: Result) {
                if (resumed.compareAndSet(false, true)) {
                    watchdogTaskRef.get()?.cancel(false)
                    activeCalls.remove(call)
                    if (cont.isActive) cont.resume(result)
                }
            }
            cont.invokeOnCancellation {
                resumed.set(true)
                watchdogTaskRef.get()?.cancel(false)
                activeCalls.remove(call)
                call.cancel()
            }
            // p21 看门狗兜底：callTimeout/取消链任一环节
            // 失效，预算+0.5s 必有结果返回走 ML Kit。
            val watchdogTask = watchdog.schedule(
                {
                    call.cancel()
                    finish(
                        Result(texts.map { "" }, "联网超时${budgetMs}ms(看门狗)"),
                    )
                },
                budgetMs + 500L,
                JavaTimeUnit.MILLISECONDS,
            )
            watchdogTaskRef.set(watchdogTask)
            if (resumed.get()) watchdogTask.cancel(false)
            try {
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        val reason = if (e is InterruptedIOException) {
                            "联网超时${budgetMs}ms"
                        } else {
                            e.javaClass.simpleName +
                                (e.message?.let { ":${it.take(160)}" } ?: "")
                        }
                        logcat(LogPriority.WARN, e) {
                            "Online translate failed: $reason"
                        }
                        finish(Result(texts.map { "" }, reason))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use {
                            if (!response.isSuccessful) {
                                // 只记状态码，绝不记 Key/请求体/响应体。
                                logcat(LogPriority.WARN) {
                                    "Online translate HTTP ${response.code}"
                                }
                                finish(
                                    Result(
                                        texts.map { "" },
                                        "HTTP${response.code}",
                                    ),
                                )
                                return
                            }
                            val parsed = try {
                                val raw = response.body?.string().orEmpty()
                                val content = JSONObject(raw)
                                    .getJSONArray("choices")
                                    .getJSONObject(0)
                                    .getJSONObject("message")
                                    .optString("content")
                                SakuraPrompt.parseOutput(content, texts.size)
                                    .map { it.orEmpty() }
                            } catch (e: Throwable) {
                                logcat(LogPriority.WARN, e) {
                                    "Online response parse failed"
                                }
                                finish(
                                    Result(
                                        texts.map { "" },
                                        "响应解析:${e.javaClass.simpleName}" +
                                            (e.message?.let {
                                                ":${it.take(160)}"
                                            } ?: ""),
                                    ),
                                )
                                return
                            }
                            val got = parsed.count { it.isNotBlank() }
                            finish(
                                Result(
                                    parsed,
                                    if (got == 0) {
                                        "接口返回空(解析0/${texts.size})"
                                    } else {
                                        ""
                                    },
                                ),
                            )
                        }
                    }
                })
            } catch (e: Throwable) {
                // enqueue 本身抛错（如 call 已执行）也带完整
                // 异常信息返回走 ML Kit，不许裸抛杀整页。
                logcat(LogPriority.WARN, e) { "Online enqueue failed" }
                finish(
                    Result(
                        texts.map { "" },
                        e.javaClass.simpleName +
                            (e.message?.let { ":${it.take(160)}" } ?: ""),
                    ),
                )
            }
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
        private const val MIN_REQUEST_GAP_MS = 1_000L
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
