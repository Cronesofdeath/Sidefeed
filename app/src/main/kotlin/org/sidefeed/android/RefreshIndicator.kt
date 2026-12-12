package org.sidefeed.android

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.exp

/** An overlay on the browser surface. It never takes touch focus from the page. */
internal class RefreshIndicator(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = density * 2.6f
    }
    private var fraction = 0f
    private var armed = false
    private var ticked = false
    var refreshing = false
        private set
    private val timeout = Runnable { dismiss() }

    init {
        visibility = GONE
        elevation = 6 * density
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun colors(surface: Int, accent: Int) {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(surface)
        }
        stroke.color = accent
        invalidate()
    }

    fun drag(distance: Int) {
        if (refreshing) return
        if (distance <= 0) {
            dismiss()
            return
        }
        animate().cancel()
        visibility = VISIBLE
        val ratio = distance / 96f
        fraction = ratio.coerceAtMost(1f)
        val extra = (ratio - 1f).coerceAtLeast(0f)
        translationY = density * (-48f + 64f * fraction + 16f * (1f - exp(-extra)))
        alpha = (fraction * 2f).coerceAtMost(1f)
        rotation = 0f
        armed = distance >= if (armed) 84 else 96
        if (armed && !ticked) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            ticked = true
        }
        invalidate()
    }

    fun release(distance: Int): Boolean {
        if (refreshing) return false
        drag(distance)
        if (!armed) {
            dismiss()
            return false
        }
        refreshing = true
        fraction = 1f
        invalidate()
        animate().translationY(12 * density).setDuration(220)
            .setInterpolator(OvershootInterpolator(0.9f)).withEndAction {
                if (refreshing && ValueAnimator.areAnimatorsEnabled()) spin()
            }.start()
        postDelayed(timeout, 20000)
        return true
    }

    private fun spin() {
        rotation = 0f
        animate().rotation(360f).setDuration(770).setInterpolator(LinearInterpolator())
            .withEndAction { if (refreshing && ValueAnimator.areAnimatorsEnabled()) spin() }.start()
    }

    fun dismiss() {
        if (visibility == GONE) return
        removeCallbacks(timeout)
        refreshing = false
        armed = false
        ticked = false
        animate().cancel()
        animate().translationY(-48 * density).alpha(0f).setDuration(175)
            .setInterpolator(AccelerateInterpolator()).withEndAction { visibility = GONE }.start()
    }

    override fun onDetachedFromWindow() {
        refreshing = false
        removeCallbacks(timeout)
        animate().cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val center = width * 0.5f
        val r = 10f * density
        canvas.drawArc(center-r, center-r, center+r, center+r,
            -95f + 140f * fraction, 20f + fraction * 270f, false, stroke)
    }
}
