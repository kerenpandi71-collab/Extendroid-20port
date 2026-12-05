package dev.extendroid.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.SurfaceView

/** SurfaceView that keeps the desktop's aspect ratio and reports every pointer event. */
class DesktopSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs) {

    private var ratioW = 16
    private var ratioH = 9
    var onInput: ((MotionEvent) -> Unit)? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun setDisplaySize(width: Int, height: Int) {
        ratioW = width.coerceAtLeast(1)
        ratioH = height.coerceAtLeast(1)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxW = MeasureSpec.getSize(widthMeasureSpec)
        val maxH = MeasureSpec.getSize(heightMeasureSpec)
        var w = maxW
        var h = (w.toLong() * ratioH / ratioW).toInt()
        if (h > maxH) {
            h = maxH
            w = (h.toLong() * ratioW / ratioH).toInt()
        }
        setMeasuredDimension(w, h)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        onInput?.invoke(event)
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        onInput?.invoke(event)
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        onInput?.invoke(event)
        return true
    }
}
