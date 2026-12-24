package com.nlhaiuy.asplayer.playback

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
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
import androidx.core.widget.TextViewCompat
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
    private lateinit var line: OutlinedTextView
    private lateinit var controls: LinearLayout
    private val swatches = mutableListOf<View>()
    private lateinit var params: WindowManager.LayoutParams
    private var applied: FloatingConfig? = null
    private var expanded = false
    private var dragging = false

    private val collapse = Runnable { setExpanded(false) }

    fun show(config: FloatingConfig, text: String) {
        if (root == null && !attach(config)) return
        apply(config)
        if (line.text.toString() != text) {
            line.text = text
            line.alpha = 0.3f
            line.translationY = dp(8).toFloat()
            line.animate().alpha(1f).translationY(0f).setDuration(220).start()
        }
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
        line = lyricText()
        controls = buildControls()
        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(line)
            addView(controls)
        }
        val view = FrameLayout(context).apply {
            setPadding(dp(10), 0, dp(10), 0)
            addView(card)
        }
        enableDrag(card)
        params = WindowManager.LayoutParams(
            // 窗口比屏幕窄一圈并居中，少挡触摸；宽度固定也让自动缩字号有界可算
            context.resources.displayMetrics.widthPixels - dp(24),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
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
        // 自动缩字号：上限为设定字号，下限 12sp，长句缩到能放进 3 行
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            line, 12, config.textSize.coerceAtLeast(12), 1,
            TypedValue.COMPLEX_UNIT_SP,
        )
        swatches.forEachIndexed { index, swatch -> swatch.background = dot(palette[index], index == config.color) }
        if (config.locked) setExpanded(false)

        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (config.locked) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        params.flags = flags
        params.alpha = if (expanded) 1f else config.alpha.coerceIn(30, 100) / 100f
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
        // 展开控制面板时不透明
        if (root != null) {
            params.alpha = if (value) 1f else (applied?.alpha?.coerceIn(30, 100) ?: 100) / 100f
            update()
        }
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

    private fun lyricText() = OutlinedTextView(context).apply {
        gravity = Gravity.CENTER
        // 长句最多 3 行、自动缩字号显示全句，不省略截断
        maxLines = 3
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        // 留出描边的空间，避免被裁掉
        setPadding(dp(6), dp(4), dp(6), dp(6))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
    }

    private fun buildControls(): LinearLayout {
        val buttons = row().apply {
            addView(icon(R.drawable.ic_float_prev, context.getString(R.string.floating_lyrics_window_buttons_1)) { actions.previous() })
            addView(icon(R.drawable.ic_float_pause, context.getString(R.string.floating_lyrics_window_buttons_2)) { actions.pause() })
            addView(icon(R.drawable.ic_float_next, context.getString(R.string.floating_lyrics_window_buttons_3)) { actions.next() })
            addView(icon(R.drawable.ic_float_lock, context.getString(R.string.floating_lyrics_window_buttons_4)) { actions.lock() })
            addView(icon(R.drawable.ic_float_close, context.getString(R.string.floating_lyrics_window_buttons_5)) { actions.close() })
        }
        val style = row().apply {
            addView(label("A−", context.getString(R.string.floating_lyrics_window_style_1)) { actions.resize(-2) })
            palette.forEachIndexed { index, color ->
                val swatch = View(context).apply { background = dot(color, false) }
                swatches += swatch
                addView(cell(context.getString(R.string.floating_lyrics_window_swatch_1, index + 1), swatch, dp(22)) { actions.color(index) })
            }
            addView(label("A+", context.getString(R.string.floating_lyrics_window_swatch_2)) { actions.resize(2) })
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            minimumWidth = dp(280)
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

/** 带描边的歌词文字：先描一遍深色边再填本色，浅色背景上也看得清。 */
private class OutlinedTextView(context: Context) : TextView(context) {
    private var fillColor: Int = Color.WHITE

    override fun setTextColor(color: Int) {
        fillColor = color
        super.setTextColor(color)
    }

    override fun onDraw(canvas: Canvas) {
        val p = paint
        val savedColor = p.color
        p.style = Paint.Style.STROKE
        p.strokeWidth = textSize / 14f
        p.strokeJoin = Paint.Join.ROUND
        super.setTextColor(0x99000000.toInt())
        super.onDraw(canvas)
        p.style = Paint.Style.FILL
        super.setTextColor(fillColor)
        super.onDraw(canvas)
        p.color = savedColor
    }
}
