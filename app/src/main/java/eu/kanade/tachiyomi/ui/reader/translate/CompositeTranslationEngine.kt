package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.BuildConfig
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

/**
 * 翻译引擎复合层（Sakura 阶段）：[TranslationEngine] 的正式绑定。
 *
 * 策略（Boss 定：译文自然优先，但不能翻不了）：
 * - 设置选 Sakura 且模型已下载 → Sakura 整页编号批量翻，
 *   解析失败/空串的气泡逐条回退 ML Kit；
 * - Sakura 模型没下好 → ensureModel 先尝试 Wi-Fi 下载，
 *   下不了则 ML Kit 兜底（不整页报 ModelNotReady）；
 * - 设置选 ML Kit → 直走 ML Kit，并释放 Sakura native 内存。
 *
 * 引擎选择存 SharedPreferences（key: translation_engine），
 * 设置页读写见 ReaderSettingsViewModel。
 */
/**
 * p15 Composite 单次结果：引擎/低质量/耗时随返回值走。
 * 后台不写诊断全局后，管线若还读 lastLowQuality 会读到
 * 上一页残留（后台 ML Kit 译文被误判高质量入缓存），
 * 故质量判定必须用本次结果，不用跨页全局。
 */
data class CompositeTranslateResult(
    val texts: List<String>,
    val engineUsed: String = "",
    val lowQuality: Boolean = false,
    val sakuraTiming: String = "",
    /** p44：后台让路/被抢占（非引擎失败），调用方须重排队，绝不 ML Kit 凑数入缓存。 */
    val yielded: Boolean = false,
)

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class CompositeTranslationEngine(
    private val context: Context,
    private val sakura: SakuraTranslationEngine,
    private val mlKit: MlKitTranslationEngine,
    private val online: OnlineTranslationEngine,
) : TranslationEngine {

    enum class EngineChoice { Sakura, IndexTranslate, CustomOnline, MlKit }

    // p21 联网段专用线程池：管线跑在共享 Dispatchers.IO，
    // Sakura/OCR 僵尸 native 任务阻塞占满 IO 线程时，
    // withTimeoutOrNull 的定时器恢复与 OkHttp 回调 resume
    // 都排不上线程——8s 预算到了也回不来，陪到 UI 30s
    // （4.6.68 真机 CustomOnline 0/14 实锤，p20 真取消
    // 本身没错，错在恢复线程被饿死）。联网+ML Kit 回退段
    // 切到独立 2 线程池，定时器/恢复永不被 IO 僵尸堵。
    private val onlineDispatcher = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "online-translate").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /** 最近一页实际用的翻译引擎，进诊断小字（p7）。 */
    @Volatile
    var lastEngineUsed: String = ""
        private set

    /**
     * p12 缓存质量：最近一页是否为低质量译文（ML Kit 兜底 /
     * Sakura 部分 / 截断补译）。低质量入缓存带标记，命中时
     * 后台重译覆盖，不永久钉死生硬译文（大肥鱼条20）。
     */
    @Volatile
    var lastLowQuality: Boolean = false
        private set

    private val sakuraEnabled: Boolean = BuildConfig.SAKURA_ENABLED

    var choice: EngineChoice
        get() {
            val fallback = if (sakuraEnabled) CHOICE_SAKURA else CHOICE_MLKIT
            return when (prefs().getString(KEY_ENGINE, fallback)) {
                CHOICE_MLKIT -> EngineChoice.MlKit
                CHOICE_INDEX -> EngineChoice.IndexTranslate
                CHOICE_CUSTOM -> EngineChoice.CustomOnline
                CHOICE_SAKURA -> if (sakuraEnabled) EngineChoice.Sakura else EngineChoice.MlKit
                else -> if (sakuraEnabled) EngineChoice.Sakura else EngineChoice.MlKit
            }
        }
        set(value) {
            val resolved = if (!sakuraEnabled && value == EngineChoice.Sakura) {
                EngineChoice.MlKit
            } else {
                value
            }
            prefs().edit()
                .putString(
                    KEY_ENGINE,
                    when (resolved) {
                        EngineChoice.MlKit -> CHOICE_MLKIT
                        EngineChoice.IndexTranslate -> CHOICE_INDEX
                        EngineChoice.CustomOnline -> CHOICE_CUSTOM
                        EngineChoice.Sakura -> CHOICE_SAKURA
                    },
                )
                .apply()
            // p18：切离 Sakura（联网/ML Kit）即释放 native 内存，
            // 不再预载/回退 Sakura；僵尸占锁时 releaseModel 跳过。
            if (resolved != EngineChoice.Sakura) sakura.releaseModel()
        }

    /**
     * p19 气泡渲染方式（Boss 自己选，阅读设置切换，默认白框）：
     * 白框盖字 / 去字修复贴原气泡。存同一 prefs，渲染时读。
     */
    var bubbleRenderStyle: BubbleRenderStyle
        get() = if (prefs().getString(KEY_RENDER_STYLE, STYLE_WHITE_BOX) == STYLE_INPAINT) {
            BubbleRenderStyle.Inpaint
        } else {
            BubbleRenderStyle.WhiteBox
        }
        set(value) {
            prefs().edit()
                .putString(
                    KEY_RENDER_STYLE,
                    if (value == BubbleRenderStyle.Inpaint) STYLE_INPAINT else STYLE_WHITE_BOX,
                )
                .apply()
        }

    // p17 自定义联网接口配置透传（全局设置填写，Key 不进日志）。
    var onlineBaseUrl: String
        get() = online.customBaseUrl
        set(value) { online.customBaseUrl = value }
    var onlineApiKey: String
        get() = online.customApiKey
        set(value) { online.customApiKey = value }
    var onlineModel: String
        get() = online.customModel
        set(value) { online.customModel = value }

    private fun prefs() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override suspend fun modelState(): TranslationEngine.ModelState = when (choice) {
        EngineChoice.Sakura -> sakura.modelState()
        EngineChoice.MlKit -> mlKit.modelState()
        // 联网无本地模型，失败直接 ML Kit（p18 不退 Sakura）。
        else -> TranslationEngine.ModelState.Downloaded
    }

    override suspend fun ensureModel(): Boolean {
        if (choice == EngineChoice.MlKit) return mlKit.ensureModel()
        if (choice != EngineChoice.Sakura) return true
        // p6：翻译途中绝不触发 1.26GB 模型下载（无超时，
        // 转圈根源之一）；下载只走设置页。模型已就绪则后台
        // 预载，下一页不现付加载时间；没下好直接 ML Kit 兜底。
        if (sakura.isDownloaded()) {
            // p9：不在翻译入口预载（占锁+抢 CPU，真机等锁超时）；
            // 预载在阅读器打开时已做，未载完则推理路径自己加载。
            return true
        }
        return mlKit.ensureModel()
    }

    override suspend fun translate(texts: List<String>): List<String> =
        translateWithBudget(texts, DEFAULT_BUDGET_MS).texts

    /**
     * p8 预算制翻译：[budgetMs] 是本段可用总时长（含 ML Kit 回退）。
     * 旧预算互相挤占是「经常失败」主因：OCR 最多 4s + Sakura 等锁
     * 3.5s + 推理 9s = 16.5s > VM 15s 封顶，ML Kit 回退还没轮到
     * UI 就先报失败。现在先扣回退预留，Sakura 只用剩下的；
     * 预算太紧直接 ML Kit 出结果，绝不整页报错。
     */
    suspend fun translateWithBudget(
        texts: List<String>,
        budgetMs: Long,
        priority: TranslationPriority = TranslationPriority.Foreground,
        glossary: List<GlossaryEntry> = emptyList(),
        onWaiting: (() -> Unit)? = null,
        onStarted: (() -> Unit)? = null,
        onHeartbeat: ((String) -> Unit)? = null,
        onPartial: ((List<String>) -> Unit)? = null,
    ): CompositeTranslateResult {
        val startMs = System.currentTimeMillis()
        // p15：诊断全局只由本页写。后台预翻译/重译完成时
        // 覆盖 lastEngineUsed/lastLowQuality，会污染本页
        // 诊断徽标与低质量判定（跨页状态污染）。
        var resultEngine = ""
        var resultLowQuality = false
        var resultTiming = ""
        fun recordDiagnostics(engine: String, lowQuality: Boolean) {
            resultEngine = engine
            resultLowQuality = lowQuality
            if (priority == TranslationPriority.Foreground) {
                lastEngineUsed = engine
                lastLowQuality = lowQuality
            }
        }
        var resultYielded = false
        fun result(texts: List<String>) = CompositeTranslateResult(
            texts = texts,
            engineUsed = resultEngine,
            lowQuality = resultLowQuality,
            sakuraTiming = resultTiming,
            yielded = resultYielded,
        )
        var started = false
        fun notifyStarted() {
            if (started) return
            started = true
            try {
                onStarted?.invoke()
            } catch (e: Throwable) {
                logcat(LogPriority.WARN, e) { "Started callback failed" }
            }
        }
        if (choice == EngineChoice.MlKit) {
            recordDiagnostics("MLKit(设置)", true)
            notifyStarted()
            return try {
                result(
                    withTimeoutOrNull(budgetMs.coerceAtLeast(800L)) {
                        mlKitWithGlossary(texts, priority, glossary)
                    } ?: texts.map { "" },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                recordDiagnostics(
                    "MLKit(异常:${e.javaClass.simpleName})",
                    true,
                )
                logcat(LogPriority.WARN, e) { "ML Kit translate failed" }
                result(texts.map { "" })
            }
        }
        // p17 联网优先（Boss 批准可选，默认本地）：整页编号
        // 一次调用，只发 OCR 文本。
        // p18：联网模式绝不退 Sakura。真机实锤 Sakura 僵尸
        // 任务持锁 190~231s 不放，联网失败/缺失退 Sakura 时
        // 等锁超时白耗预算再退 ML Kit，联网页被本地拖累。
        // 联网缺失气泡直接 ML Kit 补齐，整页无结果整页
        // ML Kit，标低质量后台重译（后台同样走联网）。
        val onlineConfig = online.configFor(choice)
        if (onlineConfig != null) {
            notifyStarted()
            // p44 自适应超时放宽：12s打底+每气泡1s、上限30s。
            // 真机日志：13气泡14.5s超时、12气泡14s超时退
            // ML Kit，成功页多次约14s卡线——旧8s+0.5s/气泡
            // 必误杀密页。13气泡现额度25s。回退预留仍先扣，
            // 管线截止与 UI 封顶同步放宽（见 MangaPageTranslator
            // MAX 40s / ReaderViewModel UI 45s），别处不先掐。
            val onlineCapMs = onlineBudgetCapMs(texts.size)
            val onlineBudget = minOf(
                budgetMs - FALLBACK_RESERVE_MS,
                onlineCapMs,
            ).coerceIn(1_000L, onlineCapMs)
            // p20：联网失败原因（HTTP/超时/解析）随结果带出，
            // 进诊断与失败文案，不许只剩「联网失败」四个字。
            var onlineError = ""
            // p21：整段（联网等待+ML Kit 补齐）切专用线程池，
            // 定时器恢复不被共享 IO 僵尸饿死；心跳报已等秒数，
            // 进度文案不再假卡 0%。
            val onlineSegment = withContext(onlineDispatcher) {
                coroutineScope {
                    // p26 心跳移出 onlineDispatcher：2 线程池只跑
                    // 联网等待/超时恢复，心跳 delay 恢复不再排队
                    // 被池饿死（心跳停走假象来源之一）。
                    val heartbeat = launch(Dispatchers.Default) {
                        var waitedSec = 0
                        while (isActive) {
                            delay(1_000L)
                            waitedSec++
                            try {
                                onHeartbeat?.invoke(
                                    "联网已等${waitedSec}s/${onlineBudget / 1000}s",
                                )
                            } catch (e: Throwable) {
                                logcat(LogPriority.WARN, e) {
                                    "Online heartbeat failed"
                                }
                            }
                        }
                    }
                    try {
                        val outcome = try {
                            withTimeoutOrNull(onlineBudget) {
                                online.translate(
                                    texts,
                                    onlineConfig,
                                    onlineBudget,
                                    priority,
                                    glossary,
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            // p24：完整异常信息（类名+message）进
                            // 诊断与操作日志，不许只剩类名查无可查。
                            logcat(LogPriority.WARN, e) {
                                "Online translate failed"
                            }
                            onlineError = e.javaClass.simpleName +
                                (e.message?.let { ":${it.take(160)}" } ?: "")
                            null
                        }
                        if (outcome == null && onlineError.isEmpty()) {
                            onlineError = "联网超时${onlineBudget}ms"
                        }
                        outcome?.error?.takeIf { it.isNotEmpty() }?.let {
                            onlineError = it
                        }
                        val results = outcome?.texts
                        val cleaned = texts.indices.map { index ->
                            val text = results?.getOrNull(index).orEmpty()
                            if (hasRomanLeak(text)) "" else text
                        }
                        val missing = cleaned.indices
                            .filter { cleaned[it].isBlank() }
                        if (missing.isEmpty()) {
                            return@coroutineScope Triple(cleaned, missing, "")
                        }
                        // p44：后台让路/被本页取消/排队预算不足
                        // 不是引擎失败，绝不 ML Kit 凑数（真机连出
                        // 多页低质量实锤）。带 yielded 返回，管线转
                        // Failed(让路)，预翻/预译/后台重译重排队稍后
                        // 用原引擎重试。只有超时/限流/熔断等真失败
                        // 才走下方 ML Kit 兜底并标低质量。
                        val yieldedOnline = priority ==
                            TranslationPriority.Background &&
                            (onlineError.contains("后台让路") ||
                                onlineError.contains("Canceled") ||
                                onlineError.contains("联网排队超时"))
                        if (yieldedOnline) {
                            resultYielded = true
                            logcat(LogPriority.INFO) {
                                "Online background yielded ($onlineError), " +
                                    "skip ML Kit fill, requeue"
                            }
                            return@coroutineScope Triple(cleaned, missing, "")
                        }
                        logcat(LogPriority.WARN) {
                            "Online translate incomplete, ML Kit fill " +
                                "${missing.size}/${texts.size} (no Sakura)"
                        }
                        val remainingMs =
                            budgetMs - (System.currentTimeMillis() - startMs)
                        val filled = cleaned.toMutableList()
                        var mlKitErr = ""
                        try {
                            // p26 MLKit 补缺切 Default：其逐条 async
                            // 不再继承 onlineDispatcher 2 线程池，
                            // Task 回调恢复不与联网超时恢复抢池。
                            val fillResults = withContext(Dispatchers.Default) {
                                withTimeoutOrNull(
                                    remainingMs.coerceIn(
                                        600L,
                                        FALLBACK_RESERVE_MS,
                                    ),
                                ) {
                                    mlKitWithGlossary(
                                        missing.map { texts[it] },
                                        priority,
                                        glossary,
                                    )
                                }
                            }
                            if (fillResults != null) {
                                missing.forEachIndexed { i, index ->
                                    val text =
                                        fillResults.getOrNull(i).orEmpty()
                                    if (text.isNotBlank() &&
                                        !hasRomanLeak(text)
                                    ) {
                                        filled[index] = text
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            mlKitErr =
                                " MLKit异常:${e.javaClass.simpleName}"
                            logcat(LogPriority.WARN, e) {
                                "ML Kit online fill failed"
                            }
                        }
                        Triple(filled, missing, mlKitErr)
                    } finally {
                        heartbeat.cancel()
                    }
                }
            }
            val filled = onlineSegment.first
            val onlineMissing = onlineSegment.second
            val mlKitError = onlineSegment.third
            if (resultYielded) {
                recordDiagnostics("${onlineConfig.label}(后台让路,待重排)", true)
                return result(filled)
            }
            if (onlineMissing.isEmpty()) {
                recordDiagnostics(onlineConfig.label, false)
                return result(filled)
            }
            recordDiagnostics(
                if (onlineMissing.size < texts.size) {
                    "${onlineConfig.label}" +
                        "(部分${texts.size - onlineMissing.size}/${texts.size}" +
                        "补${onlineMissing.size}" +
                        (if (onlineError.isEmpty()) "" else ",$onlineError") +
                        ")"
                } else {
                    "MLKit(回退:联网失败:" +
                        onlineError.ifEmpty { "无结果" } + "$mlKitError)"
                },
                true,
            )
            return result(filled)
        }
        val remainingBudget = budgetMs - (System.currentTimeMillis() - startMs)
        val sakuraBudget = remainingBudget - FALLBACK_RESERVE_MS
        // p14 流式已出气泡保留：旧逻辑 Sakura 超时返回全空串，
        // 已逐气泡上屏的译文被整页丢弃退 ML Kit（密页实锤）。
        // 快照每份 partial，超时/异常时用最新快照打底。
        val partialSnapshot = java.util.concurrent.atomic.AtomicReference<List<String>>()
        var sakuraPreempted = false
        var sakuraFailureReason = ""
        var sakuraTruncationInfo = ""
        val sakuraResultsRaw = if (sakuraBudget < MIN_SAKURA_BUDGET_MS) {
            if (priority == TranslationPriority.Foreground) {
                sakura.markBudgetSkipped()
            }
            sakuraFailureReason = "预算不足"
            texts.map { "" }
        } else {
            try {
                val sakuraResult = withTimeoutOrNull(sakuraBudget) {
                    sakura.translate(
                        texts,
                        sakuraBudget,
                        priority = priority,
                        glossary = glossary,
                        onWaiting = onWaiting,
                        onStarted = { notifyStarted() },
                        onHeartbeat = onHeartbeat,
                    ) { partial ->
                        partialSnapshot.set(partial)
                        try { onPartial?.invoke(partial) } catch (e: Throwable) {
                            logcat(LogPriority.WARN, e) { "Partial callback failed" }
                        }
                    }
                }
                if (sakuraResult == null) {
                    sakuraFailureReason = "推理超时"
                    texts.map { "" }
                } else {
                    sakuraPreempted = sakuraResult.preempted
                    sakuraFailureReason = sakuraResult.failureReason
                    sakuraTruncationInfo = sakuraResult.truncationInfo
                    resultTiming = sakuraResult.timing
                    if (priority == TranslationPriority.Foreground &&
                        sakuraResult.timing.isNotEmpty()
                    ) {
                        lastSakuraTiming = sakuraResult.timing
                    }
                    sakuraResult.texts
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                sakuraFailureReason = "推理异常:${e.javaClass.simpleName}"
                logcat(LogPriority.WARN, e) { "Sakura translate failed, ML Kit fallback" }
                texts.map { "" }
            }
        }
        // 超时全空但流式已出部分：用快照打底，只补缺失气泡。
        val snapshot = partialSnapshot.get().orEmpty()
        val sakuraResults = sakuraResultsRaw.mapIndexed { index, text ->
            text.ifBlank { snapshot.getOrNull(index).orEmpty() }
        }
        // 罗马音泄漏（soko 类）按失败条目逐条回退，不上屏（p7）。
        val cleaned = sakuraResults.map {
            if (hasRomanLeak(it)) "" else it
        }
        val missing = cleaned.indices.filter { cleaned[it].isBlank() }
        // p15：被本页抢占/排队让路的后台（或翻走的旧页）
        // 直接带已出气泡返回，绝不转头 ML Kit 补译与本页
        // 抢 CPU/锁，也不写诊断全局连坐本页。
        if (sakuraPreempted) {
            logcat(LogPriority.INFO) {
                "Sakura preempted/yielded, skip ML Kit fill"
            }
            resultYielded = true
            recordDiagnostics("Sakura(被抢占,待重排)", true)
            return result(cleaned)
        }
        if (missing.isEmpty()) {
            recordDiagnostics("Sakura", false)
            return result(cleaned)
        }
        // p12 截断补译：n_predict 截断缺的气泡用 ML Kit 补上
        // （空白框比风格割裂更伤阅读）；非截断的部分交付仍
        // 留空不混排（采纳清单）。补译页标低质量入缓存重译。
        if (missing.size < texts.size) {
            val remainingMs = budgetMs - (System.currentTimeMillis() - startMs)
            val filled = cleaned.toMutableList()
            notifyStarted()
            try {
                val fillResults = withTimeoutOrNull(remainingMs.coerceIn(600L, FALLBACK_RESERVE_MS)) {
                    mlKitWithGlossary(missing.map { texts[it] }, priority, glossary)
                }
                if (fillResults != null) {
                    missing.forEachIndexed { i, index ->
                        val text = fillResults.getOrNull(i).orEmpty()
                        if (text.isNotBlank() && !hasRomanLeak(text)) filled[index] = text
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logcat(LogPriority.WARN, e) { "ML Kit truncation fill failed" }
            }
            recordDiagnostics(
                if (sakuraTruncationInfo.isNotEmpty()) {
                    "Sakura(${sakuraTruncationInfo}补${missing.size})"
                } else {
                    "Sakura(部分${texts.size - missing.size}/${texts.size}补${missing.size})"
                },
                true,
            )
            return result(filled)
        }
        // p14：部分交付不再留空（漏气泡日文上屏实锤 blocks8/10），
        // 缺失气泡一律 ML Kit 补并标低质量后台重译；整页无
        // Sakura 结果才整页 ML Kit 兜底（下方）。
        val remaining = budgetMs - (System.currentTimeMillis() - startMs)
        var mlKitError = ""
        // p15：Sakura 等锁超时退 ML Kit 时先报已开始，
        // 进度从排队不定式切到翻译中计数，不再假装 0%。
        notifyStarted()
        val fallback = try {
            withTimeoutOrNull(remaining.coerceIn(600L, FALLBACK_RESERVE_MS)) {
                mlKitWithGlossary(texts, priority, glossary)
            } ?: texts.map { "" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // p10：回退段异常此前直达整页 Failed 无诊断。
            mlKitError = " MLKit异常:${e.javaClass.simpleName}"
            logcat(LogPriority.WARN, e) { "ML Kit fallback translate failed" }
            texts.map { "" }
        }
        recordDiagnostics(
            "MLKit(回退:${sakuraFailureReason.ifEmpty { "Sakura无结果" }}$mlKitError)",
            true,
        )
        return result(fallback)
    }

    // p15：耗时只记本页结果（随 SakuraTranslateResult 返回），
    // 后台完成不覆盖本页诊断。
    @Volatile
    private var lastSakuraTiming: String = ""

    /** Sakura 最近一次本页分段耗时（诊断小字）。 */
    val sakuraTiming: String get() = lastSakuraTiming

    /**
     * Sakura 推理锁忙判定（预翻译跳过用，p15）。
     * p18：联网/ML Kit 模式不占 Sakura 锁，僵尸持锁
     * 不许挡预翻译。
     */
    /** p43 ML Kit 无 prompt：译后按术语表纠名（原文命中才替换）。 */
    private suspend fun mlKitWithGlossary(
        texts: List<String>,
        priority: TranslationPriority,
        glossary: List<GlossaryEntry>,
    ): List<String> = TranslationGlossaryStore.applyToMlKit(
        texts,
        mlKit.translate(texts, priority),
        glossary,
    )

    fun isBusy(): Boolean =
        choice == EngineChoice.Sakura && sakura.isInferenceBusy()

    /** p16 锁持有者诊断（排队/心跳文案与 trace 用）。 */
    fun holderInfo(): String =
        if (choice == EngineChoice.Sakura) {
            sakura.holderInfo()
        } else {
            "锁:非Sakura模式"
        }

    /**
     * 后台预载 Sakura（已下载才载，不触发下载）。
     * p18：仅 Sakura 模式预载，联网选中绝不预加载
     * （预载 warmup 占锁正是僵尸来源之一）。
     */
    fun preloadSakura() {
        if (!sakuraEnabled) return
        if (choice == EngineChoice.Sakura && sakura.isDownloaded()) sakura.preload()
    }

    /** 设置页下载按钮：按当前选择下对应模型。 */
    suspend fun downloadSelectedModel(): Boolean =
        if (choice == EngineChoice.Sakura) sakura.ensureModel() else mlKit.ensureModel()

    /** 当前 Sakura 模型名与占用（设置页显示）。 */
    fun sakuraModelInfo(): String = sakura.modelInfo()

    /** Sakura 下载进度（设置页显示），-1 = 未在下载。 */
    val sakuraDownloadProgress get() = sakura.downloadProgress

    companion object {
        /** 无外部预算时的默认总时长（管线正常走 translateWithBudget）。 */
        const val DEFAULT_BUDGET_MS = 32_000L

        /** 给 ML Kit 回退预留的时长，Sakura 不许吃掉。 */
        const val FALLBACK_RESERVE_MS = 1_800L

        /** Sakura 可用预算低于此直接 ML Kit，不白等。 */
        const val MIN_SAKURA_BUDGET_MS = 2_500L

        private const val PREFS_NAME = "manga_translation"
        private const val KEY_ENGINE = "translation_engine"
        private const val CHOICE_SAKURA = "sakura"
        private const val CHOICE_MLKIT = "mlkit"
        private const val CHOICE_INDEX = "index_translate"
        private const val CHOICE_CUSTOM = "custom_online"
        private const val KEY_RENDER_STYLE = "bubble_render_style"
        private const val STYLE_WHITE_BOX = "white_box"
        private const val STYLE_INPAINT = "inpaint"

        /** p44 联网自适应封顶：基础12s+每气泡1s，上限30s。 */
        const val ONLINE_BUDGET_BASE_MS = 12_000L
        const val ONLINE_BUDGET_PER_BUBBLE_MS = 1_000L
        const val ONLINE_BUDGET_MAX_MS = 30_000L

        fun onlineBudgetCapMs(bubbleCount: Int): Long =
            (ONLINE_BUDGET_BASE_MS +
                ONLINE_BUDGET_PER_BUBBLE_MS * bubbleCount.coerceAtLeast(0))
                .coerceAtMost(ONLINE_BUDGET_MAX_MS)

        /** 连续拉丁字母 ≥2 视为罗马音泄漏（UE Ku 也抓）。 */
        val ROMAN_LEAK_REGEX = Regex("[A-Za-z]{2,}")

        /** 常见拉丁短标识，判泄漏前先剔除。 */
        val LATIN_WHITELIST_REGEX = Regex("(?i)(?<![A-Za-z])(OK|NG|AI|H)(?![A-Za-z])")

        /** 整框罗马音判定：剔白名单后仍有拉丁串即泄漏。 */
        fun hasRomanLeak(text: String): Boolean =
            ROMAN_LEAK_REGEX.containsMatchIn(LATIN_WHITELIST_REGEX.replace(text, ""))
    }
}
