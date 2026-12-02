package com.example.phraseecho.ui.components

import android.graphics.PointF
import androidx.compose.ui.graphics.Path
import kotlin.math.max
import kotlin.math.min

/**
 * Chart drawing utilities.
 */
object ChartUtils {
    
    /**
     * Builds a smooth Compose [Path] through [points] using Catmull-Rom spline interpolation.
     */
    fun createSmoothPath(points: List<PointF>): Path {
        val path = Path()
        
        // Edge cases
        if (points.isEmpty()) return path
        if (points.size == 1) {
            path.moveTo(points[0].x, points[0].y)
            return path
        }
        
        // Start point
        path.moveTo(points[0].x, points[0].y)
        
        // Straight line for two points
        if (points.size == 2) {
            path.lineTo(points[1].x, points[1].y)
            return path
        }
        
        // Catmull-Rom spline interpolation
        for (i in 0 until points.size - 1) {
            // 4 neighboring points (clamped at endpoints)
            val p0 = points[max(0, i - 1)]
            val p1 = points[i]
            val p2 = points[i + 1]
            val p3 = points[min(points.size - 1, i + 2)]
            
            // Convert Catmull-Rom segment to cubic Bezier control points
            val cp1x = p1.x + (p2.x - p0.x) / 6f
            val cp1y = p1.y + (p2.y - p0.y) / 6f
            val cp2x = p2.x - (p3.x - p1.x) / 6f
            val cp2y = p2.y - (p3.y - p1.y) / 6f
            
            // Draw cubic Bezier segment
            path.cubicTo(cp1x, cp1y, cp2x, cp2y, p2.x, p2.y)
        }
        
        return path
    }
}
