package mihon.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 4.7.75：书架滚动性能基准（Macrobenchmark + Perfetto）。
 *
 * 对应「2000 本书架快速滚动」场景：FrameTimingMetric 输出 frameDurationCpuMs /
 * frameOverrunMs，跑完每个 iteration 的 Perfetto trace 落在
 * `baseline-profile/build/outputs/connected_android_test_additional_output/`。
 *
 * 真机运行：
 * ```
 * ./gradlew :baseline-profile:connectedBenchmarkReleaseAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=mihon.baselineprofile.LibraryScrollBenchmark
 * ```
 * 需在设备上先有书架数据（可在「减弱液态玻璃效果」开/关两种状态各跑一次对比）。
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class LibraryScrollBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun scrollLibraryBaselineProfileDisabled() =
        scrollLibrary(CompilationMode.Partial(BaselineProfileMode.Disable))

    @Test
    fun scrollLibraryFull() =
        scrollLibrary(CompilationMode.Full())

    private fun scrollLibrary(compilationMode: CompilationMode) {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                device.waitForIdle()
            },
            measureBlock = {
                repeat(8) {
                    device.findObject(By.scrollable(true))?.fling(Direction.DOWN)
                    device.waitForIdle()
                }
            },
        )
    }
}
