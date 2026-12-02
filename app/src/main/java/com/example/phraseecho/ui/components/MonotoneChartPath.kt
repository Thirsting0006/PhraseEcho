package com.example.phraseecho.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.abs

/**
 * Fritsch-Carlson style monotone cubic Hermite path. It preserves every input
 * point and never creates a peak/trough between adjacent points.
 */
internal fun monotoneChartPath(points: List<Offset>): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points.first().x, points.first().y)
    if (points.size == 1) return path

    val xStep = (points[1].x - points[0].x).coerceAtLeast(0.0001f)
    val tangents = monotoneTangents(points.map(Offset::y)).map { it / xStep }
    points.zipWithNext().forEachIndexed { index, (start, end) ->
        val dx = end.x - start.x
        path.cubicTo(
            start.x + dx / 3f,
            start.y + tangents[index] * dx / 3f,
            end.x - dx / 3f,
            end.y - tangents[index + 1] * dx / 3f,
            end.x,
            end.y
        )
    }
    return path
}

/** Tangents for equally spaced values, exposed as pure data for JVM verification. */
internal fun monotoneTangents(values: List<Float>): List<Float> {
    if (values.size < 2) return List(values.size) { 0f }
    val secants = values.zipWithNext { a, b -> b - a }
    val tangents = FloatArray(values.size)
    tangents[0] = secants.first()
    tangents[values.lastIndex] = secants.last()
    for (index in 1 until values.lastIndex) {
        val left = secants[index - 1]
        val right = secants[index]
        tangents[index] = if (left * right <= 0f) 0f else (left + right) / 2f
    }
    for (index in tangents.indices) {
        val limit = when (index) {
            0 -> abs(secants.first())
            tangents.lastIndex -> abs(secants.last())
            else -> minOf(abs(secants[index - 1]), abs(secants[index]))
        }
        tangents[index] = if (limit == 0f) 0f else tangents[index].coerceIn(-3f * limit, 3f * limit)
    }
    return tangents.toList()
}

/** Samples the same Hermite interpolation used by the Canvas path. */
internal fun monotoneHermiteSamples(values: List<Float>, samplesPerSegment: Int = 24): List<Float> {
    if (values.size < 2) return values
    val tangents = monotoneTangents(values)
    return buildList {
        values.zipWithNext().forEachIndexed { index, (start, end) ->
            repeat(samplesPerSegment) { sample ->
                val t = sample.toFloat() / samplesPerSegment
                val h00 = 2f * t * t * t - 3f * t * t + 1f
                val h10 = t * t * t - 2f * t * t + t
                val h01 = -2f * t * t * t + 3f * t * t
                val h11 = t * t * t - t * t
                add(h00 * start + h10 * tangents[index] + h01 * end + h11 * tangents[index + 1])
            }
        }
        add(values.last())
    }
}
