package tech.levian.body.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Clean, modern 24dp rounded-stroke vector icons for Badansazi UI.
 * Zero extra Gradle dependencies; crisp at every density and font scale.
 */
object BadansaziIcons {
    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private val stroke = SolidColor(Color.Black)

    val Dumbbell: ImageVector by lazy {
        icon("Dumbbell") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f)
                moveTo(21f, 21f); lineTo(19f, 19f)
                moveTo(3f, 3f); lineTo(5f, 5f)
                moveTo(18f, 22f); lineTo(22f, 18f)
                moveTo(2f, 6f); lineTo(6f, 2f)
                moveTo(3f, 10f); lineTo(10f, 3f)
                moveTo(14f, 21f); lineTo(21f, 14f)
            }
        }
    }

    val Camera: ImageVector by lazy {
        icon("Camera") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(23f, 19f)
                arcTo(2f, 2f, 0f, false, true, 21f, 21f)
                horizontalLineTo(3f)
                arcTo(2f, 2f, 0f, false, true, 1f, 19f)
                verticalLineTo(8f)
                arcTo(2f, 2f, 0f, false, true, 3f, 6f)
                horizontalLineTo(7f)
                lineTo(9f, 3f)
                horizontalLineTo(15f)
                lineTo(17f, 6f)
                horizontalLineTo(21f)
                arcTo(2f, 2f, 0f, false, true, 23f, 8f)
                close()
                moveTo(16f, 13f)
                arcTo(4f, 4f, 0f, true, true, 8f, 13f)
                arcTo(4f, 4f, 0f, true, true, 16f, 13f)
            }
        }
    }

    val Swap: ImageVector by lazy {
        icon("Swap") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(16f, 3f); lineTo(21f, 8f); lineTo(16f, 13f)
                moveTo(21f, 8f); horizontalLineTo(7f)
                moveTo(8f, 21f); lineTo(3f, 16f); lineTo(8f, 11f)
                moveTo(3f, 16f); horizontalLineTo(17f)
            }
        }
    }

    val Flame: ImageVector by lazy {
        icon("Flame") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 22f)
                curveTo(16.5f, 22f, 19f, 18.8f, 19f, 14.5f)
                curveTo(19f, 10.5f, 15.8f, 7.6f, 14f, 4f)
                curveTo(13.2f, 6.4f, 11.4f, 7.5f, 10.5f, 7.8f)
                curveTo(10.8f, 5.8f, 9.6f, 3.8f, 8.5f, 2.5f)
                curveTo(6.2f, 5.8f, 5f, 9.5f, 5f, 14.5f)
                curveTo(5f, 18.8f, 7.5f, 22f, 12f, 22f)
                close()
            }
        }
    }

    val Play: ImageVector by lazy {
        icon("Play") {
            path(fill = stroke) {
                moveTo(8f, 5.5f)
                lineTo(19f, 12f)
                lineTo(8f, 18.5f)
                close()
            }
        }
    }

    val Settings: ImageVector by lazy {
        icon("Settings") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(15f, 12f)
                arcTo(3f, 3f, 0f, true, true, 9f, 12f)
                arcTo(3f, 3f, 0f, true, true, 15f, 12f)
                moveTo(12f, 2f); verticalLineTo(4.5f)
                moveTo(12f, 19.5f); verticalLineTo(22f)
                moveTo(4.93f, 4.93f); lineTo(6.7f, 6.7f)
                moveTo(17.3f, 17.3f); lineTo(19.07f, 19.07f)
                moveTo(2f, 12f); horizontalLineTo(4.5f)
                moveTo(19.5f, 12f); horizontalLineTo(22f)
                moveTo(4.93f, 19.07f); lineTo(6.7f, 17.3f)
                moveTo(17.3f, 6.7f); lineTo(19.07f, 4.93f)
            }
        }
    }

    val History: ImageVector by lazy {
        icon("History") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(3f, 12f)
                arcTo(9f, 9f, 0f, true, false, 6f, 5.3f)
                lineTo(3f, 8f)
                moveTo(3f, 3f); verticalLineTo(8f); horizontalLineTo(8f)
                moveTo(12f, 7f); verticalLineTo(12f); lineTo(15.5f, 14f)
            }
        }
    }

    val HeartPulse: ImageVector by lazy {
        icon("HeartPulse") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(19f, 14f)
                curveTo(20.5f, 12.5f, 22f, 10.7f, 22f, 8.5f)
                curveTo(22f, 5.5f, 19.6f, 3.5f, 17f, 3.5f)
                curveTo(15.2f, 3.5f, 13.7f, 4.4f, 12f, 6f)
                curveTo(10.3f, 4.4f, 8.8f, 3.5f, 7f, 3.5f)
                curveTo(4.4f, 3.5f, 2f, 5.5f, 2f, 8.5f)
                curveTo(2f, 10.7f, 3.5f, 12.5f, 5f, 14f)
                lineTo(12f, 21f)
                close()
            }
        }
    }

    val Target: ImageVector by lazy {
        icon("Target") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(22f, 12f)
                arcTo(10f, 10f, 0f, true, true, 2f, 12f)
                arcTo(10f, 10f, 0f, true, true, 22f, 12f)
                moveTo(18f, 12f)
                arcTo(6f, 6f, 0f, true, true, 6f, 12f)
                arcTo(6f, 6f, 0f, true, true, 18f, 12f)
                moveTo(14f, 12f)
                arcTo(2f, 2f, 0f, true, true, 10f, 12f)
                arcTo(2f, 2f, 0f, true, true, 14f, 12f)
            }
        }
    }

    val Utensils: ImageVector by lazy {
        icon("Utensils") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 3f); verticalLineTo(10f)
                curveTo(4f, 11.7f, 5.3f, 13f, 7f, 13f)
                curveTo(8.7f, 13f, 10f, 11.7f, 10f, 10f)
                verticalLineTo(3f)
                moveTo(7f, 3f); verticalLineTo(21f)
                moveTo(18f, 3f); verticalLineTo(21f)
                moveTo(18f, 3f); curveTo(15.5f, 3f, 14f, 5.5f, 14f, 9f); verticalLineTo(13f); horizontalLineTo(18f)
            }
        }
    }

    val CheckCircle: ImageVector by lazy {
        icon("CheckCircle") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(22f, 12f)
                arcTo(10f, 10f, 0f, true, true, 2f, 12f)
                arcTo(10f, 10f, 0f, true, true, 22f, 12f)
                moveTo(8.5f, 12.5f); lineTo(11f, 15f); lineTo(16f, 9.5f)
            }
        }
    }

    val AlertTriangle: ImageVector by lazy {
        icon("AlertTriangle") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(10.3f, 3.8f)
                lineTo(1.8f, 18.5f)
                arcTo(2f, 2f, 0f, false, false, 3.5f, 21.5f)
                horizontalLineTo(20.5f)
                arcTo(2f, 2f, 0f, false, false, 22.2f, 18.5f)
                lineTo(13.7f, 3.8f)
                arcTo(2f, 2f, 0f, false, false, 10.3f, 3.8f)
                close()
                moveTo(12f, 9.5f); verticalLineTo(14f)
                moveTo(12f, 17.5f); horizontalLineTo(12.01f)
            }
        }
    }

    val ArrowForwardRtl: ImageVector by lazy {
        icon("ArrowForwardRtl") {
            path(stroke = stroke, strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(5f, 12f); horizontalLineTo(19f)
                moveTo(13f, 6f); lineTo(19f, 12f); lineTo(13f, 18f)
            }
        }
    }

    val Shield: ImageVector by lazy {
        icon("Shield") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 22f)
                curveTo(12f, 22f, 20f, 18f, 20f, 12f)
                verticalLineTo(5f)
                lineTo(12f, 2f)
                lineTo(4f, 5f)
                verticalLineTo(12f)
                curveTo(4f, 18f, 12f, 22f, 12f, 22f)
                close()
            }
        }
    }

    val Clock: ImageVector by lazy {
        icon("Clock") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(22f, 12f)
                arcTo(10f, 10f, 0f, true, true, 2f, 12f)
                arcTo(10f, 10f, 0f, true, true, 22f, 12f)
                moveTo(12f, 6f); verticalLineTo(12f); lineTo(16f, 14f)
            }
        }
    }

    val Video: ImageVector by lazy {
        icon("Video") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(23f, 7f); lineTo(16f, 12f); lineTo(23f, 17f); close()
                moveTo(3f, 5f)
                horizontalLineTo(14f)
                arcTo(2f, 2f, 0f, false, true, 16f, 7f)
                verticalLineTo(17f)
                arcTo(2f, 2f, 0f, false, true, 14f, 19f)
                horizontalLineTo(3f)
                arcTo(2f, 2f, 0f, false, true, 1f, 17f)
                verticalLineTo(7f)
                arcTo(2f, 2f, 0f, false, true, 3f, 5f)
                close()
            }
        }
    }

    val Lock: ImageVector by lazy {
        icon("Lock") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(5f, 11f)
                horizontalLineTo(19f)
                arcTo(2f, 2f, 0f, false, true, 21f, 13f)
                verticalLineTo(20f)
                arcTo(2f, 2f, 0f, false, true, 19f, 22f)
                horizontalLineTo(5f)
                arcTo(2f, 2f, 0f, false, true, 3f, 20f)
                verticalLineTo(13f)
                arcTo(2f, 2f, 0f, false, true, 5f, 11f)
                close()
                moveTo(7f, 11f)
                verticalLineTo(7f)
                arcTo(5f, 5f, 0f, false, true, 17f, 7f)
                verticalLineTo(11f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        icon("Bolt") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(13f, 2f); lineTo(4f, 14f); horizontalLineTo(12f); lineTo(11f, 22f); lineTo(20f, 10f); horizontalLineTo(12f); close()
            }
        }
    }
}
