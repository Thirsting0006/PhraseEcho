package com.example.phraseecho.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.phraseecho.domain.model.DailyTrainingPoint
import com.example.phraseecho.ui.theme.PhraseEchoColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

@Composable
fun DailyTrainingChart(
    data: List<DailyTrainingPoint>,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    val formatter = DateTimeFormatter.ofPattern("MM/dd")
    val spokenSummary = data.joinToString(separator = ", ") { point ->
        "${LocalDate.ofEpochDay(point.epochDay).format(formatter)}: ${point.count}"
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(116.dp)
            .semantics {
                this.contentDescription = if (spokenSummary.isEmpty()) {
                    contentDescription
                } else {
                    "$contentDescription. $spokenSummary"
                }
            }
    ) {
        if (data.isEmpty()) return@Canvas

        val left = 32.dp.toPx()
        val right = 8.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = 24.dp.toPx()
        val chartWidth = size.width - left - right
        val chartHeight = size.height - top - bottom
        val rawMax = data.maxOfOrNull(DailyTrainingPoint::count) ?: 0
        val yMax = calculateNiceYMax(rawMax)

        fun x(index: Int): Float = left + chartWidth * index / (data.size - 1).coerceAtLeast(1)
        fun y(value: Int): Float = top + chartHeight * (1f - value.toFloat() / yMax)

        val labelPaint = android.graphics.Paint().apply {
            color = colors.secondaryText.toArgb()
            textSize = 9.dp.toPx()
            isAntiAlias = true
        }

        listOf(0, yMax / 2, yMax).distinct().forEach { tick ->
            val tickY = y(tick)
            drawLine(
                color = colors.controlBorder.copy(alpha = 0.25f),
                start = Offset(left, tickY),
                end = Offset(size.width - right, tickY),
                strokeWidth = 0.5.dp.toPx()
            )
            labelPaint.textAlign = android.graphics.Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText(
                tick.toString(), left - 6.dp.toPx(), tickY + 3.dp.toPx(), labelPaint
            )
        }

        val points = data.mapIndexed { index, point -> Offset(x(index), y(point.count)) }
        val path = monotoneChartPath(points)

        // Smooth curve stroke (thinner, softer, without shadow)
        drawPath(
            path = path,
            color = colors.secondary.copy(alpha = 0.75f),
            style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
        )

        // Subtle anchor dot for the latest day
        if (data.isNotEmpty()) {
            val lastIdx = data.lastIndex
            drawCircle(
                color = colors.secondary.copy(alpha = 0.85f),
                radius = 2.dp.toPx(),
                center = Offset(x(lastIdx), y(data[lastIdx].count))
            )
        }

        val labelIndices = if (data.size <= 7) {
            listOf(0, data.lastIndex / 2, data.lastIndex).distinct()
        } else {
            listOf(0, 7, 14, 21, data.lastIndex).distinct()
        }
        labelIndices.forEach { index ->
            if (index in data.indices) {
                val date = LocalDate.ofEpochDay(data[index].epochDay).format(formatter)
                labelPaint.textAlign = when (index) {
                    0 -> android.graphics.Paint.Align.LEFT
                    data.lastIndex -> android.graphics.Paint.Align.RIGHT
                    else -> android.graphics.Paint.Align.CENTER
                }
                drawContext.canvas.nativeCanvas.drawText(
                    date, x(index), size.height - 4.dp.toPx(), labelPaint
                )
            }
        }
    }
}

private fun calculateNiceYMax(rawMax: Int): Int {
    val safe = rawMax.coerceAtLeast(1)
    val step = when {
        safe <= 10 -> 2
        safe <= 20 -> 5
        safe <= 50 -> 10
        safe <= 100 -> 20
        safe <= 250 -> 50
        safe <= 500 -> 100
        else -> 200
    }
    return (ceil(safe.toFloat() / step) * step).toInt().coerceAtLeast(step * 2)
}
