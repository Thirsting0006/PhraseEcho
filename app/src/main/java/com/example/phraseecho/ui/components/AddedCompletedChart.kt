package com.example.phraseecho.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.phraseecho.domain.model.AddedCompletedPoint
import com.example.phraseecho.ui.theme.PhraseEchoColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

@Composable
fun AddedCompletedChart(
    data: List<AddedCompletedPoint>,
    contentDescription: String,
    addedLabel: String,
    completedLabel: String,
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    val formatter = DateTimeFormatter.ofPattern("MM/dd")
    val spoken = data.filter { it.isAvailable }.joinToString(", ") { point ->
        "${LocalDate.ofEpochDay(point.epochDay).format(formatter)}: $addedLabel ${point.added}, $completedLabel ${point.completed}"
    }
    Canvas(
        modifier = modifier.fillMaxWidth().height(132.dp).semantics {
            this.contentDescription = if (spoken.isEmpty()) contentDescription else "$contentDescription. $spoken"
        }
    ) {
        if (data.isEmpty()) return@Canvas
        val left = 32.dp.toPx(); val right = 8.dp.toPx(); val top = 12.dp.toPx(); val bottom = 24.dp.toPx()
        val width = size.width - left - right; val height = size.height - top - bottom
        val visible = data.filter { it.isAvailable }
        val maxValue = (visible.maxOfOrNull { maxOf(it.added, it.completed) } ?: 0).coerceAtLeast(1)
        val yMax = calculateNiceYMax(maxValue)
        fun x(index: Int) = left + width * index / (visible.lastIndex.coerceAtLeast(1))
        fun y(value: Int) = top + height * (1f - value.toFloat() / yMax)
        val paint = android.graphics.Paint().apply {
            color = colors.secondaryText.toArgb(); textSize = 9.dp.toPx(); isAntiAlias = true
        }
        listOf(0, yMax / 2, yMax).distinct().forEach { tick ->
            val yy = y(tick)
            drawLine(colors.controlBorder.copy(alpha = .25f), Offset(left, yy), Offset(size.width - right, yy), .5.dp.toPx())
            paint.textAlign = android.graphics.Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText(tick.toString(), left - 6.dp.toPx(), yy + 3.dp.toPx(), paint)
        }
        fun drawSeries(selector: (AddedCompletedPoint) -> Int, color: Color, dashed: Boolean) {
            if (visible.isEmpty()) return
            val path = monotoneChartPath(visible.mapIndexed { index, point -> Offset(x(index), y(selector(point))) })
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = 1.3.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())) else null
                )
            )
            if (visible.isNotEmpty()) {
                val lastIdx = visible.lastIndex
                drawCircle(color, 2.dp.toPx(), Offset(x(lastIdx), y(selector(visible[lastIdx]))))
            }
        }
        drawSeries(AddedCompletedPoint::added, colors.secondary, dashed = false)
        drawSeries(AddedCompletedPoint::completed, colors.secondary.copy(alpha = .72f), dashed = true)
        listOf(0, 14, 28, 42, visible.lastIndex).distinct().forEach { index ->
            if (index in visible.indices) {
                paint.textAlign = when (index) { 0 -> android.graphics.Paint.Align.LEFT; visible.lastIndex -> android.graphics.Paint.Align.RIGHT; else -> android.graphics.Paint.Align.CENTER }
                drawContext.canvas.nativeCanvas.drawText(LocalDate.ofEpochDay(visible[index].epochDay).format(formatter), x(index), size.height - 4.dp.toPx(), paint)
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
