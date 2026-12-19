package com.example.voiceanswer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Флип-часы в стиле HTC (графит), 24-часовой формат: карточки со швом, цифры переворачиваются при смене минуты. */
class FlipClockView(c: Context) : View(c) {
    private val d = c.resources.displayMetrics.density
    private val cardW = 40f * d
    private val cardH = 58f * d
    private val gap = 6f * d
    private val colonGap = 24f * d
    private val dateH = 22f * d
    private val radius = 6f * d

    private var cur = "0000"
    private var prev = "0000"
    private var anim = 1f // 1 — анимации нет
    private var animator: ValueAnimator? = null
    private val handler = Handler(Looper.getMainLooper())

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(245, 245, 247)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textSize = cardH * 0.78f
        textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(170, 172, 178)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textSize = 12f * d
        letterSpacing = 0.06f
    }
    private val dateFmt = SimpleDateFormat("EEE, d MMMM", Locale("ru"))

    private val tick = object : Runnable {
        override fun run() {
            update(true)
            val now = System.currentTimeMillis()
            handler.postDelayed(this, 60000L - now % 60000L + 80L)
        }
    }

    init {
        cur = timeNow()
        prev = cur
    }

    private fun timeNow(): String {
        val cal = Calendar.getInstance()
        return String.format(Locale.US, "%02d%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    private fun update(animate: Boolean) {
        val n = timeNow()
        if (n == cur) return
        prev = cur
        cur = n
        animator?.cancel()
        if (animate) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 520
                addUpdateListener { anim = it.animatedValue as Float; invalidate() }
                start()
            }
        } else {
            anim = 1f
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        update(false)
        handler.removeCallbacks(tick)
        val now = System.currentTimeMillis()
        handler.postDelayed(tick, 60000L - now % 60000L + 80L)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tick)
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun totalW() = 4 * cardW + 2 * gap + colonGap

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension((totalW() + 16f * d).toInt(), (cardH + dateH + 12f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val x0 = (width - totalW()) / 2f
        val y0 = dateH + 4f * d
        paint.shader = null
        c.drawText(dateFmt.format(Date()).uppercase(Locale("ru")), x0, dateH - 4f * d, labelPaint)
        val xs = floatArrayOf(x0, x0 + cardW + gap, x0 + 2 * cardW + gap + colonGap, x0 + 3 * cardW + 2 * gap + colonGap)
        for (i in 0 until 4) drawCard(c, xs[i], y0, cur[i], prev[i], if (cur[i] != prev[i]) anim else 1f)
        // двоеточие
        val mx = x0 + 2 * cardW + gap + colonGap / 2f
        paint.color = Color.rgb(230, 230, 232)
        c.drawCircle(mx, y0 + cardH * 0.36f, 2.6f * d, paint)
        c.drawCircle(mx, y0 + cardH * 0.64f, 2.6f * d, paint)
    }

    private fun drawCard(c: Canvas, x: Float, y: Float, now: Char, old: Char, p: Float) {
        val seam = y + cardH / 2f
        // статичные половины: верх — новая цифра, низ — старая (пока не долистали)
        val bottomStatic = if (p < 1f) old else now
        drawHalf(c, x, y, now, true, 1f, shadow = false)
        drawHalf(c, x, y, bottomStatic, false, 1f, shadow = true)
        if (p < 1f) {
            if (p < 0.5f) {
                val sy = 1f - p * 2f
                drawHalf(c, x, y, old, true, sy, shadow = false)
            } else {
                val sy = (p - 0.5f) * 2f
                drawHalf(c, x, y, now, false, sy, shadow = true)
            }
        }
        // шов и петли
        paint.shader = null
        paint.color = Color.rgb(6, 6, 8)
        c.drawRect(x, seam - 1.2f * d, x + cardW, seam + 0.8f * d, paint)
        paint.color = Color.rgb(95, 98, 105)
        c.drawRect(x, seam + 0.8f * d, x + cardW, seam + 1.6f * d, paint)
        paint.color = Color.rgb(14, 14, 16)
        c.drawRect(x - 1.5f * d, seam - 4f * d, x + 1.5f * d, seam + 4f * d, paint)
        c.drawRect(x + cardW - 1.5f * d, seam - 4f * d, x + cardW + 1.5f * d, seam + 4f * d, paint)
    }

    private fun drawHalf(c: Canvas, x: Float, y: Float, ch: Char, top: Boolean, sy: Float, shadow: Boolean) {
        val seam = y + cardH / 2f
        c.save()
        c.scale(1f, sy, x, seam)
        val clip = if (top) RectF(x, y, x + cardW, seam) else RectF(x, seam, x + cardW, y + cardH)
        c.clipRect(clip)
        val card = Path().apply { addRoundRect(RectF(x, y, x + cardW, y + cardH), radius, radius, Path.Direction.CW) }
        c.clipPath(card)
        if (top) {
            paint.shader = LinearGradient(0f, y, 0f, seam, Color.rgb(78, 80, 86), Color.rgb(52, 54, 59), Shader.TileMode.CLAMP)
        } else {
            paint.shader = LinearGradient(0f, seam, 0f, y + cardH, Color.rgb(40, 42, 46), Color.rgb(24, 25, 28), Shader.TileMode.CLAMP)
        }
        c.drawRect(clip, paint)
        // цифра по центру шва
        val b = android.graphics.Rect()
        digitPaint.getTextBounds("0", 0, 1, b)
        val base = seam + b.height() / 2f + cardH * 0.02f
        c.drawText(ch.toString(), x + cardW / 2f, base, digitPaint)
        if (shadow) {
            val sh = cardH * 0.07f
            paint.shader = LinearGradient(0f, seam, 0f, seam + sh, Color.argb(160, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(x, seam, x + cardW, seam + sh, paint)
        }
        paint.shader = null
        if (top) {
            paint.color = Color.rgb(130, 133, 140)
            c.drawRect(x + radius / 2f, y, x + cardW - radius / 2f, y + 1f * d, paint)
        }
        c.restore()
    }
}
