package app.waterfall

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Picture
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * After a swipe home, some phones (OxygenOS) cover the home screen with a blank one and swallow every
 * touch until their animation ends, about a second, although home is drawn long before. For that
 * moment only, this shows the live home screen in a window above the cover and passes its touches on.
 * Needs "Display over other apps"; without it, nothing happens.
 */
class Arrival(private val activity: Activity, private val home: () -> View) {
    private val windows = activity.getSystemService(WindowManager::class.java)
    private var shown: View? = null
    private var touching = false
    private var ending = false
    private val finish = Runnable { if (touching) ending = true else remove() }

    fun begin() {
        val page = home()
        if (shown != null || page.width == 0 || !Settings.canDrawOverlays(activity)) return
        val view = Mirror(page)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "Waterfall arrival"
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        }
        try { windows.addView(view, params) } catch (_: Exception) { return }
        shown = view
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(FADE_MS).start()
        view.postDelayed(finish, MAX_MS)
    }

    /** The real home is uncovered: step aside, once any finger already down has lifted. */
    fun end() {
        val view = shown ?: return
        view.removeCallbacks(finish)
        view.postDelayed(finish, SETTLE_MS)
    }

    fun cancel() = remove()

    private fun remove() {
        val view = shown ?: return
        shown = null; touching = false; ending = false
        view.removeCallbacks(finish)
        try { windows.removeViewImmediate(view) } catch (_: Exception) {}
    }

    private inner class Mirror(private val page: View) : View(activity) {
        private val picture = Picture()
        private val here = IntArray(2)
        private val there = IntArray(2)

        override fun onDraw(canvas: Canvas) {
            getLocationOnScreen(here); page.getLocationOnScreen(there)
            val recording = picture.beginRecording(page.width, page.height)
            page.draw(recording)
            picture.endRecording()
            canvas.save()
            canvas.translate((there[0] - here[0]).toFloat(), (there[1] - here[1]).toFloat())
            canvas.drawPicture(picture)
            canvas.restore()
            postInvalidateOnAnimation()   // the page animates and reacts to touch, so follow every frame
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            if (Build.VERSION.SDK_INT >= 29) {
                val edge = (72 * resources.displayMetrics.density).toInt()
                systemGestureExclusionRects = listOf(Rect(width - edge, 0, width, height))
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) touching = true
            activity.window.decorView.getLocationOnScreen(there)
            val copy = MotionEvent.obtain(e)
            copy.offsetLocation(e.rawX - e.x - there[0], e.rawY - e.y - there[1])
            activity.dispatchTouchEvent(copy)
            copy.recycle()
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                touching = false
                if (ending) post { remove() }
            }
            return true
        }
    }

    private companion object {
        const val FADE_MS = 90L
        const val SETTLE_MS = 60L
        const val MAX_MS = 1800L
    }
}
