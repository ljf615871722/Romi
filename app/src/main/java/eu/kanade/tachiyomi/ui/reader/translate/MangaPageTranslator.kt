package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import android.graphics.Rect
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import java.util.concurrent.atomic.AtomicInteger

/**
 * p15 翻译优先级：本页（用户正看的页）永远压过后台
 * （预翻译下两页/低质量缓存后台重译）。跨页实锤：第一页
 * 正常、翻页后预翻译/后台重译占着 Sakura/OCR 锁，本页
 * 排队 0/5 卡 15s+ 直至 UI 超时。后台任务在排队时让路、
 * 运行中被本页抢占（缩短截止真停），不得饿死本页，
 * 也不得把熔断/诊断等跨页状态连坐到本页。
 */
enum class TranslationPriority { Foreground, Background }

/** 一块译好的文字：位置（原图像素坐标，气泡整体包围盒）+ 原文 + 译文。 */
data class TranslatedBlock(
    val rect: Rect,
    val originalText: String,
    val translatedText: String,
    /** OCR 平均置信度 0..1；0 表示引擎没给。 */
    val confidence: Float,
)

/**
 * p13 翻译实时进度（Boss 反馈：没进度、不知道哪个源翻的）：
 * 阶段（准备中/识别中/翻译中）+ 气泡 done/total 逐个上屏计数。
 * total=0 表示该阶段气泡数未知（识别中），进度条不定式。
 */
data class TranslationProgress(
    val stage: String,
    val done: Int = 0,
    val total: Int = 0,
) {
    /** 0..1；total 未知时 null，UI 走不定式进度条。 */
    val fraction: Float?
        get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null

    /** 上屏文案：翻译中 3/8 气泡 · 38% / 识别中… */
    val label: String
        get() = if (total > 0) {
            "$stage $done/$total 气泡 · ${(fraction!! * 100).toInt()}%"
        } else {
            "$stage…"
        }
}

/**
 * p13 引擎来源小标签：把诊断里的原始引擎串（Sakura /
 * Sakura(部分3/5) / MLKit(回退:推理超时) / MLKit(设置)，后接
 * Sakura 分段耗时）收成常驻徽标文案，不带耗时。缓存页由
 * ViewModel 直接给「缓存译文」，不走这里。
 */
fun translationEngineLabel(raw: String): String {
    val head = raw.trim().substringBefore(' ')
    return when {
        head.isEmpty() -> ""
        head == "Sakura" -> "Sakura 翻译"
        head.startsWith("Sakura(") ->
            "Sakura 翻译" + head.removePrefix("Sakura").replace(":", "：")
        head.startsWith("Index-Translate") ->
            "联网 Index-Translate 翻译" +
                head.removePrefix("Index-Translate").replace(":", "：")
        head.startsWith("自定义联网") ->
            "联网自定义翻译" +
                head.removePrefix("自定义联网").replace(":", "：")
        head.startsWith("MLKit") ->
            "ML Kit 翻译" + head.removePrefix("MLKit").replace(":", "：")
        else -> head
    }
}

/**
 * 临时可见诊断（2026-12-12）：译图页角落小字显示，Boss 截图即可判断
 * 走的哪个 OCR 引擎、检出/保留多少行。质量稳定后删。
 */
data class TranslationDiagnostics(
    /** "漫画OCR" 或 "MLKit(回退)"。 */
    val engineName: String,
    /** 引擎原始检出行数（过滤前）。 */
    val detectedLines: Int,
    /** 行过滤去重后保留行数（拟声词在聚类后判，不在此列）。 */
    val keptLines: Int,
    /** 行阶段过滤掉的行数（低置信/非日文/去重）。 */
    val filteredLines: Int = 0,
    /** 聚类后丢掉的簇数（拟声词/碎片/包含小簇）。 */
    val droppedClusters: Int = 0,
    /** 其中判拟声词丢的簇数。 */
    val droppedSoundEffects: Int = 0,
    /** 其中不可译碎片丢的簇数。 */
    val droppedFragments: Int = 0,
    /** 其中被大框包含丢的小簇数。 */
    val droppedContained: Int = 0,
    /** 其中垃圾框丢的簇数（拟声/手写误识别成汉字词，p8）。 */
    val droppedGarbage: Int = 0,
    /** 最终贴框气泡数。 */
    val blocks: Int,
    /** 实际翻译引擎（Sakura/MLKit 及回退原因），p7 起进诊断小字。 */
    val translationEngine: String = "",
    /** OCR 段耗时 ms（p8 进诊断小字定位瓶颈）。 */
    val ocrMs: Long = 0,
    /** 翻译段耗时 ms。 */
    val translateMs: Long = 0,
    /**
     * p12 结构化 trace：排队/预算/EP/质量一串，诊断小字与
     * 失败对话框都带（大肥鱼条27/28，锁持有者观测）。
     */
    val trace: String = "",
) {
    /** p13 常驻引擎徽标文案（Sakura 翻译 / ML Kit 翻译（回退：…））。 */
    val engineLabel: String get() = translationEngineLabel(translationEngine)

    fun format(): String =
        "$engineName 检出$detectedLines 保留$keptLines 过滤$filteredLines " +
            "丢簇$droppedClusters(拟声$droppedSoundEffects" +
            "/碎片$droppedFragments/包含$droppedContained/垃圾$droppedGarbage) 气泡$blocks" +
            (if (translationEngine.isEmpty()) "" else " 译:$translationEngine") +
            " OCR${ocrMs / 100 / 10.0}s 译${translateMs / 100 / 10.0}s" +
            (if (trace.isEmpty()) "" else " [$trace]")
}

/** 翻译一页的结果。失败原因分开，UI 给不同的中文提示。 */
sealed interface PageTranslationResult {
    data class Success(
        val blocks: List<TranslatedBlock>,
        val diagnostics: TranslationDiagnostics,
        /** p12：低质量译文（ML Kit/部分/截断），入缓存带标记待重译。 */
        val lowQuality: Boolean = false,
    ) : PageTranslationResult

    /** 翻译模型还没下好（没 Wi-Fi 或下载失败）。 */
    data object ModelNotReady : PageTranslationResult

    /** OCR 没认出可译的日文（可能是纯图页或全是拟声词）。 */
    data object NoTextFound : PageTranslationResult

    data class Failed(
        val cause: Throwable,
        val stage: String = "未知",
        /** p12 结构化 trace，失败对话框一并复制。 */
        val trace: String = "",
    ) : PageTranslationResult {
        /**
         * 上屏诊断（p11 完整版，不截断）：段 + 异常类名 + 完整信息
         * + cause 链。p10 toast 截断看不全双因，改对话框多行显示。
         */
        val detail: String get() = buildString {
            append("段:").append(stage).append('\n')
            var t: Throwable? = cause
            var depth = 0
            while (t != null && depth < 5) {
                if (depth > 0) append("caused by: ")
                append(t.javaClass.name)
                t.message?.let { append(": ").append(it) }
                append('\n')
                t = t.cause
                depth++
            }
            if (trace.isNotEmpty()) append("trace: ").append(trace).append('\n')
        }.trimEnd()
    }
}

/**
 * 日漫一页的本地翻译管线：OCR（[PpOcrMangaEngine] 漫画专用，失败回退
 * [MlKitOcrEngine]）→ 行过滤/聚类成气泡块 → [TranslationEngine] 逐块翻译。
 * 嵌字渲染在 [TranslatedPageRenderer]。
 *
 * 聚类（2026-12-12 Boss 真机反馈后重做）：P0 把竖排多列逐列翻、顺序碎。
 * 现在同一气泡的竖排多列先按右→左合并成完整一句再翻译；横排上→下。
 * 合并判据按列宽/行高相对量算，不用绝对像素，适应不同分辨率页面。
 * 低置信度行丢弃；拟声词聚类后判（拆列台词单列像拟声词，
 * 行阶段判会误杀整气泡，2026-12-12 真机教训）。
 */
@Inject
@SingleIn(AppScope::class)
class MangaPageTranslator(
    private val engine: TranslationEngine,
    private val mangaOcr: PpOcrMangaEngine,
    private val mlKitOcr: MlKitOcrEngine,
    private val pageCache: TranslatedPageCache,
    private val operationLog: TranslationOperationLog,
    private val glossaryStore: TranslationGlossaryStore,
    // p45 神经修复引擎（MI-GAN，设置下载）。
    val neuralInpainter: NeuralInpaintEngine,
) {

    // p6：OCR native 调用取消不掉，翻页连点会堆积抢 CPU
    // 拖慢当前页。tryLock 拿不到就跳过漫画 OCR 走 ML Kit。
    private val ocrMutex = Mutex()

    // p7：OCR native 阻塞调用分离等待。withTimeout 直接罩阻塞调用
    // 时取消不生效、超时回不来；跑独立 scope async 后 await 超时
    // 即放弃，UI/管线先走 ML Kit，后台 native 自生自灭。
    private val ocrScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // p15：本页管线在跑计数，后台管线在入口/阶段边界见它
    // >0 即让路放弃（不写缓存、不报无字），把 CPU/锁全留本页。
    private val foregroundActive = AtomicInteger(0)

    // p15：OCR 锁持有者优先级与等锁的本页计数。后台占锁时
    // 本页等 600ms 即 terminateActiveRuns 真停后台 det/rec
    // 再继续等锁拿到漫画 OCR，而不是旧逻辑等满 2.5s 后
    // 终止上一页却自己退 ML Kit。
    @Volatile
    private var ocrHolderPriority: TranslationPriority? = null
    private val ocrForegroundWaiters = AtomicInteger(0)

    suspend fun translatePage(
        bitmap: Bitmap,
        priority: TranslationPriority = TranslationPriority.Foreground,
        mangaId: Long = -1L,
        onProgress: ((TranslationProgress) -> Unit)? = null,
        onPartialBlocks: ((List<TranslatedBlock>) -> Unit)? = null,
    ): PageTranslationResult {
        // p15：后台入口让路——本页正在翻时预翻译/后台重译
        // 直接放弃本轮（调用方不写缓存），不进管线排队抢锁。
        if (priority == TranslationPriority.Background && foregroundActive.get() > 0) {
            return PageTranslationResult.Failed(
                IllegalStateException("后台翻译让路本页"),
                "排队",
                trace = "yield=foreground-active",
            )
        }
        if (priority == TranslationPriority.Foreground) {
            foregroundActive.incrementAndGet()
        }
        val startedMs = System.currentTimeMillis()
        return try {
            val result = translatePageInternal(bitmap, priority, mangaId, onProgress, onPartialBlocks)
            // p23 操作日志：每页结果/引擎/耗时/气泡数，不记原文。
            val elapsed = System.currentTimeMillis() - startedMs
            when (result) {
                is PageTranslationResult.Success -> operationLog.log(
                    "翻译成功",
                    "引擎=${result.diagnostics.engineLabel} 气泡=${result.blocks.size} " +
                        "耗时=${elapsed}ms 低质量=${result.lowQuality} 优先级=$priority",
                )
                is PageTranslationResult.Failed -> operationLog.log(
                    "翻译失败",
                    "段=${result.stage} 原因=${result.cause.message} 耗时=${elapsed}ms 优先级=$priority",
                )
                PageTranslationResult.NoTextFound ->
                    operationLog.log("翻译无字", "耗时=${elapsed}ms 优先级=$priority")
                PageTranslationResult.ModelNotReady ->
                    operationLog.log("翻译模型未就绪", "耗时=${elapsed}ms")
            }
            result
        } finally {
            if (priority == TranslationPriority.Foreground) {
                foregroundActive.decrementAndGet()
            }
        }
    }

    private suspend fun translatePageInternal(
        bitmap: Bitmap,
        priority: TranslationPriority,
        mangaId: Long = -1L,
        onProgress: ((TranslationProgress) -> Unit)? = null,
        onPartialBlocks: ((List<TranslatedBlock>) -> Unit)? = null,
    ): PageTranslationResult {
        // p13 进度回调异常隔离：UI 侧抛错绝不杀管线（同 p10
        // onPartial 隔离教训）。
        fun emitProgress(progress: TranslationProgress) {
            try {
                onProgress?.invoke(progress)
            } catch (e: Throwable) {
                logcat(LogPriority.WARN, e) { "Translation progress callback failed" }
            }
        }
        // p8 总截止：管线入口起 12.8s（VM 15s 封顶留解码/渲染余量）。
        // 各段预算从截止倒推，不再各段上限相加超过总封顶——
        // 旧账 OCR4+等锁3.5+推理9+回退2.5=19s，经常失败主因。
        val pipelineStartMs = System.currentTimeMillis()
        val deadlineMs = pipelineStartMs + PIPELINE_DEADLINE_MS
        // p12 所有权：源图已回收直接失败带 trace，不进 OCR
        // 裸抛 createBitmap 异常。源图归调用方，管线绝不回收；
        // OCR 引擎各自防御副本（见 PpOcr/MlKit）。
        if (bitmap.isRecycled) {
            return PageTranslationResult.Failed(
                IllegalStateException("bitmap recycled before pipeline"),
                "OCR",
                trace = "src=recycled budget=${PIPELINE_DEADLINE_MS}ms",
            )
        }
        // ensureModel 只给 1.5s：模型已就绪时瞬时返回；没就绪
        // 等下载不如直接报未就绪/走回退，不吃翻译预算。
        emitProgress(TranslationProgress("准备中"))
        var stage = "模型检查"
        val ensureStartMs = System.currentTimeMillis()
        val modelReady = try {
            withTimeoutOrNull(1_500L) { engine.ensureModel() } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return PageTranslationResult.Failed(e, stage)
        }
        // p14：ensure 耗时当场定格。旧 trace 在管线末尾用
        // now-ensureStart 算，ensure10719ms 其实是全程耗时冒充
        // （真机密页误报，ensure 本身毫秒级）。
        val ensureMs = System.currentTimeMillis() - ensureStartMs
        if (!modelReady) return PageTranslationResult.ModelNotReady
        return try {
            stage = "OCR"
            emitProgress(TranslationProgress("识别中"))
            val recognition = recognizeWithFallback(
                bitmap,
                deadlineMs,
                priority,
                // p15：等 OCR 锁时报排队不定式，不假装在识别；
                // 拿到锁回「识别中」。
                onWaiting = {
                    emitProgress(TranslationProgress("排队中，等待上一页"))
                },
                onRecognizing = {
                    emitProgress(TranslationProgress("识别中"))
                },
            )
            // p15 阶段边界让路：后台 OCR 期间本页开始翻，
            // 后台到此放弃，不再进 Sakura 排队抢锁。
            if (priority == TranslationPriority.Background &&
                foregroundActive.get() > 0
            ) {
                return PageTranslationResult.Failed(
                    IllegalStateException("后台翻译让路本页"),
                    "排队",
                    trace = "yield=after-ocr",
                )
            }
            stage = "聚类过滤"
            val allClusters = clusterLines(recognition.lines)
            // 拟声词在聚类后判，不在行阶段判：竖排台词拆列后单列
            // （もっと/したいっ）长得像拟声词，行阶段杀会整气泡漏译
            // （2026-12-12 真机 4.6.52 实锤）。聚成整句后长度/词形
            // 恢复正常，拟声词单独成簇仍被判掉。
            val translatable = allClusters.filter { isTranslatableCluster(it.text) }
            val droppedFragments = allClusters.size - translatable.size
            val dialogue = translatable.filter { !isLikelySoundEffect(it.text) }
            val droppedSoundEffects = translatable.size - dialogue.size
            // p8 垃圾框过滤：拟声/手写小字误识别成无意义汉字词
            // （韩升洙议员/芯片/盛况）不上屏，宁漏勿上烂字。
            val clean = dialogue.filter { !isGarbageCluster(it.text, it.confidence) }
            val droppedGarbage = dialogue.size - clean.size
            val clusters = dropContainedClusters(clean)
            val droppedContained = clean.size - clusters.size
            val droppedClusters = allClusters.size - clusters.size
            if (clusters.isEmpty()) return PageTranslationResult.NoTextFound
            // p14 密页自适应截止：固定 12.8s 对 8 气泡/112 字
            // 不够（生8.0s 超时退 ML Kit 实锤），普通页 2.5s 又
            // 用不完。OCR 后按字数/气泡数估生成时长延长截止：
            // 预填约1.8s + 80ms/字（真机密页约16字/s留余量）
            // + 250ms/气泡，上限 24s；流式进度可见、逐气泡
            // 上屏，长等不再是黑转圈。VM UI 封顶同步放宽。
            val totalChars = clusters.sumOf { it.text.length }
            val estimatedGenMs = 1_800L + totalChars * 80L + clusters.size * 250L
            // p44 联网自适应：截止至少容下联网封顶（12s+
            // 1s/气泡封顶30s）+ML Kit回退预留+渲染预留。
            // 短句密页字数估算偏小，旧截止会把联网预算砍回
            // 约8s，封顶放宽也轮不到（预算须三层同步）。
            val isOnlineChoice =
                engineChoice() == CompositeTranslationEngine.EngineChoice.IndexTranslate ||
                    engineChoice() == CompositeTranslationEngine.EngineChoice.CustomOnline
            val onlineNeedMs = if (isOnlineChoice) {
                CompositeTranslationEngine.onlineBudgetCapMs(clusters.size) +
                    CompositeTranslationEngine.FALLBACK_RESERVE_MS +
                    RENDER_RESERVE_MS
            } else {
                0L
            }
            val adaptiveDeadlineMs = maxOf(
                deadlineMs,
                System.currentTimeMillis() + estimatedGenMs + RENDER_RESERVE_MS,
                System.currentTimeMillis() + onlineNeedMs,
            ).coerceAtMost(pipelineStartMs + MAX_PIPELINE_DEADLINE_MS)
            stage = "翻译"
            // p15：不再一进翻译段就报「翻译中 0/N · 0%」——
            // Sakura 锁被预翻译/后台重译占住时那是假进度
            // （真机 0/5 卡 15s+）。等锁报排队不定式，真正
            // 拿到锁/开始生成才报 0/N。
            var translationStarted = false
            var partialSeen = false
            val translateStart = System.currentTimeMillis()
            // 翻译预算 = 距截止剩余 - 渲染预留；Composite 内部再扣
            // ML Kit 回退预留，Sakura 超时也必有回退结果出。
            var translateBudget = (adaptiveDeadlineMs - translateStart - RENDER_RESERVE_MS)
                .coerceAtLeast(1_200L)
            // p44：联网总预算封顶随气泡数自适应（联网封顶
            // 12s+1s/气泡≤30s + ML Kit回退1.8s）；13气泡
            // 额度25s。真机13/12气泡页14.5/14s超时退兜底、
            // 成功页多次约14s卡线，旧额度必误杀密页。
            if (isOnlineChoice && priority == TranslationPriority.Foreground) {
                operationLog.log(
                    "联网额度",
                    "气泡=${clusters.size} 额度=" +
                        "${CompositeTranslationEngine.onlineBudgetCapMs(clusters.size)}ms " +
                        "总预算=${translateBudget}ms",
                )
            }
            if (isOnlineChoice) {
                translateBudget = translateBudget.coerceAtMost(
                    CompositeTranslationEngine.onlineBudgetCapMs(clusters.size) +
                        CompositeTranslationEngine.FALLBACK_RESERVE_MS,
                )
            }
            // p43 本书术语表（只记条数入日志，不记内容）。
            val glossary = glossaryStore.entries(mangaId)
            if (glossary.isNotEmpty() &&
                priority == TranslationPriority.Foreground
            ) {
                operationLog.log("术语表", "条数=${glossary.size}")
            }
            val compositeResult = (engine as? CompositeTranslationEngine)
                ?.translateWithBudget(
                    clusters.map { it.text },
                    translateBudget,
                    priority = priority,
                    glossary = glossary,
                    onWaiting = {
                        if (!translationStarted) {
                            // p16：排队文案带持有者（谁占锁/卡
                            // 哪段），每秒心跳刷新，不再干等。
                            val holder = (engine as? CompositeTranslationEngine)
                                ?.holderInfo().orEmpty()
                            emitProgress(
                                TranslationProgress(
                                    "排队中，等待上一页" +
                                        (if (holder.isEmpty()) "" else "（$holder）"),
                                ),
                            )
                        }
                    },
                    onHeartbeat = { holder ->
                        // p16：生成 0 气泡期心跳报阶段/块数，
                        // 不定式进度，不假装 0% 卡死；已有
                        // 气泡上屏后走计数进度，不覆盖。
                        if (!partialSeen) {
                            emitProgress(
                                TranslationProgress("翻译中（$holder）"),
                            )
                        }
                    },
                    onStarted = {
                        translationStarted = true
                        emitProgress(
                            TranslationProgress("翻译中", 0, clusters.size),
                        )
                    },
                ) { partial ->
                    // p9 流式逐气泡上屏：已译出的气泡先贴框显示，
                    // 剩余气泡保持原文，整页完成后再出终版。
                    val blocks = clusters.mapIndexedNotNull { index, cluster ->
                        val text = partial.getOrNull(index).orEmpty()
                        if (text.isBlank() || !isUsableTranslation(text)) {
                            null
                        } else {
                            TranslatedBlock(cluster.rect, cluster.text, text, cluster.confidence)
                        }
                    }
                    // p13 实时进度：已上屏气泡数/总气泡数，先报
                    // 进度再贴图，ViewModel partial 状态带同一计数。
                    if (blocks.isNotEmpty()) partialSeen = true
                    emitProgress(
                        TranslationProgress("翻译中", blocks.size, clusters.size),
                    )
                    if (onPartialBlocks != null && blocks.isNotEmpty()) {
                        onPartialBlocks(blocks)
                    }
                }
            // p26 阶段进度不断线：联网心跳在联网段结束时取消，
            // 旧逻辑此后到渲染完成无任何进度，文案定格「联网
            // 已等4s/8s」像卡死（真机黑屏转圈定案）。翻译段
            // 一结束立即报下一阶段并记日志，下次超时看日志
            // 最后阶段即定案卡在翻译还是渲染。
            if (compositeResult != null) {
                emitProgress(
                    TranslationProgress(
                        "翻译完成，绘制中",
                        clusters.size,
                        clusters.size,
                    ),
                )
                if (priority == TranslationPriority.Foreground) {
                    operationLog.log(
                        "翻译段结束",
                        "引擎=${compositeResult.engineUsed} " +
                            "耗时=${System.currentTimeMillis() - translateStart}ms " +
                            "气泡=${clusters.size}",
                    )
                }
            }
            // p44：引擎让路/被抢占（后台或翻走的旧页）转
            // Failed(让路)，调用方重排队；绝不把空/部分译文
            // 当低质量成功入缓存（旧后台 ML Kit 凑数根源）。
            if (compositeResult?.yielded == true) {
                return PageTranslationResult.Failed(
                    IllegalStateException("后台翻译让路本页"),
                    "排队",
                    trace = "yield=engine engine=${compositeResult.engineUsed}",
                )
            }
            val translations = compositeResult?.texts ?: run {
                emitProgress(TranslationProgress("翻译中", 0, clusters.size))
                withTimeoutOrNull(translateBudget) {
                    engine.translate(clusters.map { it.text })
                } ?: clusters.map { "" }
            }
            // p15：后台翻译期间本页开始翻，后台结果直接
            // 放弃不入缓存（可能是被抢占的部分译文，入缓存
            // 会把低质量钉到翻到那页时）；本页翻完后预翻译
            // 会重新备这页。
            if (priority == TranslationPriority.Background &&
                foregroundActive.get() > 0
            ) {
                return PageTranslationResult.Failed(
                    IllegalStateException("后台翻译让路本页"),
                    "排队",
                    trace = "yield=after-translate",
                )
            }
            val translateMs = System.currentTimeMillis() - translateStart
            val blocks = clusters.mapIndexed { index, cluster ->
                TranslatedBlock(
                    rect = cluster.rect,
                    originalText = cluster.text,
                    translatedText = translations.getOrElse(index) { cluster.text },
                    confidence = cluster.confidence,
                )
            }.filter { block -> isUsableTranslation(block.translatedText) }
            // p20：OCR 有气泡但翻译零产出不是「没识别出日文」，
            // 旧逻辑报 NoTextFound 还写无字缓存钉死该页。改
            // Failed 带段+引擎原因，不写缓存可重试。
            if (blocks.isEmpty()) {
                return PageTranslationResult.Failed(
                    IllegalStateException(
                        "翻译零产出 engine=" +
                            (compositeResult?.engineUsed?.ifEmpty { "未知" }
                                ?: "未知") +
                            " 气泡0/${clusters.size}",
                    ),
                    "翻译",
                    trace = "tr${System.currentTimeMillis() - translateStart}ms" +
                        " budget${adaptiveDeadlineMs - pipelineStartMs}ms",
                )
            }
            // p15：低质量用本次 Composite 结果判定，不读
            // 跨页全局 lastLowQuality（后台不写全局，读到
            // 的是上一页残留，会误判质量入缓存）。
            val lowQuality = compositeResult?.lowQuality == true ||
                blocks.size < clusters.size
            val trace = buildString {
                append("ensure${ensureMs}ms")
                append(" ocrWait${recognition.lockWaitMs}ms")
                append(" ocr${recognition.ocrMs}ms")
                append(" tr${translateMs}ms")
                append(" budget${adaptiveDeadlineMs - pipelineStartMs}ms")
                append(" left${adaptiveDeadlineMs - System.currentTimeMillis()}ms")
                append(" blocks${blocks.size}/${clusters.size}")
                append(if (lowQuality) " quality=low" else " quality=high")
                if (recognition.terminated) append(" ocrTerminated=1")
                // p16：trace 带锁持有者快照，截图定案卡在哪段。
                (engine as? CompositeTranslationEngine)?.holderInfo()
                    ?.takeIf { it.isNotEmpty() }?.let { append(" $it") }
            }
            PageTranslationResult.Success(
                blocks = blocks,
                lowQuality = lowQuality,
                diagnostics = recognition.diagnostics.copy(
                    blocks = blocks.size,
                    droppedClusters = droppedClusters,
                    droppedSoundEffects = droppedSoundEffects,
                    droppedFragments = droppedFragments,
                    droppedContained = droppedContained,
                    droppedGarbage = droppedGarbage,
                    ocrMs = recognition.ocrMs,
                    translateMs = translateMs,
                    translationEngine =
                        compositeResult?.let {
                            it.engineUsed +
                                if (it.sakuraTiming.isEmpty()) {
                                    ""
                                } else {
                                    " ${it.sakuraTiming}"
                                }
                        } ?: "",
                    trace = trace,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Error 也要兜住（UnsatisfiedLinkError/NoClassDefFoundError 等），
            // 变成 Failed 让 UI 弹提示，不要带崩阅读器。
            logcat(LogPriority.WARN, e) { "Manga page translation failed" }
            PageTranslationResult.Failed(
                e,
                stage,
                trace = "elapsed${System.currentTimeMillis() - pipelineStartMs}ms" +
                    " budget${PIPELINE_DEADLINE_MS}ms" +
                    " ocrLocked=${ocrMutex.isLocked}",
            )
        }
    }

    /**
     * 漫画 OCR 优先，过滤后为空（抛异常、返回空、或认出的行全被过滤）
     * 都回退 ML Kit，不整页失败；两边都空才由调用方报 NoTextFound。
     * ORT 加载/链接类 Error（UnsatisfiedLinkError、NoClassDefFoundError）
     * 同样回退。
     *
     * 2026-12-12 真机教训：4.6.48 粉字页漫画 OCR 结果为空却没回退，
     * 直接误报「这一页没识别出日文」。空结果和异常一样是失败信号。
     */
    private data class Recognition(
        val lines: List<OcrLine>,
        val diagnostics: TranslationDiagnostics,
        val ocrMs: Long = 0,
        /** p12 trace：OCR 等锁时长与是否触发真取消。 */
        val lockWaitMs: Long = 0,
        val terminated: Boolean = false,
    )

    private suspend fun recognizeWithFallback(
        bitmap: Bitmap,
        deadlineMs: Long,
        priority: TranslationPriority = TranslationPriority.Foreground,
        onWaiting: (() -> Unit)? = null,
        onRecognizing: (() -> Unit)? = null,
    ): Recognition {
        val ocrStart = System.currentTimeMillis()
        var mangaDetected = 0
        var mangaFiltered = 0
        var mangaError: String? = null
        var mangaCause: Throwable? = null
        var mlKitCause: Throwable? = null
        var lockWaitMs = 0L
        var terminated = false
        val mangaLines = try {
            // p11：等锁而非 tryLock 即失败（上限 2.5s）。
            // p15 本页优先：轮询 tryLock（不用 Mutex FIFO
            // 排队，后台排在本页前面会饿死本页）；后台见本页
            // 等锁/持有立即让路放弃排队；本页等后台/上一页
            // 持有者超过 600ms 即 terminateActiveRuns 真停
            // 其 det/rec（RunOptions.setTerminate），然后继续
            // 等锁自己跑漫画 OCR——旧逻辑等满 2.5s 才终止、
            // 自己却退 ML Kit，白等又降级。
            val lockStartMs = System.currentTimeMillis()
            val lockWaitBudgetMs =
                if (priority == TranslationPriority.Foreground) 2_500L else 800L
            if (priority == TranslationPriority.Foreground) {
                ocrForegroundWaiters.incrementAndGet()
            }
            var locked = false
            var waitingNotified = false
            try {
                while (true) {
                    if (priority == TranslationPriority.Background &&
                        (ocrForegroundWaiters.get() > 0 ||
                            ocrHolderPriority == TranslationPriority.Foreground)
                    ) {
                        throw IllegalStateException("OCR 让路本页")
                    }
                    if (ocrMutex.tryLock()) {
                        // 后台抢到锁的瞬间本页刚开始等：立刻
                        // 放锁让路，不许插队到本页前面。
                        if (priority == TranslationPriority.Background &&
                            ocrForegroundWaiters.get() > 0
                        ) {
                            ocrMutex.unlock()
                            throw IllegalStateException("OCR 让路本页")
                        }
                        locked = true
                        break
                    }
                    val waitedMs = System.currentTimeMillis() - lockStartMs
                    if (waitedMs >= lockWaitBudgetMs) break
                    if (!waitingNotified) {
                        waitingNotified = true
                        try {
                            onWaiting?.invoke()
                        } catch (e: Throwable) {
                            logcat(LogPriority.WARN, e) {
                                "OCR waiting callback failed"
                            }
                        }
                    }
                    if (priority == TranslationPriority.Foreground &&
                        waitedMs >= 600L && !terminated &&
                        ocrHolderPriority != null
                    ) {
                        // 持有者是后台或已翻走的上一页：真停
                        // 它释放锁，本页继续等锁接管。
                        mangaOcr.terminateActiveRuns()
                        terminated = true
                    }
                    delay(50L)
                }
            } finally {
                if (priority == TranslationPriority.Foreground) {
                    ocrForegroundWaiters.decrementAndGet()
                }
            }
            lockWaitMs = System.currentTimeMillis() - lockStartMs
            if (!locked) {
                mangaOcr.terminateActiveRuns()
                terminated = true
                throw IllegalStateException(
                    "OCR busy(wait ${lockWaitBudgetMs}ms,terminated prev)",
                )
            }
            if (waitingNotified) {
                try {
                    onRecognizing?.invoke()
                } catch (e: Throwable) {
                    logcat(LogPriority.WARN, e) {
                        "OCR recognizing callback failed"
                    }
                }
            }
            ocrHolderPriority = priority
            // 锁在 async finally 里释放：超时放弃等待时 native 还在跑，
            // 锁必须占到它真结束，防 ORT session 并发 run。
            val deferred = ocrScope.async {
                try {
                    mangaOcr.recognize(bitmap)
                } finally {
                    // 先清持有者再放锁，防新持有者刚登记就被
                    // 旧 finally 清掉（跨页状态污染）。
                    ocrHolderPriority = null
                    ocrMutex.unlock()
                }
            }
            // OCR 预算从截止倒推：至少给翻译留 5s，OCR 上限 3.5s。
            val ocrBudget = (deadlineMs - System.currentTimeMillis() - 5_000L)
                .coerceIn(1_500L, 3_500L)
            val raw = withTimeoutOrNull(ocrBudget) { deferred.await() }
                ?: run {
                    // p12 真取消：超时即 terminate 正在跑的 det/rec
                    // Run，native 真停、锁秒释放，不再占锁拖下一页。
                    mangaOcr.terminateActiveRuns()
                    terminated = true
                    throw IllegalStateException("OCR timeout(terminated)")
                }
            mangaDetected = raw.size
            val result = filterLines(raw)
            mangaFiltered = result.filteredCount
            result.kept
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // 异常类名进诊断小字：此前异常和空结果都显示「漫画检出0」，
            // 分不清是抛了还是真空（2026-12-12 深挖教训）。
            mangaCause = e
            mangaError = e.javaClass.simpleName +
                (e.message?.let { ":$it" } ?: "")
            logcat(LogPriority.WARN, e) { "Manga OCR failed, falling back to ML Kit OCR" }
            emptyList()
        }
        if (mangaLines.isNotEmpty()) {
            logcat(LogPriority.INFO) { "Manga OCR kept ${mangaLines.size} lines" }
            return Recognition(
                lines = mangaLines,
                ocrMs = System.currentTimeMillis() - ocrStart,
                lockWaitMs = lockWaitMs,
                terminated = terminated,
                diagnostics = TranslationDiagnostics(
                    engineName = "漫画OCR ${mangaOcr.lastRunInfo}",
                    detectedLines = mangaDetected,
                    keptLines = mangaLines.size,
                    filteredLines = mangaFiltered,
                    blocks = 0,
                ),
            )
        }
        logcat(LogPriority.WARN) { "Manga OCR empty, falling back to ML Kit OCR" }
        // p15：后台在漫画 OCR 让路/失败后不许转头抢 ML Kit
        // OCR 与本页竞态；本页在翻就整轮放弃。
        if (priority == TranslationPriority.Background &&
            foregroundActive.get() > 0
        ) {
            throw IllegalStateException("后台翻译让路本页")
        }
        // 剩余预算不够翻译就不跑 ML Kit OCR 雪上加霜，直接空结果。
        // p11：ML Kit 预算 2s→3.5s、翻译预留 4s→3s。冷启动
        // recognizer 首次 process 常超 2s，旧预算必 Timeout 双因失败。
        val mlKitBudget = (deadlineMs - System.currentTimeMillis() - 3_000L)
            .coerceIn(0L, 3_500L)
        var mlKitError: String? = null
        val mlKitRaw = if (mlKitBudget < 600L) {
            emptyList()
        } else {
            try {
                withTimeoutOrNull(mlKitBudget) {
                    mlKitOcr.recognize(bitmap, priority, onWaiting)
                }
                    ?: run { mlKitError = "Timeout"; emptyList() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // p10：ML Kit OCR 异常此前未捕获，直达整页 Failed
                // 且无诊断；现在记录原因，两边都失败时带双因上屏。
                mlKitCause = e
                mlKitError = e.javaClass.simpleName +
                    (e.message?.let { ":$it" } ?: "")
                logcat(LogPriority.WARN, e) { "ML Kit OCR failed" }
                emptyList()
            }
        }
        if (mlKitRaw.isEmpty() && mangaError != null && mlKitError != null) {
            throw IllegalStateException(
                "漫画OCR[$mangaError] MLKitOCR[$mlKitError]",
                mangaCause ?: mlKitCause,
            )
        }
        val mlKitResult = filterLines(mlKitRaw)
        val mlKitLines = mlKitResult.kept
        logcat(LogPriority.INFO) { "ML Kit OCR kept ${mlKitLines.size} lines" }
        return Recognition(
            lines = mlKitLines,
            ocrMs = System.currentTimeMillis() - ocrStart,
            lockWaitMs = lockWaitMs,
            terminated = terminated,
            diagnostics = TranslationDiagnostics(
                engineName = if (mangaError != null) {
                    "MLKit(回退,漫画异常$mangaError)"
                } else {
                    "MLKit(回退,漫画检出$mangaDetected ${mangaOcr.lastRunInfo})"
                },
                detectedLines = mlKitRaw.size,
                keptLines = mlKitLines.size,
                filteredLines = mlKitResult.filteredCount,
                blocks = 0,
            ),
        )
    }

    /**
     * 后台预载 Sakura + 漫画 OCR session（p9：阅读器打开即调）。
     * 旧逻辑点翻译才预载，与 OCR 并行抢 CPU 且占推理锁，
     * 真机等锁 2s 超时实锤；提前到打开阅读器时空闲加载。
     */
    /**
     * 管线忙时预翻译跳过（p10）；p15 忙判定补 Sakura 推理锁，
     * 旧逻辑只看 OCR 锁，预翻译会在 Sakura 生成中排队进管线
     * 抢下一轮锁，正是翻页后本页排队的来源之一。
     */
    fun isPipelineBusy(): Boolean = ocrMutex.isLocked ||
        (engine as? CompositeTranslationEngine)?.isBusy() == true

    fun preloadEngine() {
        mangaOcr.preload()
        mlKitOcr.preload()
        (engine as? CompositeTranslationEngine)?.preloadSakura()
    }

    /** 模型状态透传给设置页。 */
    suspend fun modelState(): TranslationEngine.ModelState = engine.modelState()

    /** 设置页点"下载模型"时调用（按当前引擎选择下对应模型）。 */
    suspend fun downloadModel(): Boolean = withContext(Dispatchers.IO) {
        (engine as? CompositeTranslationEngine)?.downloadSelectedModel()
            ?: engine.ensureModel()
    }

    /** 当前翻译引擎选择（设置页切换用）。 */
    fun engineChoice(): CompositeTranslationEngine.EngineChoice =
        (engine as? CompositeTranslationEngine)?.choice
            ?: CompositeTranslationEngine.EngineChoice.MlKit

    fun setEngineChoice(choice: CompositeTranslationEngine.EngineChoice) {
        (engine as? CompositeTranslationEngine)?.choice = choice
        operationLog.log("切引擎", "$choice")
    }

    /** p23 操作日志透传（VM 记点翻译/看原图/重试，设置页查看）。 */
    fun logOperation(event: String, detail: String = "") =
        operationLog.log(event, detail)

    fun readOperationLog(): String = operationLog.readAll()

    fun clearOperationLog() = operationLog.clear()

    fun operationLogSize(): Long = operationLog.sizeBytes()

    /** p19 气泡渲染方式（阅读设置切换，默认白框盖字）。 */
    fun bubbleRenderStyle(): BubbleRenderStyle =
        (engine as? CompositeTranslationEngine)?.bubbleRenderStyle
            ?: BubbleRenderStyle.WhiteBox

    fun setBubbleRenderStyle(style: BubbleRenderStyle) {
        (engine as? CompositeTranslationEngine)?.bubbleRenderStyle = style
        operationLog.log("切气泡样式", "$style")
    }

    // p17 自定义联网接口（全局设置填写）。
    var onlineBaseUrl: String
        get() = (engine as? CompositeTranslationEngine)?.onlineBaseUrl.orEmpty()
        set(value) { (engine as? CompositeTranslationEngine)?.onlineBaseUrl = value }
    var onlineApiKey: String
        get() = (engine as? CompositeTranslationEngine)?.onlineApiKey.orEmpty()
        set(value) { (engine as? CompositeTranslationEngine)?.onlineApiKey = value }
    var onlineModel: String
        get() = (engine as? CompositeTranslationEngine)?.onlineModel.orEmpty()
        set(value) { (engine as? CompositeTranslationEngine)?.onlineModel = value }

    /** p45 神经修复模型是否已下载就绪（渲染预算/日志用）。 */
    fun neuralInpaintReady(): Boolean = neuralInpainter.isReady()

    /** p45 神经修复下载进度 0..1，-1 = 未在下载。 */
    fun neuralDownloadProgress() = neuralInpainter.downloadProgress

    /** p45 设置页点下载神经修复模型（约 28MB）。 */
    suspend fun downloadNeuralModel(): Boolean {
        val ok = neuralInpainter.downloadModel()
        operationLog.log("神经修复模型下载", "结果=$ok ${neuralInpainter.modelInfo()}")
        return ok
    }

    fun neuralModelInfo(): String = neuralInpainter.modelInfo()

    /** Sakura 下载进度 0..1，-1 = 未在下载。 */
    fun sakuraDownloadProgress() =
        (engine as? CompositeTranslationEngine)?.sakuraDownloadProgress

    /** 当前 Sakura 模型名与占用（设置页显示）。 */
    fun sakuraModelInfo(): String =
        (engine as? CompositeTranslationEngine)?.sakuraModelInfo()
            ?: SakuraTranslationEngine.MODEL_LABEL

    // 译图持久缓存透传（键由 VM 拼 mangaId-chapterId-pageIndex）。
    // 命中秒出、不跑 OCR/Sakura；写入在 appScope 后台，不阻塞阅读。

    /** 命中返回缓存译图，未命中 null。IO 线程调用。 */
    fun cachedTranslatedPage(key: String): Bitmap? = pageCache.get(key)

    /** 只查缓存存在不解码（p14优化，预翻译用）。 */
    fun hasCachedTranslatedPage(key: String): Boolean = pageCache.has(key)

    /** 命中返回译图+质量标记（低质量命中后台重译）。 */
    fun cachedTranslatedPageWithQuality(key: String): TranslatedPageCache.CachedPage? =
        pageCache.getWithQuality(key)

    fun isCachedLowQuality(key: String): Boolean = pageCache.isLowQuality(key)

    fun isNoTextCached(key: String): Boolean = pageCache.isNoText(key)

    fun cacheTranslatedPage(key: String, bitmap: Bitmap, lowQuality: Boolean = false) =
        pageCache.put(key, bitmap, lowQuality)

    fun cacheNoText(key: String) = pageCache.putNoText(key)

    /** 缓存占用字节（设置页显示）。IO 线程调用。 */
    fun translationCacheSizeBytes(): Long = pageCache.sizeBytes()

    fun clearTranslationCache() = pageCache.clear()

    /** 按本占用列表（设置页）。IO 线程调用。 */
    fun translationCacheUsageByManga(): List<TranslatedPageCache.MangaUsage> =
        pageCache.usageByManga()

    /** 只删某一本的翻译缓存。IO 线程调用。 */
    fun clearTranslationCacheForManga(mangaId: Long) = pageCache.clearManga(mangaId)

    /** p43 缓存上限档位（GB），默认 5。 */
    fun translationCacheLimitGb(): Int = pageCache.limitGb()

    /** p43 改缓存上限并立即按新上限清理。IO 线程调用。 */
    fun setTranslationCacheLimitGb(gb: Int) {
        pageCache.setLimitGb(gb)
        operationLog.log("改缓存上限", "${gb}GB")
    }

    // p43 术语表透传（书籍详情页增删改）；变更只记条数，
    // 不记原文/译名内容，不自动清缓存。
    fun glossaryEntries(mangaId: Long): List<GlossaryEntry> =
        glossaryStore.entries(mangaId)

    fun upsertGlossaryEntry(mangaId: Long, entry: GlossaryEntry): List<GlossaryEntry> {
        val updated = glossaryStore.upsert(mangaId, entry)
        operationLog.log("术语表变更", "新增/修改 条数=${updated.size}")
        return updated
    }

    fun removeGlossaryEntry(mangaId: Long, source: String): List<GlossaryEntry> {
        val updated = glossaryStore.remove(mangaId, source)
        operationLog.log("术语表变更", "删除 条数=${updated.size}")
        return updated
    }

    private data class Cluster(
        val text: String,
        val rect: Rect,
        val confidence: Float,
    )

    private data class FilterResult(
        val kept: List<OcrLine>,
        val filteredCount: Int,
    )

    private fun filterLines(lines: List<OcrLine>): FilterResult {
        // 行阶段只滤低置信/非日文，不判拟声词（见 translatePage 注释：
        // 拆列台词单列像拟声词，行阶段判必误杀整气泡）。
        val kept = lines.filter { line ->
            val text = line.text.trim()
            text.isNotEmpty() &&
                // 置信度 0 = 引擎没给，不据此丢弃；给了且太低才丢。
                line.confidence !in 0.01f..MIN_CONFIDENCE &&
                isMostlyJapanese(text)
        }
        // 去重：两个框高度重叠（IoU>0.5）时留置信度高的，防检测双框叠字。
        val sorted = kept.sortedByDescending { it.confidence }
        val result = mutableListOf<OcrLine>()
        for (line in sorted) {
            if (result.none { iou(it.rect, line.rect) > 0.5f }) result += line
        }
        return FilterResult(
            kept = result,
            filteredCount = lines.size - result.size,
        )
    }

    private fun iou(a: Rect, b: Rect): Float {
        val inter = Rect(a)
        if (!inter.intersect(b)) return 0f
        val interArea = inter.width().toFloat() * inter.height()
        val unionArea = a.width().toFloat() * a.height() + b.width().toFloat() * b.height() - interArea
        return if (unionArea > 0) interArea / unionArea else 0f
    }

    /**
     * 相邻同方向行合并成气泡块（并查集）。
     *
     * 竖排两列合并条件：列间距 ≤ 1.6 倍平均列宽，且纵向重叠 ≥ 较短列的 25%
     * （或一列的纵向中心落在另一列纵向范围内——短列/碎列贴长列的情况）。
     * 横排同理转置。方向不同的行不合并（旁白框和气泡不会粘一起）。
     */
    private fun clusterLines(lines: List<OcrLine>): List<Cluster> {
        if (lines.isEmpty()) return emptyList()
        val parent = IntArray(lines.size) { it }
        fun find(i: Int): Int {
            var root = i
            while (parent[root] != root) root = parent[root]
            var cur = i
            while (parent[cur] != root) {
                val next = parent[cur]
                parent[cur] = root
                cur = next
            }
            return root
        }
        for (i in lines.indices) {
            for (j in i + 1 until lines.size) {
                val a = lines[i]
                val b = lines[j]
                if (a.vertical != b.vertical) continue
                if (sameBubble(a, b)) parent[find(i)] = find(j)
            }
        }
        return lines.indices
            .groupBy { find(it) }
            .values
            .map { indices ->
                val group = indices.map { lines[it] }
                val ordered = if (group.first().vertical) {
                    // 竖排：列从右往左读；同列碎片（x 接近）按上→下。
                    group.sortedWith(
                        compareByDescending<OcrLine> { it.rect.centerX() }
                            .thenBy { it.rect.top },
                    )
                } else {
                    group.sortedWith(
                        compareBy<OcrLine> { it.rect.centerY() }
                            .thenBy { it.rect.left },
                    )
                }
                // 簇内剔拟声行：气泡旁拟声词（カチャッ）间距够近会被
                // 聚进台词簇，译文变「请进喀嚓」（2026-12-12 真机
                // 4.6.53）。只剔强拟声形态且几何离群的行，片假名台词
                // （トマト/セックス，列高对齐）不误伤；剔后框只包台词。
                val kept = exciseSoundEffectLines(ordered)
                val rect = Rect(kept.first().rect)
                kept.drop(1).forEach { rect.union(it.rect) }
                Cluster(
                    text = kept.joinToString("") { it.text.trim() },
                    rect = rect,
                    confidence = kept.map { it.confidence }.average().toFloat(),
                )
            }
            .sortedWith(compareBy({ it.rect.top }, { -it.rect.right }))
            .take(MAX_BLOCKS)
    }


    /**
     * 簇内剔除拟声行。条件三条全满足才剔，宁漏勿误杀台词：
     * 1) 强拟声形态：纯假名短串带促音/小字或叠字（カチャッ/むにゅっ），
     *    且无台词词形标记；纯片假名台词（トマト）不算强拟声；
     * 2) 几何离群：与同簇其他列相比明显更短/更窄，或间距明显更大
     *    （拟声词在气泡外、字号/位置与台词列不对齐；セックス 这类
     *    台词列与邻列等高对齐，不离群）；
     * 3) 剔除后剩余文本仍是台词（有汉字/词形标记/长度足够）。
     * 拆列台词（もっと/したいっ）带词形标记，条件 1 即不命中。
     */
    private fun exciseSoundEffectLines(ordered: List<OcrLine>): List<OcrLine> {
        if (ordered.size < 2) return ordered
        val kept = ordered.filter { line ->
            val others = ordered - line
            val remaining = others.joinToString("") { it.text.trim() }
            !(isStrongSoundEffect(line.text) &&
                isGeometricOutlier(line, others) &&
                isDialogueLike(remaining))
        }
        return kept.ifEmpty { ordered }
    }

    private fun isStrongSoundEffect(text: String): Boolean {
        val cleaned = text.filterNot { it in "…・！？!?ー〜~" }
        if (cleaned.isEmpty() || cleaned.length > 6) return false
        // 白名单按包含判不按精确判：真机簇文本常是组合形
        // （こっこら…、あっあっ），精确匹配失效会把短台词整簇误丢
        // （2026-12-12 4.6.53 实锤：こら…/あっ！ 两气泡漏译）。
        if (SHORT_DIALOGUE_WHITELIST.any { it in cleaned }) return false
        if (DIALOGUE_MARKERS.any { it in cleaned }) return false
        if (!cleaned.all { it in '\u3040'..'\u30FF' }) return false
        val hasSmallKana = cleaned.any { it in SMALL_KANA }
        val hasRepeat = (0 until cleaned.length - 1).any { i ->
            cleaned[i] == cleaned[i + 1]
        } || (cleaned.length >= 4 &&
            cleaned.substring(0, cleaned.length / 2) ==
            cleaned.substring(cleaned.length / 2))
        return hasSmallKana || hasRepeat
    }

    private fun isDialogueLike(text: String): Boolean =
        text.any { it in '\u4E00'..'\u9FFF' } ||
            DIALOGUE_MARKERS.any { it in text } ||
            text.length >= 4

    private fun isGeometricOutlier(line: OcrLine, others: List<OcrLine>): Boolean {
        if (others.isEmpty()) return false
        fun median(values: List<Int>): Float {
            val sorted = values.sorted()
            return sorted[sorted.size / 2].toFloat()
        }
        return if (line.vertical) {
            val medHeight = median(others.map { it.rect.height() })
            val medWidth = median(others.map { it.rect.width() })
            val nearestGap = others.minOf { other ->
                max(0, max(line.rect.left, other.rect.left) -
                    min(line.rect.right, other.rect.right))
            }
            line.rect.height() < medHeight * OUTLIER_SIZE_RATIO ||
                line.rect.width() < medWidth * OUTLIER_WIDTH_RATIO ||
                line.rect.width() > medWidth / OUTLIER_WIDTH_RATIO ||
                nearestGap > medWidth * OUTLIER_GAP_RATIO
        } else {
            val medWidth = median(others.map { it.rect.width() })
            val medHeight = median(others.map { it.rect.height() })
            val nearestGap = others.minOf { other ->
                max(0, max(line.rect.top, other.rect.top) -
                    min(line.rect.bottom, other.rect.bottom))
            }
            line.rect.width() < medWidth * OUTLIER_SIZE_RATIO ||
                line.rect.height() < medHeight * OUTLIER_WIDTH_RATIO ||
                line.rect.height() > medHeight / OUTLIER_WIDTH_RATIO ||
                nearestGap > medHeight * OUTLIER_GAP_RATIO
        }
    }

    /**
     * 丢掉被大簇框基本包含的小簇：长旁白内小字单独成簇时，
     * 小框压在大框里重叠（2026-12-12 真机「哈嗯」压旁白框）。
     * 小簇面积 ≤ 大簇 35% 且 ≥80% 面积落在大簇内才丢；
     * 面积接近的相邻气泡不互丢。
     */
    private fun dropContainedClusters(clusters: List<Cluster>): List<Cluster> =
        clusters.filter { small ->
            clusters.none { big ->
                if (big === small) return@none false
                val smallArea = small.rect.width().toFloat() * small.rect.height()
                val bigArea = big.rect.width().toFloat() * big.rect.height()
                if (smallArea <= 0 || bigArea <= 0) return@none false
                if (smallArea > bigArea * CONTAINED_AREA_RATIO) return@none false
                val inter = Rect(small.rect)
                if (!inter.intersect(big.rect)) return@none false
                val interArea = inter.width().toFloat() * inter.height()
                interArea >= smallArea * CONTAINED_OVERLAP_RATIO
            }
        }

    private fun sameBubble(a: OcrLine, b: OcrLine): Boolean {
        return if (a.vertical) {
            val gapX = max(0, max(a.rect.left, b.rect.left) - min(a.rect.right, b.rect.right))
            val avgColWidth = (a.rect.width() + b.rect.width()) / 2f
            val overlapY = min(a.rect.bottom, b.rect.bottom) - max(a.rect.top, b.rect.top)
            val minHeight = min(a.rect.height(), b.rect.height())
            gapX <= avgColWidth * COLUMN_GAP_RATIO &&
                (overlapY >= minHeight * OVERLAP_RATIO ||
                    centerInside(a.rect.centerY(), b.rect.top, b.rect.bottom) ||
                    centerInside(b.rect.centerY(), a.rect.top, a.rect.bottom))
        } else {
            val gapY = max(0, max(a.rect.top, b.rect.top) - min(a.rect.bottom, b.rect.bottom))
            val avgRowHeight = (a.rect.height() + b.rect.height()) / 2f
            val overlapX = min(a.rect.right, b.rect.right) - max(a.rect.left, b.rect.left)
            val minWidth = min(a.rect.width(), b.rect.width())
            gapY <= avgRowHeight * COLUMN_GAP_RATIO &&
                (overlapX >= minWidth * OVERLAP_RATIO ||
                    centerInside(a.rect.centerX(), b.rect.left, b.rect.right) ||
                    centerInside(b.rect.centerX(), a.rect.left, a.rect.right))
        }
    }

    private fun centerInside(center: Int, start: Int, end: Int): Boolean =
        center in start..end || abs(center - (start + end) / 2) <= (end - start) / 2

    /**
     * 日文占比判据。旧判据「含任一日文字」放行了日历行：数字串里混一个
     * 汉字（如「2026年」）或与气泡聚成一簇，就送去翻译出垃圾句
     * （2026-12-12 真机「你已经在星期几」）。现在要求假名/汉字占
     * 非空白字符 ≥40%，且数字占比 <50%（「3年ぶり」这类正常句不受影响）。
     */
    private fun isMostlyJapanese(text: String): Boolean {
        val chars = text.filterNot { it.isWhitespace() }
        if (chars.isEmpty()) return false
        val japanese = chars.count { it.isJapanese() }
        val digits = chars.count { it.isDigit() }
        return japanese > 0 &&
            japanese.toFloat() / chars.length >= MIN_JAPANESE_RATIO &&
            digits.toFloat() / chars.length < MAX_DIGIT_RATIO
    }

    /**
     * 聚类后二次过滤：无假名且汉字 ≤1 的碎片（如误检的「！」邻字、
     * 日历残行）不送翻译，宁可漏贴不贴垃圾框。
     */
    private fun isTranslatableCluster(text: String): Boolean {
        val kana = text.count { it in '\u3040'..'\u30FF' }
        val kanji = text.count { it in '\u4E00'..'\u9FFF' || it in '\u3400'..'\u4DBF' }
        return kana > 0 || kanji >= 2
    }

    /**
     * 译文只剩标点/数字的块不贴框（如原文碎片译出「！」）；
     * 假名占比过高说明模型回显原文/没译，同样不贴。
     */
    private fun isUsableTranslation(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return false
        val kana = letters.count { it in '\u3040'..'\u30FF' }
        if (kana.toFloat() / letters.length > MAX_KANA_RATIO_IN_TRANSLATION) return false
        // 罗马音泄漏不上屏（真机 soko/dika izku/UE Ku/Masaka）：
        // 整框判定——去掉 OK/NG/AI/H 等常见短标识后，仍有连续
        // 拉丁字母 ≥2，或拉丁占比过高，判失败不上屏。
        val stripped = LATIN_WHITELIST_REGEX.replace(text, "")
        if (ROMAN_LEAK_REGEX.containsMatchIn(stripped)) return false
        val latin = stripped.count { it in 'a'..'z' || it in 'A'..'Z' }
        return latin < 3 ||
            latin.toFloat() / letters.length <= MAX_LATIN_RATIO_IN_TRANSLATION
    }

    private fun Char.isJapanese(): Boolean =
        this in '\u3040'..'\u30FF' || this in '\u4E00'..'\u9FFF' || this in '\u3400'..'\u4DBF'

    /**
     * p8 垃圾簇判定：拟声/手写小字被 OCR 误识别成汉字词
     * （真机：韩升洙议员/芯片/盛况），译出来也是烂字上屏。
     * 判据（宁漏勿上烂字，但不误杀正常旁白）：
     * - 含韩文音节：日漫台词不会有，必是误识别；
     * - 无假名且含简体字（议/员/韩/况/这/们…，日文新字体
     *   不用这些字形）：OCR 把拟声脑补成中文词的强信号；
     * - 纯汉字短簇（≤5 字）且置信度低（<0.78）：手写/拟声
     *   误检典型形态；正常旁白汉字句置信度通常 >0.9。
     * 带假名的簇一律放行（台词主体），不在此判。
     */
    private fun isGarbageCluster(text: String, confidence: Float): Boolean {
        val cleaned = text.filterNot { it.isWhitespace() || it in "…・！？!?ー〜~♡♥❤♪、。·" }
        if (cleaned.isEmpty()) return true
        if (cleaned.any { it in '\uAC00'..'\uD7A3' }) return true
        if (cleaned.any { it in '\u3040'..'\u30FF' }) return false
        if (cleaned.any { it in SIMPLIFIED_ONLY_CHARS }) return true
        val kanji = cleaned.count { it in '\u4E00'..'\u9FFF' || it in '\u3400'..'\u4DBF' }
        return kanji == cleaned.length && cleaned.length <= 5 &&
            confidence in 0.01f..GARBAGE_MAX_CONFIDENCE
    }

    /**
     * 拟声词不翻不盖（2026-12-12 真机：むにゅっ/ぎゅっ 被译成
     * 「泥泞/puddy」贴框）。旧判据只认纯短片假名，平假名拟声词漏网。
     * 新判据：纯假名（平+片）短串，且带拟声特征——促音/小字
     * （っゃゅょ等）、叠字重复（どきどき）、或纯片假名——判拟声；
     * 常见短台词白名单放行（だめ/こら/やだ等无拟声特征的短句
     * 本来就不命中，あっ/えっ这类感叹词靠白名单保住）。
     * 含汉字或长度 >6 的一律不判拟声，宁漏勿误杀台词。
     * 判例本地验证见 translate-sakura/verify/。
     */
    private fun isLikelySoundEffect(text: String): Boolean {
        val cleaned = text.filterNot { it in "…・！？!?ー〜~♡♥❤♪" }
        if (cleaned.isEmpty() || cleaned.length > 6) return false
        // 白名单按包含判不按精确判：真机簇文本常是组合形
        // （こっこら…、あっあっ），精确匹配失效会把短台词整簇误丢
        // （2026-12-12 4.6.53 实锤：こら…/あっ！ 两气泡漏译）。
        if (SHORT_DIALOGUE_WHITELIST.any { it in cleaned }) return false
        // 台词词形豁免：动词词尾/助动词/常见副词出现即按台词放行。
        // 聚类失败时拆列碎片（したいっ/もっと）靠这条保住；
        // 拟声词不含这些词形，判例不回退。
        if (DIALOGUE_MARKERS.any { it in cleaned }) return false
        val allKana = cleaned.all { it in '\u3040'..'\u30FF' }
        if (!allKana) return false
        // 喘息拟声（はぁ/あん/んっ/はあはあ）：无促音叠字特征时
        // 旧判据漏网被当台词译「哈…/哦」。白名单已在前面放行
        // こら/あっ/はい/うん，这里只认纯喘息音节组合。
        if (isBreathSoundEffect(cleaned)) return true
        // p14 心跳/亲吻拟声词干漏网（どくん→「噗啾」上屏）：
        // 无小字叠字特征的短纯假名拟声，靠词干认。台词标记/
        // 白名单已先行放行，长度 ≤6 纯假名才判。
        if (SOUND_EFFECT_STEMS.any { it in cleaned }) return true
        val allKatakana = cleaned.all { it in '\u30A0'..'\u30FF' }
        val hasSmallKana = cleaned.any { it in SMALL_KANA }
        val hasRepeat = (0 until cleaned.length - 1).any { i ->
            cleaned[i] == cleaned[i + 1]
        } || (cleaned.length >= 4 &&
            cleaned.substring(0, cleaned.length / 2) ==
            cleaned.substring(cleaned.length / 2))
        // 小字规则限长 ≤4：もっとしたい/セックスは 这类正常词也带促音，
        // 长度放宽必误杀（本地判例实测）。
        return allKatakana || hasRepeat || (hasSmallKana && cleaned.length <= 4)
    }

    /**
     * 喘息拟声形态：全由 は/あ/お/ん/う + 小字/促音组成，且带
     * 小字/促音、叠字、或 あん/ん 开头等喘息特征。あの/ええ/
     * はい 这类台词不命中（はい/うん 白名单先行放行）。
     */
    private fun isBreathSoundEffect(cleaned: String): Boolean {
        if (cleaned.length > 6) return false
        if (!cleaned.all { it in BREATH_KANA }) return false
        val hasSmall = cleaned.any { it in SMALL_KANA }
        val hasRepeat = (0 until cleaned.length - 1).any { i ->
            cleaned[i] == cleaned[i + 1]
        } || (cleaned.length >= 4 &&
            cleaned.substring(0, cleaned.length / 2) ==
            cleaned.substring(cleaned.length / 2))
        return hasSmall || hasRepeat ||
            cleaned.startsWith("あん") || cleaned.startsWith("ん") ||
            cleaned == "はあ" || cleaned == "ああ"
    }

    private companion object {
        /** 管线总截止（入口起算），VM 15s 封顶留解码/渲染余量。 */
        const val PIPELINE_DEADLINE_MS = 12_800L
        /** p44 自适应截止上限40s（联网30s+回退1.8s+渲染0.8s+OCR余量；VM UI封顶45s）。 */
        const val MAX_PIPELINE_DEADLINE_MS = 40_000L
        const val RENDER_RESERVE_MS = 800L
        const val GARBAGE_MAX_CONFIDENCE = 0.78f

        /** 简体字（日文新字体不用此字形），无假名簇含之判垃圾。 */
        const val SIMPLIFIED_ONLY_CHARS =
            "议员韩况这们为时过还进远运达选连边迟适逻遗邓郑邻乡书长门问间关开闭闻阅" +
                "队阳阴阵阶陆陈陨险译语说读谁课调谈请谢识记讲许论设访证评词试诚话询" +
                "该详误诱诵诸诺谅谊谋谎谓谗谘谙谚谛谜谞谟谢谣谤谥谦谧谨谩谪谬谭谯" +
                "谰谱谴谵谶国个产亲仅从仓仪价众优伙会伞伟传伤伦伪体余侠侣侦侧侨俊" +
                "俭债倾偿储催傲僵僻"

        const val MIN_CONFIDENCE = 0.5f
        const val MAX_BLOCKS = 40
        const val COLUMN_GAP_RATIO = 1.6f
        const val OVERLAP_RATIO = 0.25f
        const val MIN_JAPANESE_RATIO = 0.4f
        const val MAX_DIGIT_RATIO = 0.5f
        const val OUTLIER_SIZE_RATIO = 0.65f
        const val OUTLIER_WIDTH_RATIO = 0.6f
        const val OUTLIER_GAP_RATIO = 1.2f
        const val CONTAINED_AREA_RATIO = 0.35f
        const val CONTAINED_OVERLAP_RATIO = 0.8f
        const val MAX_KANA_RATIO_IN_TRANSLATION = 0.4f
        const val MAX_LATIN_RATIO_IN_TRANSLATION = 0.25f

        /** 连续拉丁字母 ≥2 视为罗马音泄漏（UE Ku 类两字母串也抓）。 */
        val ROMAN_LEAK_REGEX = Regex("[A-Za-z]{2,}")

        /** 常见拉丁短标识，判泄漏前先剔除。 */
        val LATIN_WHITELIST_REGEX = Regex("(?i)(?<![A-Za-z])(OK|NG|AI|H)(?![A-Za-z])")

        /** p14 心跳/亲吻/摩擦拟声词干（短纯假名簇内含即判）。 */
        val SOUND_EFFECT_STEMS = listOf(
            "どき", "どく", "ばく", "ぱく", "ちゅ", "ぷち", "むに",
            "ぎゅ", "きゅん", "ぴく", "びく", "ぞく", "ぶる", "がく",
            "ドキ", "ドク", "バク", "チュ", "キュン", "ピク", "ゾク",
        )

        /** 喘息拟声音节集。 */
        const val BREATH_KANA = "はあおんうぁぃぅぇぉっ"

        /** 促音与小字假名，拟声词高频特征（むにゅっ、ぎゅっ）。 */
        const val SMALL_KANA = "っゃゅょぁぃぅぇぉッャュョァィゥェォ"

        /** 台词词形标记：含任一即不判拟声（动词词尾/助动词/副词）。 */
        val DIALOGUE_MARKERS = listOf(
            "たい", "ない", "する", "した", "して", "します", "ました",
            "ます", "です", "だよ", "よね", "かも", "けど", "って",
            "ほしい", "くれる", "もらう", "いる", "ある", "なる",
            "れる", "せる", "ちゃう", "じゃう", "なきゃ", "なくちゃ",
            "もっと", "ずっと", "きっと", "ちゃんと", "しっかり",
        )

        /** 短台词/感叹词白名单，不判拟声。 */
        val SHORT_DIALOGUE_WHITELIST = setOf(
            "だめ", "こら", "やだ", "うん", "あっ", "えっ", "おい",
            "ほら", "ねえ", "あれ", "それ", "これ", "なに", "たく", "ええ",
            "はい", "いいえ", "そう", "うそ", "まじ", "やばい",
            "ちょっと", "やめて", "おっと", "わっ", "きゃっ", "ふふ",
            "へへ", "あはは", "うわ", "げっ", "ちっ", "ふん",
        )
    }
}
