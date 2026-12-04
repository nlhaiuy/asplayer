package com.nlhaiuy.asplayer.playback

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.nlhaiuy.asplayer.R
import com.nlhaiuy.asplayer.data.FloatingConfig
import kotlin.math.abs

private val palette = intArrayOf(
    0xFFFFFFFF.toInt(),
    0xFFB7A8FF.toInt(),
    0xFFFF9EC4.toInt(),
    0xFF8FE3C8.toInt(),
    0xFFFFD27A.toInt(),
)
private const val PANEL_TIMEOUT_MS = 5_000L

/** 悬浮窗视图：平时只显示带阴影的歌词，点按后展开深色圆角控制面板。 */
class FloatingLyricsWindow(private val context: Context, private val actions: Actions) {
    interface Actions {
        fun previous()
        fun pause()
        fun next()
        fun resize(delta: Int)
        fun color(index: Int)
        fun moved(y: Int)
        fun lock()
        fun close()
    }

    private val manager = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    private var root: FrameLayout? = null
    private lateinit var card: LinearLayout
    private lateinit var line: TextView
    private lateinit var nextLine: TextView
    private lateinit var controls: LinearLayout
    private val swatches = mutableListOf<View>()
    private lateinit var params: WindowManager.LayoutParams
    private var applied: FloatingConfig? = null
    private var expanded = false
    private var dragging = false

    private val collapse = Runnable { setExpanded(false) }

    fun show(config: FloatingConfig, text: String, next: String?) {
        if (root == null && !attach(config)) return
        apply(config)
        if (line.text.toString() != text) {
            line.text = text
            line.alpha = 0.3f
            line.animate().alpha(1f).setDuration(180).start()
        }
        if (nextLine.text.toString() != next.orEmpty()) nextLine.text = next.orEmpty()
        nextLine.visibility = if (next == null) View.GONE else View.VISIBLE
    }

    fun hide() {
        val view = root ?: return
        view.removeCallbacks(collapse)
        runCatching { manager.removeView(view) }
        root = null
        applied = null
        expanded = false
        dragging = false
        swatches.clear()
    }

    private fun attach(config: FloatingConfig): Boolean {
        line = lyricText(2)
        nextLine = lyricText(1)
        controls = buildControls()
        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(line)
            addView(nextLine)
            addView(controls)
        }
        val view = FrameLayout(context).apply {
            setPadding(dp(10), 0, dp(10), 0)
            addView(card)
        }
        enableDrag(card)
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            y = defaultY(config)
        }
        // 权限可能在运行中被撤销
        if (runCatching { manager.addView(view, params) }.isFailure) return false
        root = view
        return true
    }

    private fun defaultY(config: FloatingConfig): Int {
        val height = context.resources.displayMetrics.heightPixels
        return if (config.y < 0) dp(96) else config.y.coerceAtMost((height - dp(120)).coerceAtLeast(0))
    }

    private fun apply(config: FloatingConfig) {
        if (config == applied) return
        applied = config
        val color = palette[config.color.coerceIn(palette.indices)]
        line.setTextColor(color)
        line.setTextSize(TypedValue.COMPLEX_UNIT_SP, config.textSize.toFloat())
        nextLine.setTextColor((color and 0x00FFFFFF) or 0xA6000000.toInt())
        nextLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, config.textSize * 0.76f)
        swatches.forEachIndexed { index, swatch -> swatch.background = dot(palette[index], index == config.color) }
        if (config.locked) setExpanded(false)

        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (config.locked) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        params.flags = flags
        // Android 12 起，只有不透明度不超过 0.8 的悬浮窗才允许触摸穿透
        params.alpha = if (config.locked) 0.8f else 1f
        if (!dragging) params.y = defaultY(config)
        update()
    }

    private fun update() {
        val view = root ?: return
        runCatching { manager.updateViewLayout(view, params) }
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        controls.visibility = if (value) View.VISIBLE else View.GONE
        card.background = if (value) {
            GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                setColor(themeColor(android.R.color.system_neutral1_900, 0xFF211F26.toInt()))
            }
        } else {
            null
        }
        card.removeCallbacks(collapse)
        root?.removeCallbacks(collapse)
        if (value) scheduleCollapse()
    }

    private fun scheduleCollapse() {
        root?.removeCallbacks(collapse)
        root?.postDelayed(collapse, PANEL_TIMEOUT_MS)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun enableDrag(view: View) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downY = 0f
        var startY = 0
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    startY = params.y
                    dragging = false
                    root?.removeCallbacks(collapse)
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = event.rawY - downY
                    if (dragging || abs(delta) > slop) {
                        dragging = true
                        params.y = (startY + delta.toInt()).coerceAtLeast(0)
                        update()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false
                        actions.moved(params.y)
                        if (expanded) scheduleCollapse()
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        setExpanded(!expanded)
                    }
                }
            }
            true
        }
    }

    private fun lyricText(lines: Int) = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        typeface = Typeface.create("sans-serif-medium", if (lines > 1) Typeface.BOLD else Typeface.NORMAL)
        setShadowLayer(dp(4).toFloat(), 0f, dp(1).toFloat(), 0xE6000000.toInt())
        setPadding(0, dp(2), 0, dp(2))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
    }

    private fun buildControls(): LinearLayout {
        val buttons = row().apply {
            addView(icon(R.drawable.ic_float_prev, "上一曲") { actions.previous() })
            addView(icon(R.drawable.ic_float_pause, "暂停") { actions.pause() })
            addView(icon(R.drawable.ic_float_next, "下一曲") { actions.next() })
            addView(icon(R.drawable.ic_float_lock, "锁定") { actions.lock() })
            addView(icon(R.drawable.ic_float_close, "关闭悬浮歌词") { actions.close() })
        }
        val style = row().apply {
            addView(label("A−", "缩小字号") { actions.resize(-2) })
            palette.forEachIndexed { index, color ->
                val swatch = View(context).apply { background = dot(color, false) }
                swatches += swatch
                addView(cell("歌词颜色 ${index + 1}", swatch, dp(22)) { actions.color(index) })
            }
            addView(label("A+", "放大字号") { actions.resize(2) })
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
            addView(buttons)
            addView(style)
        }
    }

    private fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    /** 等宽的可点击单元格，保证触摸区域足够大。 */
    private fun cell(description: String, child: View, size: Int, onClick: () -> Unit) =
        FrameLayout(context).apply {
            contentDescription = description
            addView(child, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener {
                onClick()
                if (expanded) scheduleCollapse()
            }
        }

    private fun icon(resource: Int, description: String, onClick: () -> Unit) =
        cell(description, ImageView(context).apply { setImageResource(resource) }, dp(26), onClick)

    private fun label(text: String, description: String, onClick: () -> Unit) = cell(
        description,
        TextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        },
        dp(36),
        onClick,
    )

    /** Android 12 起取系统动态色。 */
    private fun themeColor(resource: Int, fallback: Int) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getColor(resource) else fallback

    private fun dot(color: Int, selected: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        if (selected) setStroke(dp(3), themeColor(android.R.color.system_accent1_400, 0xFF9A82DB.toInt()))
    }
}
