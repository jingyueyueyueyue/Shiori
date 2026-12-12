package org.galplayer.performance

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

/** One draggable, expandable readout. Engine counters are supplied by the active host. */
class PerformanceOverlay(private val root: FrameLayout) : TextView(root.context) {
    private val preferences = context.getSharedPreferences("performance_overlay", 0)
    private var expanded = preferences.getBoolean("details", false)
    private var fractionX = preferences.getFloat("position_x", .5f).coerceIn(0f, 1f)
    private var fractionY = preferences.getFloat("position_y", 0f).coerceIn(0f, 1f)
    private val margin = dp(8)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var system: SystemPerformanceSnapshot? = null
    private var fps: Float? = null
    private var source = "FPS"
    private var details = ""
    private val resize = OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }

    init {
        textSize = 12f
        typeface = Typeface.MONOSPACE
        setTextColor(Color.WHITE)
        setLineSpacing(dp(2).toFloat(), 1f)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        elevation = dp(9).toFloat()
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(0xe6152028.toInt())
            setStroke(dp(1), 0x335fd7bf)
        }
        setOnClickListener {
            expanded = !expanded
            preferences.edit().putBoolean("details", expanded).apply()
            render()
        }
        addOnLayoutChangeListener(resize)
        root.addView(this, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT).apply {
            setMargins(margin, margin, margin, margin)
        })
        render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        root.addOnLayoutChangeListener(resize)
    }

    override fun onDetachedFromWindow() {
        root.removeOnLayoutChangeListener(resize)
        super.onDetachedFromWindow()
    }

    fun update(metrics: SystemPerformanceSnapshot?, rate: Float?, rateSource: String, engine: String) {
        system = metrics
        fps = rate
        source = rateSource
        details = engine
        render()
    }

    private fun render() {
        val data = system
        val gpu = data?.gpu
        val gpuValue = when (gpu?.status) {
            GpuUsageStatus.AVAILABLE -> percent(gpu.percent)
            GpuUsageStatus.STALE -> "~${percent(gpu.percent)}"
            else -> "—"
        }
        val power = if (data?.externalPower == true) "外接" else decimal(data?.powerWatts, "W")
        val output = SpannableStringBuilder()
        fun metric(label: String, value: String) {
            if (output.isNotEmpty()) output.append("  ")
            val start = output.length
            output.append(label)
            output.setSpan(ForegroundColorSpan(0xff98e6cf.toInt()), start, output.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            output.append(" ").append(value)
        }
        metric(source, decimal(fps))
        metric("CPU", percent(data?.cpuPercent))
        metric("GPU", gpuValue)
        metric("RAM", percent(data?.ramPercent))
        metric("PWR", power)
        if (expanded && data != null) {
            if (details.isNotBlank()) output.append("\n").append(details)
            val hz = display?.refreshRate?.takeIf { it > 0 }
            output.append("\n屏幕 ${decimal(hz, " Hz")}  进程 CPU ${decimal(data.cpuPercent, "%")}")
            output.append("\n进程 RSS ${mib(data.processRssMiB)}  系统可用 ${mib(data.availableMiB)}")
            output.append("\n电池 ${data.batteryPercent?.let { "$it%" } ?: "—"}  ${decimal(data.batteryCelsius, "°C")}  整机 ${power}")
            val thermal = listOf("正常", "轻微", "中等", "严重", "危急", "紧急", "关机")
            data.thermalStatus?.let { thermal.getOrNull(it) }?.let { output.append("  热状态 $it") }
            when (gpu?.status) {
                GpuUsageStatus.STALE -> output.append("\nGPU 上次读数 ${gpu.ageMs} ms 前")
                GpuUsageStatus.DENIED -> output.append("\n设备限制读取 GPU 利用率")
                else -> Unit
            }
        }
        text = output
        contentDescription = "$output。点击${if (expanded) "收起" else "展开"}详情，拖动调整位置"
    }

    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()
    private fun percent(value: Float?) = value?.let { "${it.roundToInt()}%" } ?: "—"
    private fun decimal(value: Float?, unit: String = "") = value?.let { String.format(Locale.ROOT, "%.1f", it) + unit } ?: "—"
    private fun mib(value: Long?) = value?.let { "$it MiB" } ?: "—"
    private val travelX get() = (root.width - root.paddingLeft - root.paddingRight - width - 2 * margin).coerceAtLeast(0)
    private val travelY get() = (root.height - root.paddingTop - root.paddingBottom - height - 2 * margin).coerceAtLeast(0)

    private fun place() {
        translationX = fractionX * travelX
        translationY = fractionY * travelY
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                startX = translationX
                startY = translationY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (dx * dx + dy * dy > slop * slop) dragging = true
                if (dragging) {
                    if (travelX > 0) fractionX = ((startX + dx) / travelX).coerceIn(0f, 1f)
                    if (travelY > 0) fractionY = ((startY + dy) / travelY).coerceIn(0f, 1f)
                    place()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) preferences.edit().putFloat("position_x", fractionX).putFloat("position_y", fractionY).apply()
                else performClick()
            }
            MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}
