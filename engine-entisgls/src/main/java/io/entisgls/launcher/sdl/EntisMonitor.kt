package io.entisgls.launcher.sdl

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.widget.FrameLayout
import org.galplayer.performance.FrameRateSampler
import org.galplayer.performance.PerformanceOverlay
import org.galplayer.performance.SystemPerformanceSampler

internal class EntisMonitor(private val root: FrameLayout, enabled: Boolean) {
    private val ui = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("GLS performance").apply { start() }
    private val worker = Handler(thread.looper)
    private var overlay: PerformanceOverlay? = null
    @Volatile private var generation = 0
    var isEnabled = enabled
        private set

    fun toggle() {
        isEnabled = !isEnabled
        if (isEnabled) resume() else pause()
    }

    fun resume() {
        if (!isEnabled || overlay != null) return
        val view = PerformanceOverlay(root)
        overlay = view
        val current = ++generation
        worker.post {
            val sampler = SystemPerformanceSampler(root.context.applicationContext)
            val fps = FrameRateSampler()
            val tick = object : Runnable {
                override fun run() {
                    if (generation != current) return
                    val data = sampler.sample()
                    val count = EntisGameActivity.nativePresentedFrames()
                    val rate = fps.sample(System.nanoTime(), count)
                    ui.post {
                        if (generation == current) view.update(data, rate, "提交 FPS", "EntisGLS  ·  已提交 $count 帧")
                    }
                    if (generation == current) worker.postDelayed(this, 1000)
                }
            }
            tick.run()
        }
    }

    fun pause() {
        generation++
        worker.removeCallbacksAndMessages(null)
        overlay?.let(root::removeView)
        overlay = null
    }

    fun close() {
        pause()
        thread.quitSafely()
    }
}
