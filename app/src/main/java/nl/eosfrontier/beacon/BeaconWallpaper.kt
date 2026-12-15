package nl.eosfrontier.beacon

import android.app.WallpaperColors
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.service.wallpaper.WallpaperService
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.SurfaceHolder
import androidx.annotation.RequiresApi
import androidx.core.content.res.ResourcesCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * Beacon as a live wallpaper (Phase 4, opt-in; mock: `beacon-phone-mock/lockscreen.html`, screen 4).
 * Set in Android's own wallpaper picker, which Setup opens. It draws [BeaconState] (IC date, alert
 * level, what's active, portal and canopy) in the active broadcast's colours, gray while not
 * connected, and redraws when that state changes. The phone's clock and notifications stay on top.
 */
class BeaconWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = BeaconEngine()

    private inner class BeaconEngine : Engine() {
        private val scope = MainScope()
        private val painter = WallpaperPainter(this@BeaconWallpaperService)
        private var visible = false
        private var dirty = true
        private var colorsFor = 0

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(false)
            scope.launch {
                merge(
                    BeaconState.connection,
                    BeaconState.connectionSince,
                    BeaconState.alertLevel,
                    BeaconState.portalStatus,
                    BeaconState.canopyStatus,
                    BeaconState.icDate,
                    BeaconState.active,
                ).collect {
                    dirty = true
                    if (visible) {
                        draw()
                    }
                }
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible && dirty) {
                draw()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            draw()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            scope.cancel()
            super.onDestroy()
        }

        /** The scheme's colours, so Android picks a light clock and light icons over it. */
        @RequiresApi(Build.VERSION_CODES.O_MR1)
        override fun onComputeColors(): WallpaperColors {
            val scheme = painter.scheme()
            return WallpaperColors(Color.valueOf(scheme.bg), Color.valueOf(scheme.blocksLight), Color.valueOf(scheme.border))
        }

        private fun draw() {
            val holder = surfaceHolder
            val frame = holder.surfaceFrame
            if (!holder.surface.isValid || frame.width() <= 0 || frame.height() <= 0) {
                return
            }
            val canvas = holder.lockCanvas() ?: return
            try {
                painter.paint(canvas, frame.width(), frame.height())
                dirty = false
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (e: IllegalStateException) {
                    AppLog.log("wallpaper", "surface gone while drawing: ${e.message}")
                }
            }
            val scheme = painter.scheme().bg
            if (scheme != colorsFor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                colorsFor = scheme
                notifyColorsChanged()
            }
        }
    }
}

/**
 * Draws the wallpaper: Beacon's background with a faint grid, and a Beacon card a third of the way
 * down (under the phone's clock) with the IC date, the alert level or the active alert, and portal and
 * canopy. Read from [BeaconState] on the main thread.
 */
internal class WallpaperPainter(private val context: Context) {
    private val metrics = context.resources.displayMetrics
    private val profont = ResourcesCompat.getFont(context, R.font.profont) ?: Typeface.MONOSPACE
    private val regular = ResourcesCompat.getFont(context, R.font.titillium_regular) ?: Typeface.DEFAULT
    private val bold = ResourcesCompat.getFont(context, R.font.titillium_bold) ?: Typeface.DEFAULT_BOLD
    private val time = SimpleDateFormat("HH:mm", Locale.US)

    /** One line of the card: its text (already shortened to fit), how it's drawn, and the space above it. */
    private class Line(val text: String, val paint: TextPaint, val gapBefore: Float, val right: String = "", val rightPaint: TextPaint? = null)

    private val offline: Boolean
        get() = BeaconState.connection.value.let { it == ConnectionState.OFFLINE || it == ConnectionState.STOPPED }

    /** The colours drawn now: gray while not connected, else the active broadcast's. */
    fun scheme(): Scheme {
        val active = BeaconState.active.value.broadcast
        return when {
            offline -> Schemes.gray
            active.isStandby -> Schemes.default
            else -> Schemes.of(active.colorscheme)
        }
    }

    fun paint(canvas: Canvas, width: Int, height: Int) {
        val scheme = scheme()
        val w = width.toFloat()
        val h = height.toFloat()

        canvas.drawColor(scheme.bg)
        val glow = Paint().apply {
            shader = RadialGradient(w / 2, h * 0.55f, h * 0.7f, scheme.blocksMedium, scheme.bg, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, h, glow)
        val grid = Paint().apply {
            color = withAlpha(scheme.border, 0x10)
            strokeWidth = 1f
        }
        val step = dp(22f)
        var x = 0f
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, grid)
            x += step
        }
        var y = 0f
        while (y < h) {
            canvas.drawLine(0f, y, w, y, grid)
            y += step
        }

        val left = dp(20f)
        val right = w - dp(20f)
        val pad = dp(16f)
        val textLeft = left + dp(4f) + pad
        val textWidth = right - pad - textLeft
        val lines = lines(scheme, textWidth)
        val statusHeight = text(13f, regular, Schemes.TEXT).fontSpacing
        val contentHeight = lines.sumOf { (it.gapBefore + it.paint.fontSpacing).toDouble() }.toFloat() + dp(10f) + statusHeight
        val top = h * 0.30f
        val bottom = top + pad * 2 + contentHeight

        canvas.drawRect(left, top, right, bottom, Paint().apply { color = withAlpha(scheme.bg, 0x8C) })
        canvas.drawRect(
            left,
            top,
            right,
            bottom,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(1f)
                color = withAlpha(scheme.border, 0x80)
            },
        )
        canvas.drawRect(left, top, left + dp(4f), bottom, Paint().apply { color = scheme.border })

        var lineTop = top + pad
        for (line in lines) {
            lineTop += line.gapBefore
            val baseline = lineTop - line.paint.fontMetrics.ascent
            canvas.drawText(line.text, textLeft, baseline, line.paint)
            val rightPaint = line.rightPaint
            if (line.right.isNotEmpty() && rightPaint != null) {
                canvas.drawText(line.right, right - pad - rightPaint.measureText(line.right), baseline, rightPaint)
            }
            lineTop += line.paint.fontSpacing
        }
        drawStatusRow(canvas, scheme, textLeft, lineTop + dp(10f))
    }

    private fun lines(scheme: Scheme, width: Float): List<Line> {
        val lines = mutableListOf<Line>()
        val connection = BeaconState.connection.value
        val (pill, pillColor) = when (connection) {
            ConnectionState.ONLINE -> "● ONLINE" to Schemes.GREEN
            ConnectionState.CONNECTING -> "○ CONNECTING" to scheme.alt
            ConnectionState.OFFLINE, ConnectionState.STOPPED -> "✘ OFFLINE" to Schemes.RED
        }
        lines += Line("[BEACON]", text(15f, profont, scheme.title), 0f, pill, text(11f, profont, pillColor))
        val icDate = BeaconState.icDate.value
        if (icDate.isNotEmpty()) {
            val paint = text(11f, profont, scheme.alt).apply { letterSpacing = 0.12f }
            lines += Line(fit(icDate, paint, width), paint, dp(2f))
        }

        val active = BeaconState.active.value
        val broadcast = active.broadcast
        val levelText = BeaconState.alertLevel.value
        val level = AlertLevel.parse(levelText)
        val levelColor = if (offline) Schemes.TEXT else Schemes.tone(level.tone, scheme)
        if (broadcast.isStandby) {
            val big = text(30f, bold, levelColor)
            lines += Line(fit(level.name.ifEmpty { "Waiting for Beacon" }, big, width), big, dp(10f))
            val sub = text(13f, regular, Schemes.MUTED)
            lines += Line(fit(listOf(level.detail, "nothing active").filter { it.isNotBlank() }.joinToString(" · "), sub, width), sub, 0f)
        } else {
            val title = text(26f, bold, scheme.alt)
            lines += Line(fit(broadcast.title.uppercase(Locale.US), title, width), title, dp(10f))
            val since = if (broadcast.receivedAt > 0) "since " + time.format(Date(broadcast.receivedAt)) else ""
            val meta = text(13f, regular, Schemes.MUTED)
            lines += Line(fit(listOf("Priority ${broadcast.priority}", since).filter { it.isNotBlank() }.joinToString(" · "), meta, width), meta, 0f)
            if (active.text.isNotEmpty()) {
                val body = text(13f, regular, Schemes.TEXT)
                lines += Line(fit(active.text.joinToString(" "), body, width), body, dp(4f))
            }
            if (level.name.isNotEmpty()) {
                val levelPaint = text(15f, bold, levelColor)
                lines += Line(fit(level.name, levelPaint, width), levelPaint, dp(8f))
            }
        }
        if (offline) {
            val since = BeaconState.connectionSince.value
            val paint = text(13f, regular, Schemes.RED)
            val line = if (since > 0) context.getString(R.string.wallpaper_offline, time.format(Date(since))) else context.getString(R.string.standby_offline_unknown)
            lines += Line(fit(line, paint, width), paint, dp(6f))
        }
        return lines
    }

    /** "✔ Portal   ✔ Canopy", with the status's own words when it isn't operational. */
    private fun drawStatusRow(canvas: Canvas, scheme: Scheme, left: Float, top: Float) {
        val label = text(13f, regular, Schemes.TEXT)
        val baseline = top - label.fontMetrics.ascent
        var x = left
        for ((name, status) in listOf("Portal" to portalStatusText(BeaconState.portalStatus.value), "Canopy" to canopyStatusText(BeaconState.canopyStatus.value))) {
            val mark = text(13f, regular, if (status.ok) Schemes.GREEN else scheme.alt)
            val symbol = if (status.ok) "✔ " else "▲ "
            canvas.drawText(symbol, x, baseline, mark)
            x += mark.measureText(symbol)
            val words = if (status.ok) name else "$name: " + context.getString(status.title)
            canvas.drawText(words, x, baseline, label)
            x += label.measureText(words) + dp(18f)
        }
    }

    private fun text(sp: Float, typeface: Typeface, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        this.color = color
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)
    }

    private fun fit(text: String, paint: TextPaint, width: Float): String =
        TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END).toString()

    private fun dp(value: Float) = value * metrics.density

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)
}
