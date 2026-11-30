package org.sidefeed.android

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

internal class SwipeCard(context: Context) : LinearLayout(context) {
    var onDismiss: (() -> Unit)? = null
    var animateMotion = true
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var dragging = false

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX
                startY = event.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val x = abs(event.rawX - startX)
                val y = abs(event.rawY - startY)
                if (x > slop && x > y * 1.4f) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) {
            if (event.actionMasked == MotionEvent.ACTION_MOVE && onInterceptTouchEvent(event)) {
                return onTouchEvent(event)
            }
            return super.onTouchEvent(event)
        }
        val offset = event.rawX - startX
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (animateMotion) {
                translationX = offset
                alpha = (1f - abs(offset) / width.coerceAtLeast(1)).coerceAtLeast(.35f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (event.actionMasked == MotionEvent.ACTION_UP && abs(offset) > width * .33f) {
                    onDismiss?.invoke()
                } else if (animateMotion) {
                    animate().translationX(0f).alpha(1f).setDuration(160).start()
                } else {
                    translationX = 0f
                    alpha = 1f
                }
            }
        }
        return true
    }
}
