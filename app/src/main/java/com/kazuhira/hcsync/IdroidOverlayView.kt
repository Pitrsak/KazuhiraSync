package com.kazuhira.hcsync

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import kotlin.random.Random

/**
 * Custom overlay view replicating the holographic projection of the MGSV iDroid.
 * Renders:
 * 1. Translucent teal wash over the camera feed.
 * 2. The soft horizontal light band the projector casts across the lower half.
 * 3. Darkened header / footer zones and edge vignette.
 * 4. Faint matrix dot grid.
 * 5. Procedural digital grain.
 * 6. Fine CRT scanlines.
 * 7. While [scanning]: a bright scan line sweeping down the feed with a fading trail.
 * 8. [flash]: a quick shutter flash when a target scan is captured.
 */
class IdroidOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        /**
         * Grades the camera feed like the iDroid projection: desaturated and pushed into teal.
         * Needs a TextureView-backed PreviewView (COMPATIBLE mode) and API 31+; older devices
         * rely on the heavier overlay wash instead.
         */
        fun applyHoloColorGrade(view: View) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            val lr = 0.2126f
            val lg = 0.7152f
            val lb = 0.0722f
            // Luminance mapped onto a deep teal ramp (R low, G/B high). Kept dark so the white HUD text
            // still reads when the camera faces a bright window or table
            val matrix = ColorMatrix(floatArrayOf(
                lr * 0.30f, lg * 0.30f, lb * 0.30f, 0f, 6f,
                lr * 0.55f, lg * 0.55f, lb * 0.55f, 0f, 22f,
                lr * 0.62f, lg * 0.62f, lb * 0.62f, 0f, 30f,
                0f, 0f, 0f, 1f, 0f
            ))
            view.setRenderEffect(
                RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
            )
        }
    }

    private val gradedFeed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private val washPaint = Paint().apply {
        // Lighter wash when the feed itself is already colour graded
        color = if (gradedFeed) Color.parseColor("#59104656") else Color.parseColor("#A6134A5C")
    }
    private val scanlinePaint = Paint().apply {
        color = ContextCompat.getColor(context, R.color.idroid_scanline)
        strokeWidth = 1f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.idroid_grid_dot)
        style = Paint.Style.FILL
    }
    private val gridSpacing = 14f * resources.displayMetrics.density
    private val dotRadius = 0.8f * resources.displayMetrics.density
    // Dot grid and scanlines are tiled pattern paints, so a frame of the scan sweep is a few fills
    private val gridPaint = Paint()
    private val linesPaint = Paint()
    private val bandPaint = Paint()
    private val zonePaint = Paint()
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var noisePaint: Paint? = null

    private val density = resources.displayMetrics.density
    private val sweepLinePaint = Paint().apply {
        color = ContextCompat.getColor(context, R.color.idroid_cyan_bright)
        strokeWidth = 1.5f * density
    }
    private val sweepTrailPaint = Paint()
    private val sweepTrailHeight = 72f * density
    private var sweepPhase = 0f
    private var sweepAnimator: ValueAnimator? = null

    private val flashPaint = Paint().apply { color = Color.WHITE }
    private var flashAlpha = 0f
    private var flashAnimator: ValueAnimator? = null

    /** Sweeps a scan line over the feed while a target is being analysed. */
    var scanning = false
        set(value) {
            if (field == value) return
            field = value
            sweepAnimator?.cancel()
            sweepAnimator = null
            if (value && ValueAnimator.areAnimatorsEnabled()) {
                sweepAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 1800
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        sweepPhase = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
            invalidate()
        }

    /** Shutter flash for a captured scan. */
    fun flash() {
        flashAnimator?.cancel()
        flashAnimator = ValueAnimator.ofFloat(0.32f, 0f).apply {
            duration = 260
            addUpdateListener {
                flashAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        sweepAnimator?.cancel()
        flashAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    init {
        initNoiseShader()
        initPatternShaders()
    }

    private fun initPatternShaders() {
        val cell = gridSpacing.toInt().coerceAtLeast(4)
        val gridTile = Bitmap.createBitmap(cell, cell, Bitmap.Config.ARGB_8888)
        Canvas(gridTile).drawCircle(cell / 2f, cell / 2f, dotRadius, dotPaint)
        gridPaint.shader = BitmapShader(gridTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

        val step = (3f * resources.displayMetrics.density).toInt().coerceAtLeast(2)
        val lineTile = Bitmap.createBitmap(1, step, Bitmap.Config.ARGB_8888)
        lineTile.setPixel(0, 0, scanlinePaint.color)
        linesPaint.shader = BitmapShader(lineTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private fun initNoiseShader() {
        try {
            val size = 64
            val noiseBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(size * size)
            val random = Random(42) // Consistent grain pattern
            for (i in pixels.indices) {
                val v = random.nextInt(170, 255)
                val alpha = random.nextInt(4, 14)
                pixels[i] = Color.argb(alpha, (v * 0.75f).toInt(), v, v)
            }
            noiseBmp.setPixels(pixels, 0, size, 0, 0, size, size)
            noisePaint = Paint().apply {
                shader = BitmapShader(noiseBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }
        } catch (e: Exception) {
            noisePaint = null
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val band = ContextCompat.getColor(context, R.color.idroid_glow_band)

        // Horizontal projector light band, brightest a little below centre
        bandPaint.shader = LinearGradient(
            0f, h * 0.42f, 0f, h * 0.82f,
            intArrayOf(Color.TRANSPARENT, band, Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        // Darker header and footer zones keep the HUD text crisp
        zonePaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(
                Color.parseColor("#80062029"), Color.TRANSPARENT,
                Color.TRANSPARENT, Color.parseColor("#8C062029")
            ),
            floatArrayOf(0f, 0.16f, 0.84f, 1f),
            Shader.TileMode.CLAMP
        )

        sweepTrailPaint.shader = LinearGradient(
            0f, 0f, 0f, sweepTrailHeight,
            Color.TRANSPARENT, ContextCompat.getColor(context, R.color.idroid_glow_band),
            Shader.TileMode.CLAMP
        )

        val radius = Math.hypot(w.toDouble(), h.toDouble()).toFloat() * 0.6f
        vignettePaint.shader = RadialGradient(
            w / 2f, h * 0.55f, radius,
            intArrayOf(Color.TRANSPARENT, Color.parseColor("#3304161D"), ContextCompat.getColor(context, R.color.idroid_holo_vignette)),
            floatArrayOf(0.45f, 0.8f, 1.0f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        canvas.drawRect(0f, 0f, w, h, washPaint)
        canvas.drawRect(0f, 0f, w, h, bandPaint)
        canvas.drawRect(0f, 0f, w, h, zonePaint)
        noisePaint?.let { canvas.drawRect(0f, 0f, w, h, it) }

        canvas.drawRect(0f, 0f, w, h, gridPaint)
        canvas.drawRect(0f, 0f, w, h, linesPaint)

        canvas.drawRect(0f, 0f, w, h, vignettePaint)

        if (scanning && sweepAnimator != null) {
            val y = sweepPhase * h
            canvas.save()
            canvas.translate(0f, y - sweepTrailHeight)
            canvas.drawRect(0f, 0f, w, sweepTrailHeight, sweepTrailPaint)
            canvas.restore()
            canvas.drawLine(0f, y, w, y, sweepLinePaint)
        }

        if (flashAlpha > 0f) {
            flashPaint.alpha = (255 * flashAlpha).toInt()
            canvas.drawRect(0f, 0f, w, h, flashPaint)
        }
    }
}
