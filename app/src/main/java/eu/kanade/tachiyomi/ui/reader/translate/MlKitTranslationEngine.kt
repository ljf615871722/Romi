package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * ML Kit 端侧翻译（日→中），P0 的 [TranslationEngine] 实现。
 *
 * 与 data 层的 LocalTranslator 同一套规矩（Boss 定的）：
 * - 模型按需下载、仅 Wi-Fi（先查本机是不是 Wi-Fi，再让 DownloadConditions
 *   requireWifi 兜底），绝不打包进 APK；日文+中文模型各约 30MB，
 *   下好后完全离线；
 * - 没装 Google Play 服务或模型下不了时返回状态/ false，不抛给 UI；
 * - Task 用 suspendCancellableCoroutine 桥成挂起函数，不另加协程依赖。
 *
 * 注意：ML Kit 逐句翻、无上下文，质量只是"看懂剧情"。Sakura 阶段起
 * 正式绑定是 [CompositeTranslationEngine]（Sakura 优先、本类兜底），
 * 本类只作具体实现注入，不再直接绑定 [TranslationEngine]。
 */
@Inject
@SingleIn(AppScope::class)
class MlKitTranslationEngine(
    private val context: Context,
) : TranslationEngine {

    private val translator: Translator by lazy {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.JAPANESE)
            .setTargetLanguage(TranslateLanguage.CHINESE)
            .build()
        Translation.getClient(options)
    }

    // p15 本页优先：ML Kit 翻译无锁、逐条并行，后台回退
    // 补译与本页同时跑会抢 CPU 拖慢本页。登记本页在跑数
    // 与世代：后台见本页在跑直接让路返回空（调用方按缺条
    // 处理/放弃本轮），翻走的旧页逐条检查世代不再新发
    // Task。已发出的 Task 取消不掉，靠单条 1.2s 超时收尾。
    private val foregroundActive = AtomicInteger(0)
    private val foregroundGeneration = AtomicLong(0L)

    @Volatile
    private var downloading = false

    @Volatile
    private var downloadedConfirmed = false

    private var playServicesAvailable: Boolean? = null

    override suspend fun modelState(): TranslationEngine.ModelState {
        if (!isPlayServicesAvailable()) return TranslationEngine.ModelState.Unavailable
        if (downloading) return TranslationEngine.ModelState.Downloading
        if (downloadedConfirmed) return TranslationEngine.ModelState.Downloaded
        val ja = isModelDownloaded(TranslateLanguage.JAPANESE)
        val zh = isModelDownloaded(TranslateLanguage.CHINESE)
        return if (ja && zh) {
            downloadedConfirmed = true
            TranslationEngine.ModelState.Downloaded
        } else if (isWifiConnected()) {
            TranslationEngine.ModelState.NotDownloaded
        } else {
            TranslationEngine.ModelState.NeedsWifi
        }
    }

    override suspend fun ensureModel(): Boolean {
        if (!isPlayServicesAvailable()) return false
        if (downloadedConfirmed) return true
        if (!isWifiConnected()) {
            // 可能早已下好（比如标题翻译时下过），查一次再决定要不要报没 Wi-Fi。
            return modelState() == TranslationEngine.ModelState.Downloaded
        }
        downloading = true
        return try {
            // p6：下载等待加超时，绝不无限转圈；超时按未就绪处理。
            val done = withTimeoutOrNull(10_000L) {
                translator
                    .downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build())
                    .awaitTask()
            }
            if (done == null) return false
            downloadedConfirmed = true
            true
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "ML Kit ja->zh model download failed" }
            false
        } finally {
            downloading = false
        }
    }

    override suspend fun translate(texts: List<String>): List<String> =
        translate(texts, TranslationPriority.Foreground)

    suspend fun translate(
        texts: List<String>,
        priority: TranslationPriority,
    ): List<String> {
        if (texts.isEmpty()) return texts
        if (priority == TranslationPriority.Background &&
            foregroundActive.get() > 0
        ) {
            return texts.map { "" }
        }
        val myGeneration = if (priority == TranslationPriority.Foreground) {
            foregroundActive.incrementAndGet()
            foregroundGeneration.incrementAndGet()
        } else {
            0L
        }
        try {
        // p7 并行逐条：串行时气泡多则 3s×N 吃光总预算。
        return coroutineScope {
            texts.map { text ->
                async {
                    if (text.isBlank()) {
                        text
                    } else if (
                        (priority == TranslationPriority.Background &&
                            foregroundActive.get() > 0) ||
                        (priority == TranslationPriority.Foreground &&
                            myGeneration < foregroundGeneration.get())
                    ) {
                        // p15 让路/旧页：不再新发 Task 抢本页。
                        ""
                    } else {
                        try {
                            // p8：单条 1.2s，超时返回空串标记失败（旧逻辑回原文，
                            // 假名占比过滤后整框丢弃、整页可能全丢报失败；
                            // 空串由上层按缺条处理，有几条出几条）。
                            withTimeoutOrNull(1_200L) {
                                translator.translate(text).awaitTask()
                            } ?: ""
                        } catch (e: Exception) {
                            // 模型可能被系统清掉：下次 ensureModel 重下，
                            // 不把"已下好"记死。
                            downloadedConfirmed = false
                            logcat(LogPriority.WARN, e) { "ML Kit translate failed" }
                            ""
                        }
                    }
                }
            }.awaitAll()
        }
        } finally {
            if (priority == TranslationPriority.Foreground) {
                foregroundActive.decrementAndGet()
            }
        }
    }

    private suspend fun isModelDownloaded(language: String): Boolean {
        return try {
            val model = TranslateRemoteModel.Builder(language).build()
            RemoteModelManager.getInstance().isModelDownloaded(model).awaitTask()
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "ML Kit isModelDownloaded failed ($language)" }
            false
        }
    }

    /** 手机有没有 Google Play 服务（ML Kit 模型要靠它下载）。与 LocalTranslator 同法。 */
    private fun isPlayServicesAvailable(): Boolean {
        playServicesAvailable?.let { return it }
        val available = try {
            val info = context.packageManager.getPackageInfo(
                "com.google.android.gms",
                PackageManager.PackageInfoFlags.of(0),
            )
            info.applicationInfo?.enabled == true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        playServicesAvailable = available
        return available
    }

    private fun isWifiConnected(): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /** Task → 挂起函数（与 LocalTranslator 同款；协程取消时 Task 继续跑，结果忽略）。 */
    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(e)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
}
