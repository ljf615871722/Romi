package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import logcat.LogPriority
import net.ladenthin.llama.LlamaModel
import net.ladenthin.llama.parameters.InferenceParameters
import net.ladenthin.llama.args.FlashAttn
import net.ladenthin.llama.args.LoadMode
import net.ladenthin.llama.parameters.ModelParameters
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * SakuraLLM 1.5B（Qwen2.5-1.5B 微调日译中）端侧翻译引擎。
 *
 * Boss 唯一要求：译文自然不生硬。ML Kit 逐句机翻做不到，Sakura 是
 * 轻小说/Galgame 领域微调模型，整页多气泡带上下文一次翻，人称和语气
 * 连贯。模型 CC BY-NC-SA 4.0（仅限非商用），不打包进 APK；默认构建
 * （未传 -Penable-sakura=true）关闭下载与推理入口。启用后首次 Wi-Fi
 * 下载约 1.26GB 到 app 私有目录，之后完全离线。
 *
 * 推理走 llama.cpp 的 Android AAR（net.ladenthin:llama-android，
 * Maven Central，arm64-v8a，consumer R8 规则随 AAR 分发）。
 * 注意 4.6.47 ORT 教训：app/proguard-rules.pro 仍显式 keep
 * net.ladenthin.llama.**，不只信 AAR 自带规则。
 *
 * 模型文件：官方仓库 SakuraLLM/Sakura-1.5B-Qwen2.5-v1.0-GGUF 只有
 * fp16（3.56GB，手机太重）；量化版用社区 imatrix Q5_K_S
 * （shing3232/Sakura-1.5B-Qwen2.5-v1.0-GGUF-IMX，1.26GB）。
 * 下载后校验文件大小 + GGUF 魔数；SHA-256 需首次实测后钉死
 * （见 NOTES 未验证项），校验不过删文件不加载。
 */
/**
 * p15 Sakura 单次调用结果：失败原因/截断/耗时随返回值走，
 * 不再靠 last* 全局字段传递——后台与本页并发时全局字段被
 * 后完成者覆盖，正是跨页诊断污染/误判回退原因的来源。
 * [preempted]=被本页抢占或排队让路，调用方不得再拿
 * ML Kit 补译与本页抢 CPU，也不得熔断连坐下一页。
 */
data class SakuraTranslateResult(
    val texts: List<String>,
    val preempted: Boolean = false,
    val failureReason: String = "",
    val truncationInfo: String = "",
    val timing: String = "",
)

@Inject
@SingleIn(AppScope::class)
class SakuraTranslationEngine(
    private val context: Context,
) : TranslationEngine {

    /** 下载进度 0..1，-1 = 未在下载。设置页显示用。 */
    private val mutableDownloadProgress = MutableStateFlow(-1f)
    val downloadProgress: StateFlow<Float> = mutableDownloadProgress

    @Volatile
    private var downloading = false

    private val inferenceMutex = Mutex()

    // p15 本页优先抢占（跨页实锤：预翻译/后台重译占锁，
    // 本页排队 0/5 卡 15s+）：登记等锁的本页数、当前持有者
    // 优先级与其截止时刻。本页到达时把后台/上一页持有者的
    // 截止缩到 now+宽限，streamComplete 在下一 token 块
    // 边界 break、迭代器 close 取消 native task 真停
    // （tMax 是生成开始时定的墙钟，改不了已在跑的生成，
    // 块边界截止才是现有真停机制）；排队中的后台见本页
    // 等锁立即放弃，不占 FIFO 队首饿死本页。
    private val foregroundWaiters = AtomicInteger(0)
    private val foregroundGeneration = AtomicLong(0L)

    @Volatile
    private var activePriority: TranslationPriority? = null
    private val activeDeadlineMs = AtomicLong(0L)

    @Volatile
    private var activePreempted = false

    // p16 持有者登记（真机：翻三页后排队 5s + 0/9 卡 14s+，
    // 抢占到底停没停、锁在谁手里、卡在预填还是生成全不可见）：
    // 登记持有者身份/阶段/起始/最近 token 块/块数，排队与
    // 生成心跳、诊断 trace 都带它，截图即可定案。
    private val holderSeq = AtomicLong(0L)
    private val activeHolderId = AtomicLong(0L)
    @Volatile
    private var activeHolderLabel = ""
    @Volatile
    private var activeStage = ""
    private val activeSinceMs = AtomicLong(0L)
    private val activeLastChunkMs = AtomicLong(0L)
    private val activeChunkCount = AtomicInteger(0)

    // p18 僵尸持有者：真机 native 生成卡死持锁 190~231s
    // （块27 距上块188~229s 截止早过 KV脏），看门狗只救
    // 等待中的本页，僵尸本身永不放锁，后续每页等锁超时
    // 白耗预算。超阈值强制熔断跳过：登记自动清、熔断续期
    // 直至锁真释放，绝不强行 unlock（僵尸 finally 还会再
    // unlock 一次，误放新持有者的锁致 native 并发）。
    private val zombieSinceMs = AtomicLong(0L)

    // p16 KV slot 脏标记：生成被抢占/截止 break、流异常、
    // 同步回退、停滞自救后，slot0 KV 里留着半截 prompt+
    // 输出；下一轮 cachePrompt 按公共前缀复用可能续写垃圾、
    // 解析零气泡整页 0%（翻几页后才犯与此吻合）。脏了下一
    // 轮关 cachePrompt 全量预填一次，自然 stop 后恢复复用。
    @Volatile
    private var slotKvDirty = false

    private fun registerHolder(label: String, stage: String): Long {
        zombieSinceMs.set(0L)
        val id = holderSeq.incrementAndGet()
        activeHolderId.set(id)
        activeHolderLabel = label
        activeStage = stage
        activeSinceMs.set(System.currentTimeMillis())
        activeLastChunkMs.set(0L)
        activeChunkCount.set(0)
        return id
    }

    private fun clearHolder(id: Long) {
        if (activeHolderId.compareAndSet(id, 0L)) {
            activeHolderLabel = ""
            activeStage = ""
            activeSinceMs.set(0L)
            activeLastChunkMs.set(0L)
            activeChunkCount.set(0)
        }
    }

    /**
     * p18 僵尸判定与强制熔断：持锁超 [ZOMBIE_HOLD_MS] 且
     * 块停滞/截止逾期超阈值，或登记已清但锁仍被占（僵尸
     * 未归），即熔断续期 + 登记自动清 + KV 标脏。锁真
     * 释放（僵尸 native 最终返回）后自动解除。
     */
    fun checkZombieHolder(): Boolean {
        if (!inferenceMutex.isLocked) {
            zombieSinceMs.set(0L)
            return false
        }
        val now = System.currentTimeMillis()
        val since = activeSinceMs.get()
        val heldMs = if (since > 0) now - since else Long.MAX_VALUE
        val lastChunk = activeLastChunkMs.get()
        val chunkStaleMs = if (lastChunk > 0) now - lastChunk else heldMs
        val deadline = activeDeadlineMs.get()
        val overdueMs = if (deadline > 0) now - deadline else 0L
        val zombie = zombieSinceMs.get() > 0 ||
            (heldMs > ZOMBIE_HOLD_MS &&
                (chunkStaleMs > ZOMBIE_STALE_MS ||
                    overdueMs > ZOMBIE_STALE_MS))
        if (!zombie) return false
        if (zombieSinceMs.get() == 0L) {
            zombieSinceMs.set(if (since > 0) since else now)
            logcat(LogPriority.WARN) {
                "Sakura zombie holder force-poisoned: ${holderInfoRaw(now)}"
            }
        }
        // 登记超时自动清（只清登记不清锁，见字段注释）。
        activeHolderId.set(0L)
        activeHolderLabel = ""
        activeStage = ""
        activeSinceMs.set(0L)
        activeLastChunkMs.set(0L)
        activeChunkCount.set(0)
        activePriority = null
        slotKvDirty = true
        inferencePoisoned = true
        poisonedUntilMs = now + ZOMBIE_POISON_MS
        return true
    }

    private fun holderInfoRaw(now: Long): String {
        val held = if (activeSinceMs.get() > 0) {
            (now - activeSinceMs.get()) / 100 / 10.0
        } else {
            0.0
        }
        return "锁:${activeHolderLabel.ifEmpty { "未知" }}·" +
            "${activeStage.ifEmpty { "?" }} 已持${held}s " +
            "块${activeChunkCount.get()}"
    }

    /** 锁持有者一行诊断：谁·阶段·已持·块数·距上块·截止剩。 */
    fun holderInfo(): String {
        if (!inferenceMutex.isLocked) return "锁:空闲"
        if (checkZombieHolder()) {
            val held = (System.currentTimeMillis() - zombieSinceMs.get()) /
                100 / 10.0
            return "锁:僵尸已熔断跳过 已持${held}s KV脏"
        }
        val now = System.currentTimeMillis()
        val held = if (activeSinceMs.get() > 0) {
            (now - activeSinceMs.get()) / 100 / 10.0
        } else {
            0.0
        }
        val sinceChunk = if (activeLastChunkMs.get() > 0) {
            " 距上块${(now - activeLastChunkMs.get()) / 100 / 10.0}s"
        } else {
            " 未出块"
        }
        val left = if (activeDeadlineMs.get() > 0) {
            " 截止剩${(activeDeadlineMs.get() - now) / 100 / 10.0}s"
        } else {
            ""
        }
        return "锁:${activeHolderLabel.ifEmpty { "未知" }}·" +
            "${activeStage.ifEmpty { "?" }} 已持${held}s " +
            "块${activeChunkCount.get()}$sinceChunk$left" +
            (if (slotKvDirty) " KV脏" else "")
    }

    /** Sakura 推理锁是否被占（预翻译忙判定用，p15）。 */
    fun isInferenceBusy(): Boolean = inferenceMutex.isLocked

    /** 本页到达：缩短当前持有者截止，令其在块边界真停让路。 */
    private fun preemptActiveHolder() {
        if (activePriority == null) return
        val graceDeadline = System.currentTimeMillis() + PREEMPT_GRACE_MS
        while (true) {
            val current = activeDeadlineMs.get()
            if (current in 1..graceDeadline) break
            if (activeDeadlineMs.compareAndSet(current, graceDeadline)) break
        }
        activePreempted = true
    }

    /**
     * 熔断标记：一次推理超时后置 true，后续直接回退 ML Kit，
     * 不再排队等可能卡死的 native 调用（真机实锤：全局转圈）。
     * 后台 native 若最终返回，自动解除熔断。
     */
    @Volatile
    private var inferencePoisoned = false

    /** 熔断到期时刻：过期自动重试，不永久退 ML Kit（p7）。 */
    @Volatile
    private var poisonedUntilMs = 0L

    /** 最近一次没跑上/失败原因，进诊断小字定位（p7）。 */
    @Volatile
    var lastFailureReason: String = ""
        private set

    /**
     * 最近一次分段耗时（p8，Boss 要先搞清慢在哪）：等锁/加载/
     * 生成分开，生成段带输入输出字数估 tok/s。诊断小字显示，
     * 一眼区分等锁、冷加载、prefill+生成慢。
     */
    @Volatile
    var lastTiming: String = ""
        private set

    /**
     * p12 n_predict 截断检测：最近一次生成是否疑似被上限截断
     * （未自然 stop 且解析缺气泡，或生成块数逼近 n_predict）。
     * Composite 见截断时缺失气泡 ML Kit 补，不留空白框；
     * 诊断小字标「截断x/y」。旧代码无 finish 检测，满页
     * 末气泡空白无诊断（大肥鱼条12）。
     */
    @Volatile
    var lastTruncated: Boolean = false
        private set

    @Volatile
    var lastTruncationInfo: String = ""
        private set

    private fun isPoisoned(): Boolean {
        if (!inferencePoisoned) return false
        if (System.currentTimeMillis() >= poisonedUntilMs) {
            inferencePoisoned = false
            return false
        }
        return true
    }

    /** 推理跑在独立 scope，超时取消等待但不假装能停 native。 */
    private val inferenceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var model: LlamaModel? = null

    private val modelFile: File
        get() = File(context.filesDir, "sakura/$MODEL_FILE_NAME")

    override suspend fun modelState(): TranslationEngine.ModelState {
        if (!BuildConfig.SAKURA_ENABLED) return TranslationEngine.ModelState.Unavailable
        if (downloading) return TranslationEngine.ModelState.Downloading
        if (isModelReady()) return TranslationEngine.ModelState.Downloaded
        return if (isWifiConnected()) {
            TranslationEngine.ModelState.NotDownloaded
        } else {
            TranslationEngine.ModelState.NeedsWifi
        }
    }

    override suspend fun ensureModel(): Boolean {
        if (!BuildConfig.SAKURA_ENABLED) return false
        if (isModelReady()) return true
        if (!isWifiConnected()) return false
        return downloadModel()
    }

    /**
     * 整页编号批量翻译。解析不到的气泡返回原文占位，
     * 由 [CompositeTranslationEngine] 逐条回退 ML Kit
     * （这里无法区分「译文恰好等于原文」与失败，故失败条目
     * 用空串标记，复合引擎见空串即回退）。
     */
    override suspend fun translate(texts: List<String>): List<String> {
        if (!BuildConfig.SAKURA_ENABLED) return List(texts.size) { "" }
        return translate(texts, LOCK_WAIT_MS + INFERENCE_TIMEOUT_MS).texts
    }

    /** 预算不足被上层跳过时标明原因，进诊断小字。 */
    fun markBudgetSkipped() {
        lastFailureReason = "预算不足"
    }

    /**
     * p8 预算制：[budgetMs] 含等锁+全部推理。等锁最多占预算 1/3
     * （上限 2s，旧 3.5s 把推理挤没）；整页按气泡数/字数分块，
     * 预算耗尽时已完成块保留、剩余空串回退 ML Kit，部分出结果
     * 不整页失败。
     */
    suspend fun translate(
        texts: List<String>,
        budgetMs: Long,
        priority: TranslationPriority = TranslationPriority.Foreground,
        glossary: List<GlossaryEntry> = emptyList(),
        onWaiting: (() -> Unit)? = null,
        onStarted: (() -> Unit)? = null,
        onHeartbeat: ((String) -> Unit)? = null,
        onPartial: ((List<String>) -> Unit)? = null,
    ): SakuraTranslateResult {
        val startMs = System.currentTimeMillis()
        if (!BuildConfig.SAKURA_ENABLED) {
            return SakuraTranslateResult(
                texts = List(texts.size) { "" },
                failureReason = "当前构建未启用 Sakura 模型",
            )
        }
        if (texts.isEmpty()) return SakuraTranslateResult(texts)
        // p15：本页登记世代并抢占当前持有者（后台预翻译/
        // 后台重译，或已翻走的上一页）。取消协程停不掉
        // native 生成，缩短截止才是真停；旧逻辑只 cancel
        // job，native 照跑占锁到预算耗尽，本页只能排队。
        val myGeneration = if (priority == TranslationPriority.Foreground) {
            foregroundGeneration.incrementAndGet()
        } else {
            0L
        }
        if (priority == TranslationPriority.Foreground) {
            preemptActiveHolder()
        }
        // p18：僵尸持锁直接熔断返回，不等锁白耗预算。
        if (checkZombieHolder()) {
            if (priority == TranslationPriority.Foreground) {
                lastFailureReason = "僵尸熔断"
            }
            return SakuraTranslateResult(
                texts.map { "" },
                failureReason = "僵尸熔断",
            )
        }
        if (!isModelReady()) {
            if (priority == TranslationPriority.Foreground) {
                lastFailureReason = "模型未下载"
            }
            return SakuraTranslateResult(
                texts.map { "" },
                failureReason = "模型未下载",
            )
        }
        if (isPoisoned()) {
            if (priority == TranslationPriority.Foreground) {
                lastFailureReason = "熔断中"
            }
            return SakuraTranslateResult(
                texts.map { "" },
                failureReason = "熔断中",
            )
        }
        // p15：后台见本页在等锁/生成中直接让路，不进排队。
        if (priority == TranslationPriority.Background &&
            (foregroundWaiters.get() > 0 ||
                activePriority == TranslationPriority.Foreground)
        ) {
            return SakuraTranslateResult(
                texts.map { "" },
                preempted = true,
                failureReason = "让路本页",
            )
        }
        // p7：等锁而不是 tryLock 立退。预载占锁加载模型时旧逻辑
        // 直接退 ML Kit 出生硬译文（真机彩页实锤）；等预载/上一页
        // 推理结束（上限 LOCK_WAIT）再跑 Sakura，Boss 只要自然。
        // 等不到才退 ML Kit 并标明原因。
        // p15 等锁预算：本页等抢占宽限+生成收尾，给到预算
        // 一半（上限 4s）；后台维持旧上限且见本页立即让路。
        // 轮询 tryLock 而非 Mutex.lock FIFO 排队：后台排在
        // 本页前面时旧逻辑本页只能等它整页生成完。
        val lockWait = if (priority == TranslationPriority.Foreground) {
            minOf(FOREGROUND_LOCK_WAIT_MS, (budgetMs / 2).coerceAtLeast(300L))
        } else {
            minOf(LOCK_WAIT_MS, (budgetMs / 3).coerceAtLeast(300L))
        }
        val lockStart = System.currentTimeMillis()
        if (priority == TranslationPriority.Foreground) {
            foregroundWaiters.incrementAndGet()
            // 登记等锁后再抢占一次，堵住持有者刚登记的窗口。
            preemptActiveHolder()
        }
        var locked = false
        var yielded = false
        var lastWaitingNotifyMs = 0L
        try {
            while (true) {
                if (priority == TranslationPriority.Background &&
                    (foregroundWaiters.get() > 0 ||
                        activePriority == TranslationPriority.Foreground)
                ) {
                    yielded = true
                    break
                }
                if (priority == TranslationPriority.Foreground &&
                    myGeneration < foregroundGeneration.get()
                ) {
                    // 已有更新的本页到达，本调用是翻走的旧页。
                    yielded = true
                    break
                }
                if (inferenceMutex.tryLock()) {
                    locked = true
                    break
                }
                if (System.currentTimeMillis() - lockStart >= lockWait) break
                // p16：排队心跳每秒重报，文案带最新持有者
                // （谁占锁/卡在哪段），不再只报一次干等。
                val nowWaitMs = System.currentTimeMillis()
                if (nowWaitMs - lastWaitingNotifyMs >= 1_000L) {
                    lastWaitingNotifyMs = nowWaitMs
                    try {
                        onWaiting?.invoke()
                    } catch (e: Throwable) {
                        logcat(LogPriority.WARN, e) {
                            "Sakura waiting callback failed"
                        }
                    }
                }
                delay(50L)
            }
        } finally {
            if (priority == TranslationPriority.Foreground) {
                foregroundWaiters.decrementAndGet()
            }
        }
        val lockWaitMs = System.currentTimeMillis() - lockStart
        if (!locked) {
            if (yielded) {
                // 让路/被新页取代：不写全局诊断、不熔断，
                // 调用方也不许 ML Kit 补译抢本页 CPU。
                return SakuraTranslateResult(
                    texts.map { "" },
                    preempted = true,
                    failureReason = "让路本页",
                )
            }
            if (priority == TranslationPriority.Foreground) {
                lastTiming = "锁${lockWaitMs / 100 / 10.0}s超时"
                lastFailureReason = "忙(等锁超时)"
            }
            logcat(LogPriority.WARN) { "Sakura busy, ML Kit fallback" }
            return SakuraTranslateResult(
                texts.map { "" },
                failureReason = "忙(等锁超时)",
            )
        }
        val deadlineMs = startMs + budgetMs
        // 登记持有者（先登记再复查让路，堵竞态窗口）：
        // 后台抢到锁瞬间本页刚开始等，立刻放锁让路；
        // 本页抢到锁时已有更新本页，同样放锁。
        activePriority = priority
        activeDeadlineMs.set(deadlineMs)
        activePreempted = false
        val myHolderId = registerHolder(
            if (priority == TranslationPriority.Foreground) "本页" else "后台",
            "加载模型",
        )
        if ((priority == TranslationPriority.Background &&
                foregroundWaiters.get() > 0) ||
            (priority == TranslationPriority.Foreground &&
                myGeneration < foregroundGeneration.get())
        ) {
            activePriority = null
            activeDeadlineMs.set(0L)
            clearHolder(myHolderId)
            inferenceMutex.unlock()
            return SakuraTranslateResult(
                texts.map { "" },
                preempted = true,
                failureReason = "让路本页",
            )
        }
        // 全局诊断只在持锁后重置，排队者不许清掉持有者的
        // 诊断（跨页污染）；结果另随返回值传递。
        lastFailureReason = ""
        lastTruncated = false
        lastTruncationInfo = ""
        try {
            onStarted?.invoke()
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura started callback failed" }
        }
        // p14 超时保留已解析气泡：result 提到 deferred 外，
        // 超时快照返回，不再全空串整页退 ML Kit。
        val sharedResult = java.util.concurrent.atomic.AtomicReference(
            MutableList(texts.size) { "" },
        )
        val deferred = inferenceScope.async {
            try {
                val loadStart = System.currentTimeMillis()
                val llama = loadModel() ?: return@async SakuraTranslateResult(
                    texts.map { "" },
                    failureReason = "模型加载失败",
                )
                // p9：翻译路径不再 warmup。旧逻辑首翻现付 dummy
                // 32 token（约 1.5-3s）才开始真推理，真机等锁 2s
                // 超时+推理超时的直接推手；真推理本身即预热。
                // warmup 只保留在空闲预载（preload）里。
                val loadMs = System.currentTimeMillis() - loadStart
                activeStage = "预填/生成"
                val result = sharedResult.get()
                // p14优化：流式每 token 回调旧逻辑每块都全量解析+
                // 整页重绘（source.copy 全页），与 decode 抢带宽/CPU。
                // 节流：气泡数增加立即上屏，同气泡内文字增长
                // 最多 200ms 刷一次；共享结果仍每块同步（超时带走）。
                var lastEmitMs = 0L
                var lastEmitBubbles = -1
                var lastEmitSnapshot: List<String>? = null
                val chunks = chunkIndices(texts)
                var genMs = 0L
                var outChars = 0
                var doneChunks = 0
                for (chunk in chunks) {
                    // p15：被本页抢占就停在块边界，已出气泡
                    // 带走（部分交付），不继续占锁生成剩余块。
                    if (activePreempted) {
                        if (lastFailureReason.isEmpty()) {
                            lastFailureReason = "被本页抢占"
                        }
                        break
                    }
                    // 预算不够跑下一块就停，已完成块照常返回（部分降级）。
                    // 截止取 min(自身预算, 抢占缩短后的截止)。
                    val effectiveDeadlineMs = minOf(
                        deadlineMs,
                        activeDeadlineMs.get().takeIf { it > 0 } ?: deadlineMs,
                    )
                    if (System.currentTimeMillis() > effectiveDeadlineMs - MIN_CHUNK_MS &&
                        result.any { it.isNotBlank() }
                    ) {
                        lastFailureReason =
                            if (activePreempted) "被本页抢占" else "部分超时"
                        break
                    }
                    val chunkTexts = chunk.map { texts[it] }
                    val prompt = SakuraPrompt.buildPrompt(chunkTexts, glossary)
                    val chunkBudgetMs = (effectiveDeadlineMs - System.currentTimeMillis())
                        .coerceAtLeast(500L)
                    val nPredict = maxPredictTokens(chunkTexts)
                    val params = InferenceParameters(prompt)
                        .withTemperature(0.1f)
                        .withTopP(0.3f)
                        .withNPredict(nPredict)
                        .withStopStrings("<|im_end|>", "<|endoftext|>")
                        // p9：复用 slot KV 前缀（每页共享 system 前缀，
                        // 此前一个 cache 开关没开）；native 墙钟真停，
                        // 不再超时后 native 照跑占锁。
                        // p16：KV 脏（上轮被抢占/异常半截生成）
                        // 时关前缀复用全量预填，防续写垃圾零气泡。
                        .withCachePrompt(!slotKvDirty)
                        .withSlotId(0)
                        .withTMaxPredictMs(chunkBudgetMs.toInt())
                    val genStart = System.currentTimeMillis()
                    // p9 流式：generate 迭代器逐块收，解析出完整
                    // 气泡即回调上屏；块边界查 deadline 主动停，
                    // 已生成部分保留（部分交付），不整页等完。
                    val streamResult = streamComplete(
                        llama,
                        params,
                        prompt,
                        // p15：截止动态读取，本页抢占缩短后
                        // 下一 token 块边界即 break 真停。
                        {
                            minOf(
                                deadlineMs,
                                activeDeadlineMs.get().takeIf { it > 0 }
                                    ?: deadlineMs,
                            )
                        },
                    ) { partial ->
                        // p16：块到达登记（停滞看门狗/持有者诊断
                        // 靠它区分预填无块与生成中无气泡）。
                        activeLastChunkMs.set(System.currentTimeMillis())
                        activeChunkCount.incrementAndGet()
                        // p10：上屏回调（渲染）异常不能杀推理。
                        try {
                        // p16：共享结果更新不再绑 onPartial——后台
                        // 无上屏回调时旧逻辑 sharedResult 永远空，
                        // 超时/抢占带不走已出气泡。
                        run {
                            val parsedPartial =
                                SakuraPrompt.parseOutput(partial, chunkTexts.size)
                            val snapshot = result.toMutableList()
                            chunk.forEachIndexed { i, index ->
                                parsedPartial.getOrNull(i)?.let {
                                    snapshot[index] = it
                                    // p14 同步写共享结果：单块流式
                                    // 中途超时也能带走已出气泡。
                                    result[index] = it
                                }
                            }
                            val bubbles = snapshot.count { it.isNotBlank() }
                            val nowMs = System.currentTimeMillis()
                            if (bubbles > 0 && snapshot != lastEmitSnapshot &&
                                (bubbles != lastEmitBubbles || nowMs - lastEmitMs >= 200L)
                            ) {
                                lastEmitMs = nowMs
                                lastEmitBubbles = bubbles
                                lastEmitSnapshot = snapshot
                                onPartial?.invoke(snapshot)
                            }
                        }
                        } catch (e: Throwable) {
                            logcat(LogPriority.WARN, e) { "Sakura partial callback failed" }
                        }
                    }
                    genMs += System.currentTimeMillis() - genStart
                    // p16：非自然 stop（抢占/截止 break、流异常、
                    // 同步回退）后 slot KV 半截，标脏下一轮不复用；
                    // 自然 stop 说明 KV 完整，恢复前缀复用。
                    slotKvDirty = !streamResult.stoppedNaturally
                    val output = streamResult.text
                    outChars += output.length
                    doneChunks++
                    val parsed = SakuraPrompt.parseOutput(output, chunkTexts.size)
                    chunk.forEachIndexed { i, index ->
                        result[index] = parsed.getOrNull(i) ?: ""
                    }
                    // p12 截断判定：未自然 stop（deadline break /
                    // tMax 停 / 流中断）且解析缺气泡，或生成块数
                    // 逼近 n_predict 上限（≥95%）且缺气泡。
                    val missingInChunk = parsed.count { it.isNullOrBlank() }
                    val nearLimit = streamResult.chunks >= nPredict * 95 / 100
                    if (missingInChunk > 0 &&
                        (!streamResult.stoppedNaturally || nearLimit)
                    ) {
                        lastTruncated = true
                        lastTruncationInfo =
                            "截断$missingInChunk/${chunkTexts.size}" +
                            "(块${streamResult.chunks}/$nPredict" +
                            if (streamResult.stoppedNaturally) " stop)" else " 未stop)"
                        if (lastFailureReason.isEmpty()) {
                            lastFailureReason = lastTruncationInfo
                        }
                        logcat(LogPriority.WARN) {
                            "Sakura truncation suspected: $lastTruncationInfo"
                        }
                    }
                }
                if (result.all { it.isBlank() } && lastFailureReason.isEmpty()) {
                    lastFailureReason = "输出解析空"
                }
                // p9 线程自适应：decode 带宽瓶颈，6 线程争抢可能
                // 反慢。实测生成速率过低时下次加载降 4 线程
                // （持久化，只降不升防震荡），诊断标当前线程数。
                maybeDowngradeThreads(genMs, outChars)
                lastTiming = "锁${lockWaitMs / 100 / 10.0} 载${loadMs / 100 / 10.0} " +
                    "生${genMs / 100 / 10.0}s 字${texts.sumOf { it.length }}→$outChars " +
                    "块$doneChunks/${chunks.size} 线程$loadedThreads" +
                    if (lastTruncationInfo.isEmpty()) "" else " $lastTruncationInfo"
                SakuraTranslateResult(
                    texts = result,
                    preempted = activePreempted,
                    failureReason = lastFailureReason,
                    truncationInfo = lastTruncationInfo,
                    timing = lastTiming,
                )
            } catch (e: Throwable) {
                lastFailureReason = "推理异常:${e.javaClass.simpleName}"
                logcat(LogPriority.WARN, e) { "Sakura inference failed" }
                SakuraTranslateResult(
                    texts.map { "" },
                    preempted = activePreempted,
                    failureReason = lastFailureReason,
                )
            } finally {
                // 先清持有者登记再放锁，防新持有者登记被旧
                // finally 清掉（跨页状态污染）。
                activePriority = null
                activeDeadlineMs.set(0L)
                activePreempted = false
                clearHolder(myHolderId)
                inferenceMutex.unlock()
                // native 最终返回（哪怕超时后）说明没真卡死，解除熔断。
                inferencePoisoned = false
            }
        }
        // p16 停滞看门狗（真机：0/9 卡 14s+ 无进展）：等
        // deferred 时每 500ms 查块到达。首块超阈值（预填卡/
        // native slot 被僵尸任务占）、块间停滞、或块很多却
        // 解析零气泡（KV 续写垃圾），本页立即自救：缩短截止
        // 令其块边界真停、标 KV 脏、带已出气泡返回，Composite
        // ML Kit 补齐标低质量——不再陪卡到预算/UI 超时。
        // 后台不停滞自救（被抢占机制管），只等自身截止。
        var stallReason = ""
        val awaitStartMs = System.currentTimeMillis()
        // p17 气泡进度停滞：3/9 后块细流（复读/慢 token）时
        // 块间停滞永不触发、气泡数不再涨，看门狗假装正常直至
        // UI 超时。气泡数停涨超阈值即自救部分交付。
        var lastBubbleCount = 0
        var lastBubbleMs = awaitStartMs
        var lastHeartbeatMs = 0L
        val deferredResult = try {
            var result: SakuraTranslateResult? = null
            while (result == null) {
                result = withTimeoutOrNull(500L) { deferred.await() }
                if (result != null) break
                val nowMs = System.currentTimeMillis()
                if (nowMs >= deadlineMs) break
                // 生成心跳：0 气泡期也报阶段/块数/已等，不假装 0%。
                if (onHeartbeat != null && nowMs - lastHeartbeatMs >= 1_000L) {
                    lastHeartbeatMs = nowMs
                    try {
                        onHeartbeat(holderInfo())
                    } catch (e: Throwable) {
                        logcat(LogPriority.WARN, e) {
                            "Sakura heartbeat callback failed"
                        }
                    }
                }
                if (priority != TranslationPriority.Foreground) continue
                val chunks = activeChunkCount.get()
                val lastChunk = activeLastChunkMs.get()
                val parsedBubbles = sharedResult.get().count { it.isNotBlank() }
                if (parsedBubbles > lastBubbleCount) {
                    lastBubbleCount = parsedBubbles
                    lastBubbleMs = nowMs
                }
                stallReason = when {
                    parsedBubbles in 1 until texts.size &&
                        nowMs - lastBubbleMs > BUBBLE_STALL_MS ->
                        "生成停滞(气泡$parsedBubbles/${texts.size}停涨${(nowMs - lastBubbleMs) / 1000}s)" 
                    chunks == 0 &&
                        nowMs - awaitStartMs > FIRST_CHUNK_STALL_MS ->
                        "生成停滞(首块${(nowMs - awaitStartMs) / 1000}s未到)"
                    chunks > 0 && lastChunk > 0 &&
                        nowMs - lastChunk > CHUNK_STALL_MS ->
                        "生成停滞(块间${(nowMs - lastChunk) / 1000}s)"
                    chunks >= GARBAGE_CHUNK_LIMIT && parsedBubbles == 0 ->
                        "生成停滞(块${chunks}零气泡)"
                    else -> ""
                }
                if (stallReason.isNotEmpty()) break
            }
            result
        } catch (e: CancellationException) {
            throw e
        }
        return try {
            deferredResult
                ?: run {
                    if (stallReason.isNotEmpty()) {
                        // 自救真停：截止缩到现在，下一块边界 break；
                        // KV 半截标脏；零产出短熔断防下一页再排队
                        // 陪僵尸（熔断期直接 ML Kit，native 自行收尾）。
                        activeDeadlineMs.set(System.currentTimeMillis())
                        slotKvDirty = true
                        if (sharedResult.get().all { it.isBlank() }) {
                            inferencePoisoned = true
                            poisonedUntilMs =
                                System.currentTimeMillis() + STALL_POISON_MS
                        }
                        lastFailureReason = stallReason
                        logcat(LogPriority.WARN) {
                            "Sakura stall rescue: $stallReason ${holderInfo()}"
                        }
                        return SakuraTranslateResult(
                            texts = sharedResult.get().toList(),
                            failureReason = stallReason,
                            truncationInfo = lastTruncationInfo,
                        )
                    }
                    // 超时：模型可能复读生成到上限或 native 卡住。
                    // 熔断 Sakura，本页逐条回退 ML Kit，绝不无限转圈。
                    // 已流式出气泡说明 native 在正常生成、tMax
                    // 会真停，不熔断连累下一页；零产出才熔断。
                    // p15：后台超时不熔断——熔断是跨页状态，
                    // 后台一次卡住连坐本页 20s 退 ML Kit 正是
                    // 「后面出错」链之一；只有本页超时才熔断。
                    if (priority == TranslationPriority.Foreground &&
                        sharedResult.get().all { it.isBlank() }
                    ) {
                        inferencePoisoned = true
                        poisonedUntilMs = System.currentTimeMillis() + POISON_MS
                    }
                    if (priority == TranslationPriority.Foreground) {
                        lastFailureReason = "推理超时"
                    }
                    logcat(LogPriority.WARN) {
                        "Sakura inference timeout budget=${budgetMs}ms, circuit open"
                    }
                    SakuraTranslateResult(
                        texts = sharedResult.get().toList(),
                        preempted = activePreempted,
                        failureReason = "推理超时",
                        truncationInfo = lastTruncationInfo,
                    )
                }
        } catch (e: CancellationException) {
            // 用户翻页/退出取消等待；native 后台继续，锁由 finally 释放，
            // 期间新请求 tryLock 失败走 ML Kit，不死锁。
            throw e
        }
    }

    /**
     * 流式生成攒全文：每块回调累计文本（调用方解析完整气泡
     * 上屏），deadline 到在块边界 break，use close 取消 native
     * task。generate 抛错时回退同步 complete 一次（API 兼容兜底）。
     */
    /** 流式结果：全文 + 生成块数（近似 token）+ 是否自然 stop。 */
    private data class StreamResult(
        val text: String,
        val chunks: Int,
        val stoppedNaturally: Boolean,
    )

    private fun streamComplete(
        llama: LlamaModel,
        params: InferenceParameters,
        prompt: String,
        deadlineMs: () -> Long,
        onChunk: (String) -> Unit,
    ): StreamResult {
        val sb = StringBuilder()
        var chunks = 0
        var stoppedNaturally = false
        try {
            llama.generate(params).use { iterable ->
                for (out in iterable) {
                    chunks++
                    sb.append(out.text)
                    onChunk(sb.toString())
                    if (out.stop) {
                        stoppedNaturally = true
                        break
                    }
                    if (System.currentTimeMillis() > deadlineMs()) break
                }
            }
        } catch (e: Throwable) {
            if (sb.isEmpty()) {
                logcat(LogPriority.WARN, e) { "Sakura stream failed, sync fallback" }
                // p10：回退用素参数（不带 cachePrompt/slot/tMax），
                // 若正是新参数致 native 抛错，同参重试必再失败。
                // p16：同步回退此前无 tMax 无截止检查，native
                // 卡住即无限占锁（抢占真停盲区）。加墙钟上限
                // （剩余预算封顶 4s）+ 关 KV 复用。
                activeStage = "同步回退"
                val plain = InferenceParameters(prompt)
                    .withTemperature(0.1f)
                    .withTopP(0.3f)
                    .withNPredict(512)
                    .withStopStrings("<|im_end|>", "<|endoftext|>")
                    .withCachePrompt(false)
                    .withTMaxPredictMs(
                        (deadlineMs() - System.currentTimeMillis())
                            .coerceIn(500L, 4_000L).toInt(),
                    )
                val text = llama.complete(plain)
                // 同步回退无 stop 信息：按未自然 stop 记，截断
                // 判定再结合缺气泡，不单独误报。
                return StreamResult(text, chunks, stoppedNaturally = false)
            }
            logcat(LogPriority.WARN, e) { "Sakura stream interrupted, keep partial" }
        }
        return StreamResult(sb.toString(), chunks, stoppedNaturally)
    }

    /**
     * p8 收紧：中文译文 token 数约 ≤ 日文字数，旧下限 256 让
     * 复读跑满 256 token（约 15 tok/s 时 17 秒）必超时。按
     * 字数 1.2 倍 + 每气泡编号余量，下限 96 上限 640。
     */
    private fun maxPredictTokens(texts: List<String>): Int =
        (texts.sumOf { it.length } * 3 / 2 + texts.size * 10 + 48)
            .coerceIn(128, 768)

    /** 分块：每块 ≤10 气泡且 ≤220 字，块间可部分降级。 */
    private fun chunkIndices(texts: List<String>): List<List<Int>> {
        // 三方讨论采纳：≤15 气泡整页一次（上下文连贯、decode 总量不变），
        // 超长页才分块保部分交付。流式上屏/预翻译下一页留 p9。
        if (texts.size <= WHOLE_PAGE_MAX_BLOCKS &&
            texts.sumOf { it.length } <= MAX_WHOLE_PAGE_CHARS
        ) return listOf(texts.indices.toList())
        val chunks = mutableListOf<List<Int>>()
        var current = mutableListOf<Int>()
        var chars = 0
        texts.forEachIndexed { index, text ->
            if (current.isNotEmpty() &&
                (current.size >= MAX_CHUNK_BLOCKS || chars + text.length > MAX_CHUNK_CHARS)
            ) {
                chunks += current
                current = mutableListOf()
                chars = 0
            }
            current += index
            chars += text.length
        }
        if (current.isNotEmpty()) chunks += current
        return chunks
    }

    private fun loadModel(): LlamaModel? {
        model?.let { return it }
        return try {
            // p8 线程实锤：旧代码没设线程数，走 llama.cpp 默认
            // （按硬件并发数开满，含调度开销且与 OCR 线程抢核）。
            // decode 是内存带宽瓶颈（Q5_K_S 每 token 读约 1.26GB
            // 权重），4 线程足够喂满带宽；prefill 是计算瓶颈给 6。
            // ctx 1536（p14优化落地旧注释意图）：整页 prompt+输出
            // 约 600-900 token，KV 减 1/4；超长页 chunkIndices
            // 按字数分块保不溢出。
            loadedThreads = preferredThreads()
            val params = ModelParameters()
                .setModel(modelFile.absolutePath)
                .setCtxSize(1536)
                .setThreads(loadedThreads)
                .setThreadsBatch(8)
                .setBatchSize(512)
                .setFlashAttn(FlashAttn.AUTO)
                .setLoadMode(LoadMode.MMAP)
            LlamaModel(params).also { model = it }
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura model load failed" }
            null
        }
    }

    /**
     * 后台预载模型（p6）：缓存命中秒出时模型还没加载，
     * 下一页实时翻译要现付 1.26GB 加载+ctx 分配的几秒。
     * 预载与推理共用 inferenceMutex（tryLock，忙则跳过），
     * 不阻塞当前页。loadModel 内部已缓存，重复调用无成本。
     */
    @Volatile
    private var warmedUp = false

    /**
     * warmup（采纳清单）：mmap 首翻有 1-3s 页故障尖峰，加载后
     * dummy 推理 32 token 预热。调用方须持 inferenceMutex。
     */
    private fun warmup(llama: LlamaModel) {
        if (warmedUp) return
        warmedUp = true
        try {
            llama.complete(
                InferenceParameters(SakuraPrompt.buildPrompt(listOf("テスト")))
                    .withTemperature(0.1f)
                    .withTopP(0.3f)
                    .withNPredict(16)
                    .withStopStrings("<|im_end|>", "<|endoftext|>")
                    // p14优化：warmup 带 cachePrompt/slot0，
                    // system 前缀 KV 留在 slot，首翻 prefill 只付
                    // 气泡部分（旧 warmup 素参数不留前缀）。
                    .withCachePrompt(!slotKvDirty)
                    .withSlotId(0)
                    // p16：预热同步 complete 此前无墙钟上限，
                    // 本页抢占停不掉它只能干等；封顶 3s。
                    .withTMaxPredictMs(3_000),
            )
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura warmup failed" }
        }
    }

    /** 当前模型名与占用（设置页显示）；旧模型占用一并报。 */
    fun modelInfo(): String {
        if (!BuildConfig.SAKURA_ENABLED) return "当前构建未启用（CC BY-NC-SA 4.0 仅限非商用）"
        val cur = if (modelFile.isFile) modelFile.length() else 0L
        val old = OLD_MODEL_FILE_NAMES.sumOf { name ->
            File(modelFile.parentFile, name).let { if (it.isFile) it.length() else 0L }
        }
        val base = "$MODEL_LABEL · ${cur / 1024 / 1024}MB"
        return if (old > 0) "$base（旧模型待清理 ${old / 1024 / 1024}MB）" else base
    }

    /**
     * 旧模型留存定案（Boss 问）：换新模型时旧的先留作回退，
     * 新模型下载校验成功且首次推理成功后自动删除旧模型释放
     * 空间。本版 Q4_K_M 无可靠同源保留 Q5（见 NOTES），机制
     * 先行：将来换模把旧文件名填入 OLD_MODEL_FILE_NAMES 即可。
     */
    private fun cleanupOldModelsAfterFirstSuccess() {
        for (name in OLD_MODEL_FILE_NAMES) {
            for (suffix in listOf("", ".part")) {
                val f = File(modelFile.parentFile, name + suffix)
                if (f.isFile && f.delete()) {
                    logcat(LogPriority.INFO) { "Sakura old model deleted: $name$suffix" }
                }
            }
        }
    }

    @Volatile
    private var loadedThreads = 6

    private fun preferredThreads(): Int =
        context.getSharedPreferences("manga_translation", Context.MODE_PRIVATE)
            .getInt(KEY_THREADS, 6).coerceIn(4, 6)

    /**
     * 生成速率（输出字/秒，近似 tok/s）持续过低说明 6 线程
     * 带宽争抢/热降频，下次加载降 4。样本太小（<60 字）不判，
     * 只降不升；改回需清应用数据或后续设置开关。
     */
    private fun maybeDowngradeThreads(genMs: Long, outChars: Int) {
        if (loadedThreads <= 4 || outChars < 60 || genMs <= 0) return
        val rate = outChars * 1000.0 / genMs
        if (rate < MIN_GEN_CHARS_PER_SEC) {
            context.getSharedPreferences("manga_translation", Context.MODE_PRIVATE)
                .edit().putInt(KEY_THREADS, 4).apply()
            // p9：configureParallelInference 运行时改线程，
            // 不必等下次加载模型才生效。
            try {
                model?.configureParallelInference(
                    "{\"n_threads\":4,\"n_threads_batch\":8}",
                )
                loadedThreads = 4
            } catch (e: Throwable) {
                logcat(LogPriority.WARN, e) { "Sakura configure threads failed" }
            }
            logcat(LogPriority.WARN) {
                "Sakura gen rate $rate chars/s low, threads 6->4 next load"
            }
        }
    }

    fun preload() {
        if (!BuildConfig.SAKURA_ENABLED) return
        if (checkZombieHolder()) return
        if (model != null || !isModelReady() || isPoisoned()) return
        // p15：本页在等锁时预载不许抢锁；预载登记为后台
        // 持有者，本页到达可抢占登记（warmup 同步 complete
        // 无块边界可停，只能等它跑完，本页等锁预算覆盖）。
        if (foregroundWaiters.get() > 0) return
        if (!inferenceMutex.tryLock()) return
        activePriority = TranslationPriority.Background
        activeDeadlineMs.set(System.currentTimeMillis() + PRELOAD_HOLD_MS)
        activePreempted = false
        val preloadHolderId = registerHolder("预载", "加载/预热")
        inferenceScope.launch {
            try {
                loadModel()?.let { warmup(it) }
            } finally {
                activePriority = null
                activeDeadlineMs.set(0L)
                activePreempted = false
                clearHolder(preloadHolderId)
                inferenceMutex.unlock()
            }
        }
    }

    /** 模型文件是否已下载就绪（不触发下载）。 */
    fun isDownloaded(): Boolean = BuildConfig.SAKURA_ENABLED && isModelReady()

    /** 释放 native 内存（约 1.5GB）。切回 ML Kit 或内存紧张时调用。 */
    fun releaseModel() {
        if (inferenceMutex.isLocked) {
            // native 推理进行中关闭模型可能崩溃；本次不释放，
            // 进程内常驻约 1.5GB，下次空闲再释放。不置熔断，
            // 免得切引擎动作把后续 Sakura 全打退 ML Kit（p7）。
            logcat(LogPriority.WARN) { "Sakura busy, skip releaseModel" }
            return
        }
        try {
            model?.close()
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura model close failed" }
        }
        model = null
    }

    @Volatile
    private var modelReadyCached = false

    private fun isModelReady(): Boolean {
        val file = modelFile
        if (!file.isFile || file.length() < MIN_MODEL_BYTES) {
            modelReadyCached = false
            return false
        }
        // p14：魔数校验只做一次缓存，每页 ensure 只 stat 文件
        // （旧逻辑每页开 1.26GB 文件读魔数，虽毫秒级也免了）。
        if (modelReadyCached) return true
        return try {
            file.inputStream().use { input ->
                val magic = ByteArray(4)
                input.read(magic) == 4 && String(magic, Charsets.US_ASCII) == "GGUF"
            }.also { modelReadyCached = it }
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * Wi-Fi 下载，断点续传（Range），下到 .part 校验后改名。
     * 主源 HuggingFace，失败换 hf-mirror（官方 README 推荐镜像）。
     */
    private suspend fun downloadModel(): Boolean = withContext(Dispatchers.IO) {
        if (!BuildConfig.SAKURA_ENABLED) return@withContext false
        if (downloading) return@withContext false
        downloading = true
        mutableDownloadProgress.value = 0f
        try {
            val dir = modelFile.parentFile
            dir?.mkdirs()
            val part = File(dir, "$MODEL_FILE_NAME.part")
            var ok = false
            for (url in MODEL_URLS) {
                if (downloadFrom(url, part)) {
                    ok = true
                    break
                }
                logcat(LogPriority.WARN) { "Sakura download failed from $url" }
            }
            if (!ok) return@withContext false
            if (part.length() < MIN_MODEL_BYTES || !hasGgufMagic(part)) {
                part.delete()
                return@withContext false
            }
            // 记录实际 SHA-256 到日志，首次真机下载后钉死 EXPECTED_SHA256。
            logcat(LogPriority.INFO) { "Sakura model sha256=${sha256(part)}" }
            if (EXPECTED_SHA256.isNotEmpty() && sha256(part) != EXPECTED_SHA256) {
                part.delete()
                return@withContext false
            }
            if (modelFile.exists()) modelFile.delete()
            part.renameTo(modelFile)
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura download failed" }
            false
        } finally {
            downloading = false
            mutableDownloadProgress.value = -1f
        }
    }

    private fun downloadFrom(url: String, part: File): Boolean {
        val client = OkHttpClient()
        var downloaded = if (part.isFile) part.length() else 0L
        val request = Request.Builder().url(url).apply {
            if (downloaded > 0) header("Range", "bytes=$downloaded-")
        }.build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) return false
            val body = response.body ?: return false
            // 服务器忽略 Range 返回 200 时从头下。
            if (response.code == 200) downloaded = 0L
            val total = downloaded + body.contentLength().coerceAtLeast(0)
            FileOutputStream(part, downloaded > 0).use { out ->
                val buffer = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            mutableDownloadProgress.value =
                                (downloaded.toFloat() / total).coerceIn(0f, 1f)
                        }
                    }
                }
            }
        }
        return part.length() >= MIN_MODEL_BYTES
    }

    private fun hasGgufMagic(file: File): Boolean = try {
        file.inputStream().use { input ->
            val magic = ByteArray(4)
            input.read(magic) == 4 && String(magic, Charsets.US_ASCII) == "GGUF"
        }
    } catch (e: Throwable) {
        false
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    companion object {
        /** 整页推理超时熔断（正常一页约 4-6 秒，含模型现加载）。 */
        const val INFERENCE_TIMEOUT_MS = 9_000L

        /** 等预载/上一页推理释放锁的上限（p8 另受预算 1/3 约束）。 */
        const val LOCK_WAIT_MS = 2_000L

        /** p15 本页等锁上限：覆盖抢占宽限+后台收尾放锁。 */
        const val FOREGROUND_LOCK_WAIT_MS = 4_000L

        /** p15 抢占宽限：持有者截止缩到 now+此值，块边界真停。 */
        const val PREEMPT_GRACE_MS = 800L

        /** p15 预载持有登记时长（仅诊断/抢占登记用）。 */
        const val PRELOAD_HOLD_MS = 15_000L

        /** p16 首块停滞阈值：预填正常 0.5-1.8s，超此判卡。 */
        const val FIRST_CHUNK_STALL_MS = 6_000L

        /** p16 块间停滞阈值：正常块间隔远小于 1s。 */
        const val CHUNK_STALL_MS = 5_000L

        /** p17 气泡停涨阈值：正常逐气泡间隔远小于此。 */
        const val BUBBLE_STALL_MS = 6_000L

        /** p16 块数达此仍零气泡判 KV 续写垃圾。 */
        const val GARBAGE_CHUNK_LIMIT = 60

        /** p16 停滞零产出短熔断：僵尸收尾期下一页直接 ML Kit。 */
        const val STALL_POISON_MS = 8_000L

        const val WHOLE_PAGE_MAX_BLOCKS = 15
        const val MAX_CHUNK_BLOCKS = 10
        const val MAX_CHUNK_CHARS = 220

        /** 整页一次的原文字数上限（p14优化，配 ctx1536 不溢出）。 */
        const val MAX_WHOLE_PAGE_CHARS = 280

        /** 跑一块至少要留的预算，不够就部分降级。 */
        const val MIN_CHUNK_MS = 1_500L

        /** 熔断时长：过期自动重试 Sakura，不永久生硬。 */
        const val POISON_MS = 20_000L

        /** p18 僵尸持锁阈值：正常整页含加载远低于此。 */
        const val ZOMBIE_HOLD_MS = 30_000L

        /** p18 僵尸块停滞/截止逾期阈值（真机距上块188s+）。 */
        const val ZOMBIE_STALE_MS = 15_000L

        /** p18 僵尸熔断续期：每次判定续到此时长后。 */
        const val ZOMBIE_POISON_MS = 60_000L

        /** 线程自适应持久化 key 与降档阈值（字/秒）。 */
        const val KEY_THREADS = "sakura_threads"
        const val MIN_GEN_CHARS_PER_SEC = 10.0

        const val MODEL_FILE_NAME = "sakura-1.5b-qwen2.5-v1.0-Q5KS.gguf"

        /** 设置页显示的当前模型名。 */
        const val MODEL_LABEL = "Sakura-1.5B Q5_K_S"

        /** 旧模型文件名（换模时填，首次推理成功后自动删）。 */
        val OLD_MODEL_FILE_NAMES = emptyList<String>()

        /** Q5_K_S 约 1.26GB；下限留余量防截断文件误判就绪。 */
        const val MIN_MODEL_BYTES = 1_100_000_000L

        /** 首次真机下载实测后填入钉死（见 NOTES）。 */
        const val EXPECTED_SHA256 =
            "6722487146c594984e4d222cae0b926c9715ffff712afb5f348b603417c01680"

        val MODEL_URLS = listOf(
            "https://huggingface.co/shing3232/Sakura-1.5B-Qwen2.5-v1.0-GGUF-IMX/" +
                "resolve/main/$MODEL_FILE_NAME",
            "https://hf-mirror.com/shing3232/Sakura-1.5B-Qwen2.5-v1.0-GGUF-IMX/" +
                "resolve/main/$MODEL_FILE_NAME",
        )
    }
}
