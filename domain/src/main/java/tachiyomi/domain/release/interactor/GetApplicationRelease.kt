package tachiyomi.domain.release.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.release.model.Release
import tachiyomi.domain.release.service.ReleaseService

@Inject
class GetApplicationRelease(
    private val service: ReleaseService,
) {
    suspend fun await(arguments: Arguments): Result {
        val release = service.latest(arguments) ?: return Result.NoNewUpdate

        // Check if latest version is different from current version
        val isNewVersion = isNewVersion(
            arguments.isNightly,
            arguments.commitCount,
            arguments.versionName,
            release.version,
        )
        return when {
            isNewVersion -> Result.NewUpdate(release)
            else -> Result.NoNewUpdate
        }
    }

    private fun isNewVersion(
        isNightly: Boolean,
        commitCount: Int,
        versionName: String,
        versionTag: String,
    ): Boolean {
        // Removes prefixes like "r" or "v"
        val newVersion = versionTag.replace("[^\\d.]".toRegex(), "")
        return if (isNightly) {
            // Nightly builds: based on releases in "ljf615871722/Romi" repo
            // tagged as something like "r1234"
            newVersion.toInt() > commitCount
        } else {
            // Release builds: based on releases in "ljf615871722/Romi" repo
            // tagged as something like "v4.7.70"
            val oldVersion = versionName.replace("[^\\d.]".toRegex(), "")

            val newSemVer = newVersion.split(".").map { it.toInt() }
            val oldSemVer = oldVersion.split(".").map { it.toInt() }

            // 岚漫正式版 1.0 兼容：旧 4.7.x 的版本号数字大于 1.0，直接比较会误判无更新；
            // 从旧 4.x 系列升级到新的 1.x 正式版时始终视为新版本。
            val oldMajor = oldSemVer.firstOrNull() ?: 0
            val newMajor = newSemVer.firstOrNull() ?: 0
            if (oldMajor >= 4 && newMajor == 1) {
                return true
            }

            // 逐段比较语义化版本：短的一方用 0 补齐，避免段数不一致时数组越界，
            // 也不会漏判「4.6 → 4.6.1」这类只在末段新增的情况。
            val maxSegments = maxOf(newSemVer.size, oldSemVer.size)
            for (index in 0 until maxSegments) {
                val newSegment = newSemVer.getOrElse(index) { 0 }
                val oldSegment = oldSemVer.getOrElse(index) { 0 }
                when {
                    newSegment > oldSegment -> return true
                    newSegment < oldSegment -> return false
                }
            }

            false
        }
    }

    data class Arguments(
        val isFoss: Boolean,
        val isNightly: Boolean,
        val commitCount: Int,
        val versionName: String,
        val repository: String,
        val forceCheck: Boolean = false,
    )

    sealed interface Result {
        data class NewUpdate(val release: Release) : Result
        data object NoNewUpdate : Result
        data object OsTooOld : Result
    }
}
