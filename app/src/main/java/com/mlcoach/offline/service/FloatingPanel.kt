package com.mlcoach.offline.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.abs

/** Jendela melayang berisi Compose yang bisa digeser. Semua fungsi dipanggil dari main thread. */
class FloatingPanel(private val context: Context) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var root: DraggableFrame? = null
    private var owner: PanelOwner? = null

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        // Tidak mengambil fokus; sentuhan di luar panel tetap diteruskan ke game.
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    fun show(content: @Composable () -> Unit) {
        if (root != null) return
        val panelOwner = PanelOwner()
        val composeView = ComposeView(context).apply { setContent(content) }
        val frame = DraggableFrame(context).apply {
            // Compose di luar Activity butuh pemilik lifecycle sendiri.
            setViewTreeLifecycleOwner(panelOwner)
            setViewTreeSavedStateRegistryOwner(panelOwner)
            addView(composeView)
            // Isi panel bisa bertambah tinggi atau layar berputar; jangan sampai terpotong.
            addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
                if (r - l != oldR - oldL || b - t != oldB - oldT) post { keepOnScreen() }
            }
        }
        val screen = screenSize()
        params.x = (screen.widthPixels * 0.03f).toInt()
        params.y = (screen.heightPixels * 0.36f).toInt()
        windowManager.addView(frame, params)
        root = frame
        owner = panelOwner
    }

    fun hide() {
        root?.let { windowManager.removeView(it) }
        owner?.destroy()
        root = null
        owner = null
    }

    /** Area panel dalam piksel layar, sedikit dilebihkan. */
    fun bounds(): Rect? {
        val view = root ?: return null
        if (view.width == 0) return null
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return Rect(
            location[0] - MARGIN, location[1] - MARGIN,
            location[0] + view.width + MARGIN, location[1] + view.height + MARGIN,
        )
    }

    /** Pastikan panel tetap di dalam layar, mis. setelah HP diputar. */
    fun keepOnScreen() {
        val view = root ?: return
        moveTo(view, params.x, params.y)
        // Ukuran layar kadang baru berubah sesaat setelah rotasi.
        view.postDelayed({ if (root === view) moveTo(view, params.x, params.y) }, 600)
    }

    private fun moveTo(view: DraggableFrame, x: Int, y: Int) {
        val screen = screenSize()
        params.x = x.coerceIn(0, (screen.widthPixels - view.width).coerceAtLeast(0))
        params.y = y.coerceIn(0, (screen.heightPixels - view.height).coerceAtLeast(0))
        windowManager.updateViewLayout(view, params)
    }

    private fun screenSize() = DisplayMetrics().also {
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(it)
    }

    /** Menggeser jendela bila jari bergerak; ketukan biasa tetap sampai ke tombol Compose. */
    private inner class DraggableFrame(context: Context) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> remember(event)
                MotionEvent.ACTION_MOVE ->
                    return abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop
            }
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> remember(event)
                MotionEvent.ACTION_MOVE -> moveTo(
                    this,
                    startX + (event.rawX - downX).toInt(),
                    startY + (event.rawY - downY).toInt(),
                )
            }
            return true
        }

        private fun remember(event: MotionEvent) {
            downX = event.rawX
            downY = event.rawY
            startX = params.x
            startY = params.y
        }
    }

    private class PanelOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry

        init {
            controller.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    private companion object {
        const val MARGIN = 6
    }
}
