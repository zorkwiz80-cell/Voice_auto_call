@file:Suppress("DEPRECATION")

package com.example.voiceanswer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.net.Uri
import java.io.File
import java.util.Random
import kotlin.math.max
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Фоновые темы приложения: новогодняя, зимняя, летняя, весенняя, осенняя и своя картинка. */
object Backgrounds {

    class Opt(val id: String, val name: String)

    val options = listOf(
        Opt("none", "Без темы"),
        Opt("newyear", "Новогодняя"),
        Opt("winter", "Зимняя"),
        Opt("summer", "Летняя"),
        Opt("spring", "Весенняя"),
        Opt("autumn", "Осенняя"),
        Opt("ligaz", "Liga_Z"),
        Opt("custom", "Своя картинка"),
        Opt("LiquidGlass", "Liquid Glass")
    )

    private fun customFile(c: Context) = File(c.applicationContext.filesDir, "custom_bg.jpg")

    fun hasCustom(c: Context): Boolean = customFile(c).exists()

    private var cachedVer = -1L
    private var cachedBmp: Bitmap? = null

    private fun loadCustom(c: Context): Bitmap? {
        val ver = Prefs.customBgVersion(c)
        if (ver == cachedVer && cachedBmp != null) return cachedBmp
        val f = customFile(c)
        if (!f.exists()) return null
        val bmp = try {
            BitmapFactory.decodeFile(f.absolutePath)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
        cachedBmp = bmp
        cachedVer = ver
        return bmp
    }

    private var nyBmp: Bitmap? = null

    /** Верхняя кромка новогодней темы: еловые лапы, гирлянды и звезда (картинка с прозрачным фоном). */
    private fun nyTop(c: Context): Bitmap? {
        nyBmp?.let { return it }
        return try {
            val o = BitmapFactory.Options()
            o.inScaled = false
            BitmapFactory.decodeResource(c.applicationContext.resources, R.drawable.ny_top, o).also { nyBmp = it }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private var artKind: String? = null
    private var artBmp: Bitmap? = null

    private var glowBmp: Bitmap? = null

    /** Светящаяся эмблема стража для темы Liga_Z (прозрачный слой, пульсирует поверх фона). */
    private fun ligazGlow(c: Context): Bitmap? {
        glowBmp?.let { return it }
        return try {
            val o = BitmapFactory.Options()
            o.inScaled = false
            BitmapFactory.decodeResource(c.applicationContext.resources, R.drawable.ligaz_glow, o).also { glowBmp = it }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** Готовая картина сезона (зима, лето, весна, осень); null — тогда фон рисуется кодом. */
    private fun seasonArt(c: Context, id: String): Bitmap? {
        if (id == "LiquidGlass") return null
        if (artKind == id && artBmp != null) return artBmp
        val res = when (id) {
            "ligaz" -> R.drawable.bg_ligaz
            "winter" -> R.drawable.bg_winter
            "summer" -> R.drawable.bg_summer
            "spring" -> R.drawable.bg_spring
            else -> R.drawable.bg_autumn
        }
        return try {
            val o = BitmapFactory.Options()
            o.inScaled = false
            val b = BitmapFactory.decodeResource(c.applicationContext.resources, res, o)
            artBmp = b
            artKind = id
            b
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** Рисунок фона для темы; null — без темы (или своя картинка ещё не выбрана). */
    fun drawable(c: Context, id: String): Drawable? = when (id) {
        "newyear" -> SeasonDrawable(id, nyTop(c))
        "winter", "summer", "spring", "autumn" -> SeasonDrawable(id, null, seasonArt(c, id))
        "ligaz" -> SeasonDrawable(id, null, seasonArt(c, id), ligazGlow(c))
        "custom" -> loadCustom(c)?.let { CustomDrawable(it) }
        "LiquidGlass" -> SeasonDrawable("LiquidGlass", null, null)
        else -> null
    }

    /** Сохраняет выбранную картинку (уменьшив её) как фон. Возвращает true при успехе. */
    fun saveCustom(c: Context, uri: Uri): Boolean {
        val app = c.applicationContext
        return try {
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
            val o = BitmapFactory.Options()
            o.inSampleSize = sample
            val bmp = app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } ?: return false
            val tmp = File(app.filesDir, "custom_bg.tmp")
            tmp.outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 88, out) }
            val dst = customFile(app)
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) return false
            Prefs.setCustomBgVersion(app, System.currentTimeMillis())
            cachedBmp = null
            cachedVer = -1L
            true
        } catch (e: Exception) {
            false
        } catch (e: OutOfMemoryError) {
            false
        }
    }
}

/** Своя картинка: растягивается на весь экран без искажений и слегка затемняется. */
class CustomDrawable(private val bmp: Bitmap) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val scrim = Paint()

    init {
        scrim.color = 0x66000000
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val scale = max(w / bmp.width, h / bmp.height)
        val dx = (w - bmp.width * scale) / 2f
        val dy = (h - bmp.height * scale) / 2f
        canvas.save()
        canvas.clipRect(b)
        canvas.translate(b.left + dx, b.top + dy)
        canvas.scale(scale, scale)
        canvas.drawBitmap(bmp, 0f, 0f, paint)
        canvas.restore()
        canvas.drawRect(b, scrim)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/**
 * Сезонные фоны, нарисованные кодом. Неподвижная часть (небо, холмы, деревья) рисуется один раз
 * в картинку, на каждом кадре добавляется только движение: снег, облака, лепестки, листья, бабочки.
 */
class SeasonDrawable(private val kind: String, private val topBand: Bitmap? = null, private val art: Bitmap? = null, private val glowLayer: Bitmap? = null) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private var tickScheduled = false
    private val tick = Runnable {
        tickScheduled = false
        invalidateSelf()
    }
    private val t0 = SystemClock.uptimeMillis()
    private var cache: Bitmap? = null

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        if (!visible) {
            unscheduleSelf(tick)
            tickScheduled = false
        }
        return super.setVisible(visible, restart)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width()
        val h = b.height()
        if (w <= 0 || h <= 0) return
        var bmp = cache
        if (bmp == null || bmp.width != w || bmp.height != h) {
            bmp?.recycle()
            bmp = try {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            } catch (e: OutOfMemoryError) {
                null
            }
            cache = bmp
            if (bmp != null) {
                val c = Canvas(bmp)
                drawScene(c, Rect(0, 0, w, h))
                val band = topBand
                if (kind == "newyear" && band != null) {
                    val bh = (w.toFloat() * band.height / band.width).toInt()
                    c.drawBitmap(band, Rect(0, 0, band.width, band.height), Rect(0, 0, w, bh), Paint(Paint.FILTER_BITMAP_FLAG))
                }
            }
        }
        if (bmp == null) {
            drawScene(canvas, b)
            return
        }
        canvas.save()
        canvas.clipRect(b)
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.drawBitmap(bmp, 0f, 0f, null)
        val t = (SystemClock.uptimeMillis() - t0) / 1000f
        drawDynamic(canvas, w.toFloat(), h.toFloat(), t)
        canvas.restore()
        if (!tickScheduled) {
            tickScheduled = true
            scheduleSelf(tick, SystemClock.uptimeMillis() + (if (kind == "ligaz") 33L else 50L))
        }
    }

    // ------------------------------------------------------------------ неподвижная часть

    private fun drawScene(canvas: Canvas, b: Rect) {
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.save()
        canvas.clipRect(b)
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        val pic = art
        if (pic != null && kind != "newyear") {
            val sc = max(w / pic.width, h / pic.height)
            val dx = (w - pic.width * sc) / 2f
            val dy = (h - pic.height * sc) / 2f
            canvas.drawBitmap(pic, null, RectF(dx, dy, dx + pic.width * sc, dy + pic.height * sc), Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            return
        }
        when (kind) {
            "newyear" -> {
                sky(canvas, w, h, intArrayOf(0xFF0A1236.toInt(), 0xFF5A0F2E.toInt()), floatArrayOf(0f, 1f))
                fir(canvas, w * 0.06f, h * 1.0f, w * 0.40f, h * 0.30f, 1)
                fir(canvas, w * 0.94f, h * 1.0f, w * 0.34f, h * 0.25f, 2)
            }
            "ligaz" -> sky(canvas, w, h, intArrayOf(0xFF161820.toInt(), 0xFF050508.toInt()), floatArrayOf(0f, 1f))
            "LiquidGlass" -> { }
            "winter" -> winterScene(canvas, w, h)
            "summer" -> summerScene(canvas, w, h)
            "spring" -> springScene(canvas, w, h)
            else -> autumnScene(canvas, w, h)
        }
        canvas.restore()
    }

    private fun sky(canvas: Canvas, w: Float, h: Float, colors: IntArray, pos: FloatArray) {
        paint.shader = LinearGradient(0f, 0f, 0f, h, colors, pos, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    /** Холм: плавная волнистая линия, залитая градиентом до низа экрана. */
    private fun hill(canvas: Canvas, w: Float, h: Float, base: Float, amp: Float, freq: Float, phase: Float, c1: Int, c2: Int) {
        path.reset()
        path.moveTo(0f, h)
        var x = 0f
        val step = w / 48f
        while (x <= w + step) {
            val u = x / w * 6.2832f
            val y = base + sin(u * freq + phase) * amp + sin(u * freq * 2.3f + phase * 1.7f) * amp * 0.4f
            path.lineTo(x, y)
            x += step
        }
        path.lineTo(w, h)
        path.close()
        paint.shader = LinearGradient(0f, base - amp, 0f, h, c1, c2, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
        paint.shader = null
    }

    private fun mountains(canvas: Canvas, w: Float, h: Float, base: Float, peak: Float, seed: Int, c1: Int, c2: Int) {
        val rnd = Random(seed.toLong())
        path.reset()
        path.moveTo(0f, h)
        path.lineTo(0f, base)
        val n = 7
        for (i in 0 until n) {
            val x1 = w * (i + 0.5f) / n
            val x2 = w * (i + 1f) / n
            path.lineTo(x1, base - peak * (0.45f + rnd.nextFloat() * 0.55f))
            path.lineTo(x2, base - peak * (0.05f + rnd.nextFloat() * 0.2f))
        }
        path.lineTo(w, h)
        path.close()
        paint.shader = LinearGradient(0f, base - peak, 0f, base, c1, c2, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
        paint.shader = null
    }

    private fun pine(canvas: Canvas, x: Float, baseY: Float, size: Float, color: Int, snow: Boolean) {
        paint.style = Paint.Style.FILL
        for (k in 0 until 3) {
            val yb = baseY - size * 0.28f * k
            val yt = yb - size * 0.42f
            val half = size * 0.30f * (1f - k * 0.22f)
            paint.color = color
            path.reset()
            path.moveTo(x, yt)
            path.lineTo(x + half, yb)
            path.lineTo(x - half, yb)
            path.close()
            canvas.drawPath(path, paint)
            if (snow) {
                paint.color = 0xE6FFFFFF.toInt()
                path.reset()
                path.moveTo(x, yt)
                path.lineTo(x + half * 0.55f, yt + (yb - yt) * 0.55f)
                path.lineTo(x - half * 0.55f, yt + (yb - yt) * 0.55f)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
        paint.color = 0xFF3B2A1E.toInt()
        canvas.drawRect(x - size * 0.03f, baseY, x + size * 0.03f, baseY + size * 0.08f, paint)
    }

    /** Лиственное дерево: ствол и крона из множества кружков разных оттенков. */
    private fun roundTree(canvas: Canvas, x: Float, baseY: Float, size: Float, crown: IntArray, seed: Int) {
        val rnd = Random(seed.toLong())
        paint.style = Paint.Style.FILL
        paint.color = 0xFF4A2E1B.toInt()
        path.reset()
        path.moveTo(x - size * 0.05f, baseY)
        path.lineTo(x - size * 0.025f, baseY - size * 0.55f)
        path.lineTo(x + size * 0.025f, baseY - size * 0.55f)
        path.lineTo(x + size * 0.05f, baseY)
        path.close()
        canvas.drawPath(path, paint)
        val cx = x
        val cy = baseY - size * 0.72f
        for (i in 0 until 46) {
            val a = rnd.nextFloat() * 6.2832f
            val d = sqrt(rnd.nextFloat()) * size * 0.36f
            val r = size * (0.09f + rnd.nextFloat() * 0.09f)
            val c = crown[rnd.nextInt(crown.size)]
            paint.color = Color.argb(235, Color.red(c), Color.green(c), Color.blue(c))
            canvas.drawCircle(cx + cos(a) * d * 1.1f, cy + sin(a) * d * 0.85f, r, paint)
        }
    }

    private fun winterScene(canvas: Canvas, w: Float, h: Float) {
        sky(canvas, w, h, intArrayOf(0xFF081A38.toInt(), 0xFF2B5C8F.toInt(), 0xFFBBD7EC.toInt()), floatArrayOf(0f, 0.55f, 0.82f))
        // луна с мягким свечением
        paint.style = Paint.Style.FILL
        paint.color = 0x22F4F1DE
        canvas.drawCircle(w * 0.78f, h * 0.10f, w * 0.17f, paint)
        paint.color = 0x33F4F1DE
        canvas.drawCircle(w * 0.78f, h * 0.10f, w * 0.12f, paint)
        paint.color = 0xFFF6F3E4.toInt()
        canvas.drawCircle(w * 0.78f, h * 0.10f, w * 0.065f, paint)
        paint.color = 0x22B8B49A
        canvas.drawCircle(w * 0.76f, h * 0.095f, w * 0.014f, paint)
        canvas.drawCircle(w * 0.80f, h * 0.11f, w * 0.01f, paint)
        mountains(canvas, w, h, h * 0.70f, h * 0.17f, 4, 0xFFE9F3FB.toInt(), 0xFF7FA6C9.toInt())
        mountains(canvas, w, h, h * 0.76f, h * 0.10f, 9, 0xFFD3E4F2.toInt(), 0xFF5F8AB2.toInt())
        hill(canvas, w, h, h * 0.80f, h * 0.018f, 1.3f, 0.5f, 0xFFF4F9FD.toInt(), 0xFFC2D8EA.toInt())
        pine(canvas, w * 0.10f, h * 0.83f, w * 0.34f, 0xFF123A44.toInt(), true)
        pine(canvas, w * 0.27f, h * 0.84f, w * 0.22f, 0xFF174A52.toInt(), true)
        pine(canvas, w * 0.90f, h * 0.835f, w * 0.30f, 0xFF123A44.toInt(), true)
        pine(canvas, w * 0.74f, h * 0.845f, w * 0.20f, 0xFF174A52.toInt(), true)
        hill(canvas, w, h, h * 0.89f, h * 0.02f, 1.0f, 2.0f, 0xFFFFFFFF.toInt(), 0xFFD5E4F2.toInt())
    }

    private fun summerScene(canvas: Canvas, w: Float, h: Float) {
        sky(canvas, w, h, intArrayOf(0xFF1C74D0.toInt(), 0xFF6DBDF2.toInt(), 0xFFEAF7FF.toInt()), floatArrayOf(0f, 0.5f, 0.78f))
        // солнце
        val cx = w * 0.78f
        val cy = h * 0.12f
        paint.style = Paint.Style.FILL
        paint.color = 0x22FFF1A8
        canvas.drawCircle(cx, cy, w * 0.26f, paint)
        paint.color = 0x33FFF1A8
        canvas.drawCircle(cx, cy, w * 0.18f, paint)
        paint.color = 0xFFFFE680.toInt()
        canvas.drawCircle(cx, cy, w * 0.095f, paint)
        paint.color = 0xFFFFF7CC.toInt()
        canvas.drawCircle(cx, cy, w * 0.07f, paint)
        hill(canvas, w, h, h * 0.66f, h * 0.035f, 1.1f, 0.4f, 0xFF7FC4A8.toInt(), 0xFF5BA58B.toInt())
        hill(canvas, w, h, h * 0.72f, h * 0.03f, 1.5f, 2.2f, 0xFF63BE5E.toInt(), 0xFF3F9A47.toInt())
        // луг с цветами
        hill(canvas, w, h, h * 0.80f, h * 0.025f, 1.2f, 4.0f, 0xFF47B04A.toInt(), 0xFF237A33.toInt())
        val rnd = Random(31)
        val fc = intArrayOf(0xFFFFE14D.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF6B81.toInt(), 0xFFFF9F43.toInt(), 0xFFB388FF.toInt())
        paint.style = Paint.Style.FILL
        for (i in 0 until 90) {
            val x = rnd.nextFloat() * w
            val y = h * (0.82f + rnd.nextFloat() * 0.17f)
            val r = w * (0.004f + (y / h - 0.8f) * 0.03f)
            paint.color = fc[rnd.nextInt(fc.size)]
            canvas.drawCircle(x, y, r, paint)
        }
    }

    private fun springScene(canvas: Canvas, w: Float, h: Float) {
        sky(canvas, w, h, intArrayOf(0xFF7EC8F0.toInt(), 0xFFCDEBFA.toInt(), 0xFFFDEBF1.toInt()), floatArrayOf(0f, 0.5f, 0.8f))
        hill(canvas, w, h, h * 0.68f, h * 0.03f, 1.2f, 1.0f, 0xFFB9E3B0.toInt(), 0xFF8CCB8A.toInt())
        val pinks = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFD0E1.toInt(), 0xFFFFA8C5.toInt(), 0xFFFF86B0.toInt())
        roundTree(canvas, w * 0.20f, h * 0.73f, w * 0.34f, pinks, 3)
        roundTree(canvas, w * 0.80f, h * 0.74f, w * 0.38f, pinks, 5)
        hill(canvas, w, h, h * 0.76f, h * 0.025f, 1.4f, 2.5f, 0xFF8EDB7A.toInt(), 0xFF53B04F.toInt())
        roundTree(canvas, w * 0.52f, h * 0.80f, w * 0.26f, pinks, 8)
        hill(canvas, w, h, h * 0.86f, h * 0.02f, 1.1f, 0.2f, 0xFF67C45A.toInt(), 0xFF2F8F3E.toInt())
        val rnd = Random(17)
        val fc = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFE14D.toInt(), 0xFFFF86B0.toInt(), 0xFFB388FF.toInt())
        paint.style = Paint.Style.FILL
        for (i in 0 until 70) {
            val x = rnd.nextFloat() * w
            val y = h * (0.88f + rnd.nextFloat() * 0.11f)
            paint.color = fc[rnd.nextInt(fc.size)]
            canvas.drawCircle(x, y, w * (0.004f + (y / h - 0.86f) * 0.03f), paint)
        }
    }

    private fun autumnScene(canvas: Canvas, w: Float, h: Float) {
        sky(canvas, w, h, intArrayOf(0xFF4B3566.toInt(), 0xFFE58A4F.toInt(), 0xFFFFD9A0.toInt()), floatArrayOf(0f, 0.55f, 0.8f))
        paint.style = Paint.Style.FILL
        paint.color = 0x33FFC070
        canvas.drawCircle(w * 0.70f, h * 0.55f, w * 0.30f, paint)
        paint.color = 0x55FFB347
        canvas.drawCircle(w * 0.70f, h * 0.55f, w * 0.20f, paint)
        paint.color = 0xFFFFD27A.toInt()
        canvas.drawCircle(w * 0.70f, h * 0.55f, w * 0.12f, paint)
        mountains(canvas, w, h, h * 0.66f, h * 0.10f, 12, 0xFF8A5A63.toInt(), 0xFF6B3F4E.toInt())
        hill(canvas, w, h, h * 0.70f, h * 0.03f, 1.1f, 0.8f, 0xFFC27A3A.toInt(), 0xFF8A4B25.toInt())
        val crown = intArrayOf(0xFFFF7A1A.toInt(), 0xFFD7263D.toInt(), 0xFFFFC53D.toInt(), 0xFFE0541F.toInt(), 0xFFB5651D.toInt())
        roundTree(canvas, w * 0.18f, h * 0.76f, w * 0.34f, crown, 21)
        roundTree(canvas, w * 0.84f, h * 0.77f, w * 0.38f, crown, 22)
        hill(canvas, w, h, h * 0.80f, h * 0.025f, 1.3f, 3.1f, 0xFFD9A441.toInt(), 0xFF9B5A1E.toInt())
        roundTree(canvas, w * 0.55f, h * 0.84f, w * 0.24f, crown, 23)
        hill(canvas, w, h, h * 0.89f, h * 0.02f, 1.0f, 1.0f, 0xFFB5651D.toInt(), 0xFF5E3413.toInt())
        // опавшие листья на земле
        val rnd = Random(41)
        paint.style = Paint.Style.FILL
        for (i in 0 until 60) {
            val x = rnd.nextFloat() * w
            val y = h * (0.9f + rnd.nextFloat() * 0.09f)
            val c = crown[rnd.nextInt(crown.size)]
            paint.color = Color.argb(220, Color.red(c), Color.green(c), Color.blue(c))
            canvas.save()
            canvas.rotate(rnd.nextFloat() * 360f, x, y)
            rect.set(x - w * 0.012f, y - w * 0.006f, x + w * 0.012f, y + w * 0.006f)
            canvas.drawOval(rect, paint)
            canvas.restore()
        }
    }

    /** Наряженная ёлка: разноцветные гирлянды, шарики и золотая звезда на макушке. */
    private fun fir(canvas: Canvas, bx: Float, by: Float, tw: Float, th: Float, seed: Int) {
        val tiers = 4
        val rnd = Random(seed.toLong())
        paint.style = Paint.Style.FILL
        paint.color = 0xFF5B3A1E.toInt()
        canvas.drawRect(bx - tw * 0.04f, by - th * 0.06f, bx + tw * 0.04f, by, paint)
        val green = intArrayOf(0xFF0E5A34.toInt(), 0xFF13703F.toInt(), 0xFF198A4C.toInt(), 0xFF1FA35A.toInt())
        val lamp = intArrayOf(0xFFFF3B47.toInt(), 0xFFFFD60A.toInt(), 0xFF2ECC71.toInt(), 0xFF3D9BFF.toInt(), 0xFFFF7AD9.toInt())
        val tierH = th * 0.30f
        for (t in 0 until tiers) {
            val yBottom = by - th * 0.05f - t * th * 0.21f
            val yTop = yBottom - tierH
            val half = tw * 0.5f * (1f - t * 0.2f)
            paint.color = green[t]
            path.reset()
            path.moveTo(bx, yTop)
            path.lineTo(bx + half, yBottom)
            path.lineTo(bx - half, yBottom)
            path.close()
            canvas.drawPath(path, paint)
        }
        // гирлянды: провисающие нити с лампочками на каждом ярусе
        for (t in 0 until tiers) {
            val yBottom = by - th * 0.05f - t * th * 0.21f
            val yTop = yBottom - tierH
            val half = tw * 0.5f * (1f - t * 0.2f)
            val yy = yTop + tierH * 0.62f
            val span = half * 0.62f
            val sag = tierH * 0.16f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = tw * 0.008f
            paint.color = 0xFF1E2A1E.toInt()
            path.reset()
            path.moveTo(bx - span, yy)
            path.quadTo(bx, yy + sag * 2f, bx + span, yy)
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            val n = 6
            for (q in 0..n) {
                val u = q / n.toFloat()
                val x = (1 - u) * (1 - u) * (bx - span) + 2 * u * (1 - u) * bx + u * u * (bx + span)
                val y = (1 - u) * (1 - u) * yy + 2 * u * (1 - u) * (yy + sag * 2f) + u * u * yy
                paint.color = lamp[(q + t) % lamp.size]
                canvas.drawCircle(x, y + tw * 0.012f, tw * 0.016f, paint)
            }
        }
        // шарики с бликом
        val ballCols = intArrayOf(0xFFE53935.toInt(), 0xFFFFC107.toInt(), 0xFF1E88E5.toInt(), 0xFFD81B60.toInt(), 0xFFF5F5F5.toInt())
        for (t in 0 until tiers) {
            val yBottom = by - th * 0.05f - t * th * 0.21f
            val yTop = yBottom - tierH
            val half = tw * 0.5f * (1f - t * 0.2f)
            for (q in 0 until 3) {
                val fy = yTop + tierH * (0.32f + rnd.nextFloat() * 0.6f)
                val span = half * ((fy - yTop) / tierH) * 0.85f
                val fx = bx + (rnd.nextFloat() * 2f - 1f) * span
                val r = tw * 0.028f
                paint.color = ballCols[rnd.nextInt(ballCols.size)]
                canvas.drawCircle(fx, fy, r, paint)
                paint.color = 0xAAFFFFFF.toInt()
                canvas.drawCircle(fx - r * 0.35f, fy - r * 0.35f, r * 0.3f, paint)
            }
        }
        // звезда на макушке
        val topY = by - th * 0.05f - (tiers - 1) * th * 0.21f - tierH
        val r = tw * 0.085f
        val cy = topY + r * 0.2f
        paint.color = 0xFFE8A91F.toInt()
        starPath(bx, cy, r, r * 0.42f)
        canvas.drawPath(path, paint)
        paint.color = 0xFFFFD54F.toInt()
        starPath(bx, cy, r * 0.82f, r * 0.34f)
        canvas.drawPath(path, paint)
        paint.color = 0xCCFFF3B0.toInt()
        canvas.drawCircle(bx - r * 0.12f, cy - r * 0.18f, r * 0.14f, paint)
    }

    private fun starPath(cx: Float, cy: Float, outer: Float, inner: Float) {
        path.reset()
        for (i in 0 until 10) {
            val an = Math.PI.toFloat() / 5f * i - Math.PI.toFloat() / 2f
            val rr = if (i % 2 == 0) outer else inner
            val x = cx + cos(an) * rr
            val y = cy + sin(an) * rr
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    // ------------------------------------------------------------------ движение

    /** Перевод координат картины (1080×2400) в координаты экрана при масштабе «заполнить». */
    private var artScale = 1f
    private var artDx = 0f
    private var artDy = 0f

    private fun ax(u: Float) = artDx + u * artScale
    private fun ay(v: Float) = artDy + v * artScale

    private fun drawDynamic(canvas: Canvas, w: Float, h: Float, t: Float) {
        val pic = art
        if (pic != null && kind != "newyear") {
            artScale = max(w / pic.width, h / pic.height)
            artDx = (w - pic.width * artScale) / 2f
            artDy = (h - pic.height * artScale) / 2f
        }
        val hasArt = pic != null
        when (kind) {
            "newyear" -> flakes(canvas, w, h, t, 55, 5, 0.003f, 0.008f, 0.03f, 0.08f, 0.01f, 0.03f, 1f)
            "ligaz" -> {
                val g = glowLayer
                if (g != null) {
                    // плавное «дыхание»: период 5 секунд, яркость от 30% до 100%
                    val k = 0.5f - 0.5f * cos(t * 6.2832f / 5f)
                    val a = (255f * (0.30f + 0.70f * k)).toInt().coerceIn(0, 255)
                    val gp = Paint(Paint.FILTER_BITMAP_FLAG)
                    gp.alpha = a
                    canvas.drawBitmap(g, null, RectF(artDx, artDy, artDx + g.width * artScale, artDy + g.height * artScale), gp)
                }
            }
            "winter" -> {
                twinkle(canvas, w, h, t)
                if (hasArt) cabinLife(canvas, t)
                flakes(canvas, w, h, t, 70, 5, 0.002f, 0.005f, 0.03f, 0.06f, 0.01f, 0.03f, 0.75f)
                flakes(canvas, w, h, t, 40, 8, 0.005f, 0.011f, 0.06f, 0.12f, 0.015f, 0.04f, 1f)
            }
            "summer" -> {
                clouds(canvas, w, h, t, 5, 0xCCFFFFFF.toInt(), 0.012f)
                if (hasArt) lakeGlints(canvas, t)
                butterflies(canvas, w, h, t, if (hasArt) 0.70f else 0.52f)
                drift(canvas, w, h, t)
            }
            "spring" -> {
                clouds(canvas, w, h, t, 3, 0xBBFFFFFF.toInt(), 0.008f)
                butterflies(canvas, w, h, t, if (hasArt) 0.68f else 0.52f)
                falling(canvas, w, h, t, 46, 7, intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFC1D9.toInt(), 0xFFFF8FB8.toInt()), 0.012f, 0.045f, 0.09f, 0.03f, 90f, false)
            }
            "LiquidGlass" -> glassScene(canvas, w, h, t)
            else -> {
                if (hasArt) fog(canvas, w, h, t)
                falling(canvas, w, h, t, 34, 9, intArrayOf(0xFFFF7A1A.toInt(), 0xFFD7263D.toInt(), 0xFFFFC53D.toInt(), 0xFF8B4513.toInt()), 0.024f, 0.05f, 0.10f, 0.05f, 120f, true)
            }
        }
    }

    /** Зима: дым из трубы домика и мерцающий свет в окнах. */
    private fun cabinLife(canvas: Canvas, t: Float) {
        paint.style = Paint.Style.FILL
        val fl = 0.75f + 0.25f * sin(t * 3.1f) * sin(t * 1.7f + 1f)
        for (wx in floatArrayOf(290f, 386f)) {
            paint.color = Color.argb((60 * fl).toInt(), 255, 190, 90)
            canvas.drawCircle(ax(wx), ay(1766f), 70f * artScale, paint)
        }
        for (i in 0 until 9) {
            val ph = (t * 0.22f + i / 9f) % 1f
            val x = ax(394f) + sin(t * 0.6f + i) * 14f * artScale + ph * 60f * artScale
            val y = ay(1612f) - ph * 230f * artScale
            val r = (7f + ph * 30f) * artScale
            paint.color = Color.argb(((1f - ph) * 70f).toInt(), 235, 240, 250)
            canvas.drawCircle(x, y, r, paint)
        }
    }

    /** Лето: блики солнца на воде озера. */
    private fun lakeGlints(canvas: Canvas, t: Float) {
        val rnd = Random(14)
        paint.style = Paint.Style.FILL
        for (i in 0 until 26) {
            val x = ax(560f + rnd.nextFloat() * 420f)
            val y = ay(1445f + rnd.nextFloat() * 160f)
            val ph = rnd.nextFloat() * 6.28f
            val a = (110 + 140 * sin(t * (1.5f + rnd.nextFloat()) + ph)).toInt().coerceIn(0, 255)
            paint.color = Color.argb(a, 255, 252, 225)
            rect.set(x - 16f * artScale, y - 2f * artScale, x + 16f * artScale, y + 2f * artScale)
            canvas.drawOval(rect, paint)
        }
    }

    /** Лето: пушинки одуванчиков медленно летят над лугом. */
    private fun drift(canvas: Canvas, w: Float, h: Float, t: Float) {
        val rnd = Random(61)
        paint.style = Paint.Style.FILL
        for (i in 0 until 16) {
            val x0 = rnd.nextFloat() * w
            val y0 = h * (0.6f + rnd.nextFloat() * 0.35f)
            val sp = w * (0.015f + rnd.nextFloat() * 0.02f)
            val x = (x0 + t * sp) % (w + 40f) - 20f
            val y = y0 + sin(t * 0.7f + i) * h * 0.02f - (t * h * 0.004f) % (h * 0.1f)
            paint.color = Color.argb(150, 255, 255, 255)
            canvas.drawCircle(x, y, w * 0.0035f, paint)
        }
    }

    /** Осень: лёгкий туман медленно плывёт над лесом. */
    private fun fog(canvas: Canvas, w: Float, h: Float, t: Float) {
        paint.style = Paint.Style.FILL
        for (i in 0 until 4) {
            val span = w * 1.8f
            val x = (t * w * (0.012f + 0.006f * i) + i * span / 4f) % span - w * 0.45f
            val y = ay(1420f + i * 70f)
            paint.color = Color.argb(26, 255, 214, 170)
            rect.set(x - w * 0.5f, y - h * 0.018f, x + w * 0.5f, y + h * 0.018f)
            canvas.drawOval(rect, paint)
            rect.set(x - w * 0.3f, y - h * 0.03f, x + w * 0.3f, y + h * 0.03f)
            paint.color = Color.argb(16, 255, 214, 170)
            canvas.drawOval(rect, paint)
        }
    }

    private fun flakes(
        canvas: Canvas, w: Float, h: Float, t: Float, count: Int, seed: Int,
        rMin: Float, rMax: Float, spMin: Float, spMax: Float, swMin: Float, swMax: Float, alphaK: Float
    ) {
        val rnd = Random(seed.toLong())
        paint.style = Paint.Style.FILL
        for (i in 0 until count) {
            val x0 = rnd.nextFloat() * w
            val y0 = rnd.nextFloat() * h
            val r = w * (rMin + rnd.nextFloat() * (rMax - rMin))
            val speed = h * (spMin + rnd.nextFloat() * (spMax - spMin))
            val sway = w * (swMin + rnd.nextFloat() * (swMax - swMin))
            val ph = rnd.nextFloat() * 6.28f
            val y = (y0 + t * speed) % (h + r * 4f) - r * 2f
            val x = x0 + sin(t * 0.8f + ph) * sway
            val a = ((110 + (r / w * 18000f).toInt().coerceAtMost(100)) * alphaK).toInt()
            paint.color = Color.argb(a, 255, 255, 255)
            canvas.drawCircle(x, y, r, paint)
        }
    }

    private fun glassScene(canvas: Canvas, w: Float, h: Float, t: Float) {
        // тёмная база
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF1A1A2E.toInt(), 0xFF0F0F1A.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.MIRROR)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        // мягкие блики на стекле
        val pulse = 0.5f + 0.5f * sin(t * 0.8f)
        val p1 = Paint(Paint.ANTI_ALIAS_FLAG)
        p1.shader = RadialGradient(w * 0.3f, h * 0.25f, w * 0.35f, intArrayOf(0x33FFFFFF.toInt(), 0x00FFFFFF.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(w * 0.3f, h * 0.25f, w * 0.35f, p1)
        val p2 = Paint(Paint.ANTI_ALIAS_FLAG)
        p2.shader = RadialGradient(w * 0.7f, h * 0.6f, w * 0.3f, intArrayOf((0x228888FF).toInt(), 0x000000FF.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(w * 0.7f, h * 0.6f, w * 0.3f, p2)
        val p3 = Paint(Paint.ANTI_ALIAS_FLAG)
        p3.shader = RadialGradient(w * 0.5f, h * 0.85f, w * 0.25f, intArrayOf((0x1AFFFFFF).toInt(), 0x00FFFFFF.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(w * 0.5f, h * 0.85f, w * 0.25f, p3)
    }

    private fun twinkle(canvas: Canvas, w: Float, h: Float, t: Float) {
        val rnd = Random(2)
        paint.style = Paint.Style.FILL
        for (i in 0 until 34) {
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h * 0.42f
            val r = w * (0.0022f + rnd.nextFloat() * 0.003f)
            val ph = rnd.nextFloat() * 6.28f
            val a = (150 + 100 * sin(t * (1.2f + rnd.nextFloat()) + ph)).toInt().coerceIn(30, 255)
            paint.color = Color.argb(a, 255, 255, 235)
            canvas.drawCircle(x, y, r, paint)
        }
    }

    private fun cloudAt(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(cx, cy, r, paint)
        canvas.drawCircle(cx + r * 1.1f, cy + r * 0.15f, r * 0.8f, paint)
        canvas.drawCircle(cx - r * 1.0f, cy + r * 0.2f, r * 0.7f, paint)
        rect.set(cx - r * 1.7f, cy + r * 0.2f, cx + r * 1.9f, cy + r * 0.95f)
        canvas.drawRoundRect(rect, r * 0.4f, r * 0.4f, paint)
    }

    /** Облака плывут слева направо и, уходя за край, появляются с другой стороны. */
    private fun clouds(canvas: Canvas, w: Float, h: Float, t: Float, count: Int, color: Int, speed: Float) {
        val rnd = Random(77)
        for (i in 0 until count) {
            val r = w * (0.05f + rnd.nextFloat() * 0.05f)
            val span = w + r * 8f
            val x0 = rnd.nextFloat() * span
            val sp = w * speed * (0.6f + rnd.nextFloat() * 0.8f)
            val x = (x0 + t * sp) % span - r * 4f
            val y = h * (0.06f + rnd.nextFloat() * 0.26f)
            cloudAt(canvas, x, y, r, color)
        }
    }

    private fun butterflies(canvas: Canvas, w: Float, h: Float, t: Float, yBase: Float) {
        val cols = intArrayOf(0xFFFF8A3D.toInt(), 0xFFFFE14D.toInt(), 0xFFFF6B9D.toInt())
        for (i in 0 until 3) {
            val x = w * (0.22f + 0.28f * i) + sin(t * 0.35f + i * 2f) * w * 0.12f
            val y = h * (yBase + 0.06f * i) + sin(t * 0.9f + i * 2.3f) * h * 0.025f
            val flap = 0.25f + 0.75f * abs(sin(t * 9f + i))
            val s = w * 0.022f
            paint.style = Paint.Style.FILL
            paint.color = cols[i]
            rect.set(x - s * 1.5f * flap, y - s, x, y + s * 0.8f)
            canvas.drawOval(rect, paint)
            rect.set(x, y - s, x + s * 1.5f * flap, y + s * 0.8f)
            canvas.drawOval(rect, paint)
            paint.color = 0xFF3A2A1E.toInt()
            rect.set(x - s * 0.12f, y - s * 0.7f, x + s * 0.12f, y + s * 0.7f)
            canvas.drawOval(rect, paint)
        }
    }

    /** Падающие лепестки или листья: покачиваются, вращаются, слегка сносятся ветром. */
    private fun falling(
        canvas: Canvas, w: Float, h: Float, t: Float, count: Int, seed: Int, colors: IntArray,
        size: Float, spMin: Float, spMax: Float, wind: Float, spin: Float, leaf: Boolean = false
    ) {
        val rnd = Random(seed.toLong())
        paint.style = Paint.Style.FILL
        for (i in 0 until count) {
            val x0 = rnd.nextFloat() * w
            val y0 = rnd.nextFloat() * h
            val s = w * size * (0.6f + rnd.nextFloat() * 0.8f)
            val speed = h * (spMin + rnd.nextFloat() * (spMax - spMin))
            val ph = rnd.nextFloat() * 6.28f
            val y = (y0 + t * speed) % (h + s * 4f) - s * 2f
            var x = x0 + sin(t * 0.9f + ph) * w * 0.04f + t * w * wind
            x = ((x % w) + w) % w
            val c = colors[rnd.nextInt(colors.size)]
            paint.color = Color.argb(215, Color.red(c), Color.green(c), Color.blue(c))
            canvas.save()
            canvas.rotate(ph * 57f + t * spin * (if (i % 2 == 0) 1f else -1f), x, y)
            if (leaf) {
                path.reset()
                for (q in 0 until 10) {
                    val an = q * 0.6283f - 1.5708f
                    val rr = if (q % 2 == 0) s * 1.1f else s * 0.46f
                    val px = x + cos(an) * rr
                    val py = y + sin(an) * rr
                    if (q == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, paint)
            } else {
                rect.set(x - s, y - s * 0.55f, x + s, y + s * 0.55f)
                canvas.drawOval(rect, paint)
            }
            canvas.restore()
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
