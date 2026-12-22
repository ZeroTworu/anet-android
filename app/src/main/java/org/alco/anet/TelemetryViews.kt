package org.alco.anet

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.DashPathEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.max
import kotlin.math.min

/**
 * Линейный пульс пинга ("Вы ───────●── 📶 58 мс Сеть/Туннель").
 * Отображает цветную линию (Красный / Жёлтый / Зелёный), бегущий импульс
 * и индикатор уровня сигнала (4 столбика) перед текстом задержки в мс.
 */
class PulseLineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        const val PULSE_RED = 0
        const val PULSE_YELLOW = 1
        const val PULSE_GREEN = 2
        const val PULSE_GRAY = 3

        val COLOR_RED = Color.parseColor("#FF5252")
        val COLOR_YELLOW = Color.parseColor("#FFC107")
        val COLOR_GREEN = Color.parseColor("#00E676")
        val COLOR_GRAY = Color.parseColor("#9E9E9E")
        val COLOR_TRACK_DIM = Color.parseColor("#2C2C30")
    }

    private var pulseColorCode: Int = PULSE_YELLOW
    private var rttMs: Long = -1L

    private val density = resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        color = COLOR_TRACK_DIM
    }

    private val activeLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        strokeCap = Paint.Cap.ROUND
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val barRect = RectF()
    private var animProgress = 0.65f

    private val pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2100L
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.RESTART
        interpolator = LinearInterpolator()
        addUpdateListener {
            animProgress = it.animatedValue as Float
            postInvalidateOnAnimation()
        }
    }

    fun updateState(colorCode: Int, rttMilliseconds: Long) {
        val changed = (this.pulseColorCode != colorCode || this.rttMs != rttMilliseconds)
        this.pulseColorCode = colorCode
        this.rttMs = rttMilliseconds
        if (changed) {
            invalidate()
        }
    }

    fun getActiveColor(): Int = when (pulseColorCode) {
        PULSE_RED -> COLOR_RED
        PULSE_YELLOW -> COLOR_YELLOW
        PULSE_GRAY -> COLOR_GRAY
        else -> COLOR_GREEN
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!pulseAnimator.isStarted) {
            pulseAnimator.start()
        }
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cy = h / 2f
        val activeColor = getActiveColor()

        // Область справа под 4 столбика сигнала (ширина ~18dp)
        val barsAreaWidth = 18f * density
        val gapBeforeBars = 8f * density
        val lineStartX = 4f * density
        val lineEndX = max(lineStartX + 12f * density, w - barsAreaWidth - gapBeforeBars)
        val lineLen = lineEndX - lineStartX

        // 1. Базовая подложка линии
        canvas.drawLine(lineStartX, cy, lineEndX, cy, trackPaint)

        // 2. Позиция бегущего импульса
        val dotX = if (pulseColorCode == PULSE_RED) {
            lineStartX + lineLen * 0.25f
        } else {
            lineStartX + lineLen * (0.12f + 0.78f * animProgress)
        }

        // 3. Градиентный след вдоль линии до точки импульса
        val transparentActive = Color.argb(
            40,
            Color.red(activeColor),
            Color.green(activeColor),
            Color.blue(activeColor)
        )
        val midActive = Color.argb(
            180,
            Color.red(activeColor),
            Color.green(activeColor),
            Color.blue(activeColor)
        )
        activeLinePaint.shader = LinearGradient(
            lineStartX,
            cy,
            lineEndX,
            cy,
            intArrayOf(transparentActive, midActive, activeColor, transparentActive),
            floatArrayOf(
                0f,
                max(0.05f, (dotX - lineStartX) / lineLen - 0.15f),
                min(0.95f, (dotX - lineStartX) / lineLen),
                1f
            ),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(lineStartX, cy, lineEndX, cy, activeLinePaint)

        // 4. Свечение вокруг точки (ореол)
        val glowRadius = 7.5f * density
        glowPaint.shader = RadialGradient(
            dotX,
            cy,
            glowRadius,
            intArrayOf(
                Color.argb(150, Color.red(activeColor), Color.green(activeColor), Color.blue(activeColor)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.2f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(dotX, cy, glowRadius, glowPaint)

        // 5. Ядро точки импульса
        dotPaint.color = activeColor
        canvas.drawCircle(dotX, cy, 3.2f * density, dotPaint)
        dotPaint.color = Color.WHITE
        canvas.drawCircle(dotX, cy, 1.3f * density, dotPaint)

        // 6. Рисуем 4 столбика уровня сигнала справа от линии
        val litBars = when (pulseColorCode) {
            PULSE_RED -> 0
            PULSE_YELLOW -> 2
            else -> when {
                rttMs in 1..85 -> 4
                rttMs in 86..170 -> 3
                rttMs > 170 -> 2
                else -> 0
            }
        }

        val barWidth = 2.6f * density
        val barSpacing = 1.8f * density
        val maxBarHeight = min(h * 0.72f, 12f * density)
        val barsStartX = w - barsAreaWidth + 1f * density
        val barsBottomY = cy + maxBarHeight / 2f

        for (i in 0 until 4) {
            val fraction = (i + 1) / 4f
            val barH = maxBarHeight * (0.32f + 0.68f * fraction)
            val left = barsStartX + i * (barWidth + barSpacing)
            val top = barsBottomY - barH
            barRect.set(left, top, left + barWidth, barsBottomY)
            barPaint.color = if (i < litBars) activeColor else COLOR_TRACK_DIM
            canvas.drawRoundRect(barRect, barWidth / 2f, barWidth / 2f, barPaint)
        }
    }
}

/**
 * Сегментированная шкала ответивших узлов (как в детекторе связности:
 * сначала узлы РФ/БС, затем глобальные внешние узлы).
 */
class ConnectivitySegmentsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var domesticOk: Int = 0
    private var domesticTotal: Int = 3
    private var globalOk: Int = 0
    private var globalTotal: Int = 3
    private var pulseColorCode: Int = PulseLineView.PULSE_YELLOW

    private val density = resources.displayMetrics.density
    private val segmentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val segRect = RectF()

    fun setProbes(
        domOk: Int,
        domTotal: Int,
        globOk: Int,
        globTotal: Int,
        colorCode: Int
    ) {
        this.domesticOk = domOk.coerceAtLeast(0)
        this.domesticTotal = domTotal.coerceAtLeast(1)
        this.globalOk = globOk.coerceAtLeast(0)
        this.globalTotal = globTotal.coerceAtLeast(1)
        this.pulseColorCode = colorCode
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val totalSegments = (domesticTotal + globalTotal).coerceAtLeast(1)
        val smallGap = 4f * density
        val groupGap = 9f * density
        val totalGapsWidth = (totalSegments - 2).coerceAtLeast(0) * smallGap + groupGap
        val segWidth = ((w - totalGapsWidth) / totalSegments).coerceAtLeast(4f * density)
        val segHeight = min(h, 4.5f * density)
        val top = (h - segHeight) / 2f
        val radius = segHeight / 2f

        val activeColor = when (pulseColorCode) {
            PulseLineView.PULSE_RED -> PulseLineView.COLOR_RED
            PulseLineView.PULSE_YELLOW -> PulseLineView.COLOR_YELLOW
            else -> PulseLineView.COLOR_GREEN
        }
        val dimColor = Color.parseColor("#2A2A2E")

        var x = 0f
        // Отрисовка сегментов РФ (БС)
        for (i in 0 until domesticTotal) {
            segRect.set(x, top, x + segWidth, top + segHeight)
            segmentPaint.color = if (i < domesticOk) activeColor else dimColor
            canvas.drawRoundRect(segRect, radius, radius, segmentPaint)
            x += segWidth + if (i == domesticTotal - 1) groupGap else smallGap
        }

        // Отрисовка сегментов внешнего интернета (Мир)
        for (i in 0 until globalTotal) {
            segRect.set(x, top, min(w, x + segWidth), top + segHeight)
            segmentPaint.color = if (i < globalOk) activeColor else dimColor
            canvas.drawRoundRect(segRect, radius, radius, segmentPaint)
            x += segWidth + smallGap
        }
    }
}

/**
 * Научный 60-точечный график скорости RX / TX с осями |__:
 * - левая ось Y: реальная линейная шкала скорости (Б/с, КБ/с, МБ/с, ГБ/с)
 * - нижняя ось X: временное окно 30 секунд (-30с .. 0с)
 */
class TelemetrySparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val HISTORY_SIZE = 60
        private const val WINDOW_SECONDS = 30
        private const val MIN_SCALE_BPS = 10.0 * 1024.0
        private val NICE_STEPS = doubleArrayOf(
            2.0, 4.0, 6.0, 8.0, 10.0,
            20.0, 40.0, 50.0, 80.0, 100.0,
            150.0, 200.0, 300.0, 400.0, 500.0,
            600.0, 800.0, 1000.0, 1024.0
        )
    }

    private var rxBpsHistory = LongArray(HISTORY_SIZE) { 0L }
    private var txBpsHistory = LongArray(HISTORY_SIZE) { 0L }
    private var hasRawBpsHistory = false

    private var rxCurve = FloatArray(HISTORY_SIZE) { 0f }
    private var txCurve = FloatArray(HISTORY_SIZE) { 0f }

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity

    private val rxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.7f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#00E676")
    }

    private val txStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#D9EEBC7A")
    }

    private val rxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val txFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(22, 238, 188, 122)
    }

    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = Color.parseColor("#66FFFFFF")
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f * density
        color = Color.parseColor("#22FFFFFF")
        pathEffect = DashPathEffect(floatArrayOf(3f * density, 3f * density), 0f)
    }

    private val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9AA0A6")
        textSize = 8.2f * scaledDensity
        typeface = Typeface.MONOSPACE
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val rxPath = Path()
    private val rxFillPath = Path()
    private val txPath = Path()
    private val txFillPath = Path()

    fun setSpeedHistory(newRxBps: LongArray, newTxBps: LongArray) {
        if (newRxBps.isEmpty() && newTxBps.isEmpty()) return
        hasRawBpsHistory = true
        rxBpsHistory = fitLongTail(newRxBps, HISTORY_SIZE)
        txBpsHistory = fitLongTail(newTxBps, HISTORY_SIZE)
        invalidate()
    }

    fun setCurves(newRx: FloatArray, newTx: FloatArray) {
        if (newRx.isNotEmpty()) {
            rxCurve = if (newRx.size == HISTORY_SIZE) newRx.clone() else resample(newRx, HISTORY_SIZE)
        }
        if (newTx.isNotEmpty()) {
            txCurve = if (newTx.size == HISTORY_SIZE) newTx.clone() else resample(newTx, HISTORY_SIZE)
        }
        invalidate()
    }

    fun pushFallbackSpeedSample(rxBps: Double, txBps: Double) {
        hasRawBpsHistory = true
        System.arraycopy(rxBpsHistory, 1, rxBpsHistory, 0, HISTORY_SIZE - 1)
        System.arraycopy(txBpsHistory, 1, txBpsHistory, 0, HISTORY_SIZE - 1)
        rxBpsHistory[HISTORY_SIZE - 1] = rxBps.coerceAtLeast(0.0).toLong()
        txBpsHistory[HISTORY_SIZE - 1] = txBps.coerceAtLeast(0.0).toLong()
        invalidate()
    }

    fun clearGraph() {
        hasRawBpsHistory = false
        for (i in 0 until HISTORY_SIZE) {
            rxCurve[i] = 0f
            txCurve[i] = 0f
            rxBpsHistory[i] = 0L
            txBpsHistory[i] = 0L
        }
        invalidate()
    }

    private fun fitLongTail(src: LongArray, targetLen: Int): LongArray {
        val out = LongArray(targetLen)
        if (src.isEmpty()) return out
        val copyLen = min(src.size, targetLen)
        System.arraycopy(src, src.size - copyLen, out, targetLen - copyLen, copyLen)
        return out
    }

    private fun resample(src: FloatArray, targetLen: Int): FloatArray {
        val out = FloatArray(targetLen)
        if (src.isEmpty()) return out
        for (i in 0 until targetLen) {
            val idx = (i * (src.size - 1) / max(1, targetLen - 1)).coerceIn(0, src.lastIndex)
            out[i] = src[idx].coerceIn(0f, 1f)
        }
        return out
    }

    private fun computeNiceMaxBps(rawPeakBps: Long): Double {
        if (rawPeakBps <= 0L) return MIN_SCALE_BPS
        val target = max(MIN_SCALE_BPS, rawPeakBps.toDouble() * 1.15)
        var unitFactor = 1.0
        while (target / unitFactor >= 1024.0 && unitFactor < 1024.0 * 1024.0 * 1024.0) {
            unitFactor *= 1024.0
        }
        val scaled = target / unitFactor
        for (step in NICE_STEPS) {
            if (step >= scaled) return step * unitFactor
        }
        return 1024.0 * unitFactor
    }

    private fun formatAxisSpeed(bps: Double): String {
        if (bps <= 0.5) return "0"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bps >= gb -> formatAxisNum(bps / gb) + " ГБ/с"
            bps >= mb -> formatAxisNum(bps / mb) + " МБ/с"
            bps >= kb -> formatAxisNum(bps / kb) + " КБ/с"
            else -> "${bps.toInt()} Б/с"
        }
    }

    private fun formatAxisNum(value: Double): String {
        val rounded = kotlin.math.round(value * 10.0) / 10.0
        return if (kotlin.math.abs(rounded - rounded.toLong().toDouble()) < 0.05) {
            rounded.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", rounded)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 20f || h <= 20f) return

        var maxRawBps = 0L
        if (hasRawBpsHistory) {
            for (i in 0 until HISTORY_SIZE) {
                if (rxBpsHistory[i] > maxRawBps) maxRawBps = rxBpsHistory[i]
                if (txBpsHistory[i] > maxRawBps) maxRawBps = txBpsHistory[i]
            }
        }
        val scaleMaxBps = computeNiceMaxBps(maxRawBps)

        val topLabel = formatAxisSpeed(scaleMaxBps)
        val midLabel = formatAxisSpeed(scaleMaxBps * 0.5)
        val zeroLabel = "0"

        val labelGap = 5f * density
        val maxYLabelW = max(
            axisLabelPaint.measureText(topLabel),
            max(axisLabelPaint.measureText(midLabel), axisLabelPaint.measureText(zeroLabel))
        )
        val plotLeft = max(36f * density, maxYLabelW + labelGap + 3f * density)
        val plotRight = w - 4f * density
        val fm = axisLabelPaint.fontMetrics
        val labelHeight = fm.descent - fm.ascent
        val plotTop = max(5f * density, labelHeight * 0.65f)
        val plotBottom = h - (labelHeight + 5f * density)
        val plotW = (plotRight - plotLeft).coerceAtLeast(8f)
        val plotH = (plotBottom - plotTop).coerceAtLeast(8f)
        val plotMidY = plotTop + plotH * 0.5f

        // 1. Сетка внутри области графика
        canvas.drawLine(plotLeft, plotTop, plotRight, plotTop, gridPaint)
        canvas.drawLine(plotLeft, plotMidY, plotRight, plotMidY, gridPaint)
        val xTick1 = plotLeft + plotW / 3f
        val xTick2 = plotLeft + (2f * plotW) / 3f
        canvas.drawLine(xTick1, plotTop, xTick1, plotBottom, gridPaint)
        canvas.drawLine(xTick2, plotTop, xTick2, plotBottom, gridPaint)

        // 2. Кривые RX / TX, строго ограниченные областью |__
        val normRx = FloatArray(HISTORY_SIZE)
        val normTx = FloatArray(HISTORY_SIZE)
        if (hasRawBpsHistory) {
            for (i in 0 until HISTORY_SIZE) {
                normRx[i] = (rxBpsHistory[i].toDouble() / scaleMaxBps).toFloat().coerceIn(0f, 1f)
                normTx[i] = (txBpsHistory[i].toDouble() / scaleMaxBps).toFloat().coerceIn(0f, 1f)
            }
        } else {
            for (i in 0 until HISTORY_SIZE) {
                normRx[i] = rxCurve[i].coerceIn(0f, 1f)
                normTx[i] = txCurve[i].coerceIn(0f, 1f)
            }
        }

        val saveCount = canvas.save()
        canvas.clipRect(plotLeft, plotTop - 1.5f * density, plotRight + 1.5f * density, plotBottom + 1f)

        buildSmoothPath(normTx, plotLeft, plotW, plotH, plotBottom, txPath, txFillPath)
        canvas.drawPath(txFillPath, txFillPaint)
        canvas.drawPath(txPath, txStrokePaint)

        buildSmoothPath(normRx, plotLeft, plotW, plotH, plotBottom, rxPath, rxFillPath)
        rxFillPaint.shader = LinearGradient(
            0f,
            plotTop,
            0f,
            plotBottom,
            intArrayOf(
                Color.argb(90, 0, 230, 118),
                Color.argb(8, 0, 230, 118)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(rxFillPath, rxFillPaint)
        canvas.drawPath(rxPath, rxStrokePaint)

        val lastRxNorm = normRx[HISTORY_SIZE - 1]
        if (lastRxNorm > 0.005f) {
            val endY = plotBottom - lastRxNorm * plotH
            dotPaint.color = Color.parseColor("#00E676")
            canvas.drawCircle(plotRight, endY, 2.3f * density, dotPaint)
            dotPaint.color = Color.WHITE
            canvas.drawCircle(plotRight, endY, 1.0f * density, dotPaint)
        }
        canvas.restoreToCount(saveCount)

        // 3. Оси |__ и засечки
        canvas.drawLine(plotLeft, plotTop, plotLeft, plotBottom, axisPaint)
        canvas.drawLine(plotLeft, plotBottom, plotRight, plotBottom, axisPaint)

        val tickLen = 2.5f * density
        // Засечки по оси Y
        canvas.drawLine(plotLeft - tickLen, plotTop, plotLeft, plotTop, axisPaint)
        canvas.drawLine(plotLeft - tickLen, plotMidY, plotLeft, plotMidY, axisPaint)
        canvas.drawLine(plotLeft - tickLen, plotBottom, plotLeft, plotBottom, axisPaint)
        // Засечки по оси X
        canvas.drawLine(plotLeft, plotBottom, plotLeft, plotBottom + tickLen, axisPaint)
        canvas.drawLine(xTick1, plotBottom, xTick1, plotBottom + tickLen, axisPaint)
        canvas.drawLine(xTick2, plotBottom, xTick2, plotBottom + tickLen, axisPaint)
        canvas.drawLine(plotRight, plotBottom, plotRight, plotBottom + tickLen, axisPaint)

        // 4. Подписи левой оси (скорость)
        axisLabelPaint.textAlign = Paint.Align.RIGHT
        val labelX = plotLeft - labelGap
        val topBaseline = max(-fm.ascent, plotTop - (fm.ascent + fm.descent) * 0.5f)
        val midBaseline = plotMidY - (fm.ascent + fm.descent) * 0.5f
        val zeroBaseline = plotBottom - (fm.ascent + fm.descent) * 0.35f
        canvas.drawText(topLabel, labelX, topBaseline, axisLabelPaint)
        canvas.drawText(midLabel, labelX, midBaseline, axisLabelPaint)
        canvas.drawText(zeroLabel, labelX, zeroBaseline, axisLabelPaint)

        // 5. Подписи нижней оси (время: -30с .. 0с)
        val xBaseline = h - 1.5f * density
        val tStep = WINDOW_SECONDS / 3
        axisLabelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("-${WINDOW_SECONDS}с", plotLeft, xBaseline, axisLabelPaint)
        axisLabelPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("-${WINDOW_SECONDS - tStep}с", xTick1, xBaseline, axisLabelPaint)
        canvas.drawText("-${WINDOW_SECONDS - 2 * tStep}с", xTick2, xBaseline, axisLabelPaint)
        axisLabelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("0с", plotRight, xBaseline, axisLabelPaint)
    }

    private fun buildSmoothPath(
        points: FloatArray,
        leftX: Float,
        width: Float,
        usableH: Float,
        baseY: Float,
        outStroke: Path,
        outFill: Path?
    ) {
        outStroke.reset()
        outFill?.reset()
        val n = points.size
        if (n < 2) return

        val stepX = width / (n - 1).toFloat()
        var prevX = leftX
        var prevY = baseY - (points[0].coerceIn(0f, 1f) * usableH)
        outStroke.moveTo(prevX, prevY)
        outFill?.moveTo(leftX, baseY)
        outFill?.lineTo(prevX, prevY)

        for (i in 1 until n) {
            val curX = leftX + i * stepX
            val curY = baseY - (points[i].coerceIn(0f, 1f) * usableH)
            val midX = (prevX + curX) / 2f
            outStroke.cubicTo(midX, prevY, midX, curY, curX, curY)
            outFill?.cubicTo(midX, prevY, midX, curY, curX, curY)
            prevX = curX
            prevY = curY
        }

        outFill?.lineTo(leftX + width, baseY)
        outFill?.close()
    }
}
