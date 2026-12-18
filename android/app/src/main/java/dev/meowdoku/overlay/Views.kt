package dev.meowdoku.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/** A cat marker in screen pixels. */
class Marker(val cx: Float, val cy: Float, val size: Float)

/** Full-screen layer that draws the markers. It never takes touches. */
class MarkerView(context: Context) : View(context) {
    private var markers: List<Marker> = emptyList()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 255, 255, 255) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#6B45B5") }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2E2440") }
    private val eye = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val ear = Path()

    val hasMarkers get() = markers.isNotEmpty()

    fun show(list: List<Marker>) { markers = list; invalidate() }
    fun clear() { markers = emptyList(); invalidate() }

    override fun onDraw(canvas: Canvas) {
        val where = IntArray(2)
        getLocationOnScreen(where) // line up with the screen even if system bars shift the window
        canvas.translate(-where[0].toFloat(), -where[1].toFloat())
        for (m in markers) {
            val s = m.size
            ring.strokeWidth = s * 0.07f
            canvas.drawCircle(m.cx, m.cy, s * 0.4f, fill)
            canvas.drawCircle(m.cx, m.cy, s * 0.4f, ring)
            canvas.drawCircle(m.cx, m.cy + s * 0.05f, s * 0.21f, ink)
            for (side in intArrayOf(-1, 1)) {
                ear.reset()
                ear.moveTo(m.cx + side * s * 0.21f, m.cy + s * 0.04f)
                ear.lineTo(m.cx + side * s * 0.19f, m.cy - s * 0.27f)
                ear.lineTo(m.cx + side * s * 0.02f, m.cy - s * 0.13f)
                ear.close()
                canvas.drawPath(ear, ink)
                canvas.drawCircle(m.cx + side * s * 0.08f, m.cy + s * 0.03f, s * 0.035f, eye)
            }
        }
    }
}

/** The small draggable button. A tap calls [onTap]; a drag calls [onDrag] with the movement. */
class BubbleView(
    context: Context,
    private val onTap: () -> Unit,
    private val onDrag: (dx: Int, dy: Int) -> Unit,
) : View(context) {
    private val sizePx = (52 * resources.displayMetrics.density).toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = Path()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    var working = false
        set(value) { field = value; invalidate() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(sizePx, sizePx)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        paint.color = if (working) Color.parseColor("#9A86C2") else Color.parseColor("#6B45B5")
        canvas.drawCircle(w / 2, w / 2, w / 2 - 2, paint)
        paint.color = Color.WHITE
        face.reset()
        face.moveTo(w * 0.27f, w * 0.62f)
        face.lineTo(w * 0.27f, w * 0.28f)
        face.lineTo(w * 0.42f, w * 0.40f)
        face.lineTo(w * 0.58f, w * 0.40f)
        face.lineTo(w * 0.73f, w * 0.28f)
        face.lineTo(w * 0.73f, w * 0.62f)
        face.quadTo(w * 0.73f, w * 0.78f, w * 0.5f, w * 0.78f)
        face.quadTo(w * 0.27f, w * 0.78f, w * 0.27f, w * 0.62f)
        face.close()
        canvas.drawPath(face, paint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY; lastX = e.rawX; lastY = e.rawY; dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && (Math.abs(e.rawX - downX) > slop || Math.abs(e.rawY - downY) > slop)) dragging = true
                if (dragging) {
                    onDrag((e.rawX - lastX).toInt(), (e.rawY - lastY).toInt())
                    lastX = e.rawX; lastY = e.rawY
                }
            }
            MotionEvent.ACTION_UP -> if (!dragging) { performClick(); onTap() }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
