/*
 * Vector path definitions derived from AndroidX Material Icons (Apache License 2.0).
 * Copyright The Android Open Source Project.
 *
 * Vendored strictly for the icons used by Flowlynx so the app avoids shipping ~40 MB
 * of unused material-icons-extended DEX bytecode on cold start.
 */
package com.flowlynx.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathFillType.Companion.EvenOdd
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.DefaultFillType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

private inline fun flowlynxIcon(
    name: String,
    autoMirror: Boolean = false,
    block: ImageVector.Builder.() -> ImageVector.Builder,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
    autoMirror = autoMirror,
).block().build()

private inline fun ImageVector.Builder.flowlynxPath(
    fillAlpha: Float = 1f,
    strokeAlpha: Float = 1f,
    pathFillType: PathFillType = DefaultFillType,
    pathBuilder: PathBuilder.() -> Unit,
): ImageVector.Builder = path(
    fill = SolidColor(Color.Black),
    fillAlpha = fillAlpha,
    stroke = null,
    strokeAlpha = strokeAlpha,
    strokeLineWidth = 1f,
    strokeLineCap = StrokeCap.Butt,
    strokeLineJoin = StrokeJoin.Bevel,
    strokeLineMiter = 1f,
    pathFillType = pathFillType,
    pathBuilder = pathBuilder,
)

internal object FlowlynxIconVectors {

    val Add: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Add") {
            flowlynxPath {
            moveTo(18.0f, 13.0f)
            horizontalLineToRelative(-5.0f)
            verticalLineToRelative(5.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
            verticalLineToRelative(-5.0f)
            horizontalLineTo(6.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(5.0f)
            verticalLineTo(6.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            reflectiveCurveToRelative(1.0f, 0.45f, 1.0f, 1.0f)
            verticalLineToRelative(5.0f)
            horizontalLineToRelative(5.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
            close()
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        flowlynxIcon(name = "AutoMirrored.Rounded.ArrowBack", autoMirror = true) {
            flowlynxPath {
            moveTo(19.0f, 11.0f)
            horizontalLineTo(7.83f)
            lineToRelative(4.88f, -4.88f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.03f, 0.0f, -1.42f)
            curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
            lineToRelative(-6.59f, 6.59f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            lineToRelative(6.59f, 6.59f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
            lineTo(7.83f, 13.0f)
            horizontalLineTo(19.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            close()
            }
        }
    }

    val ArrowForward: ImageVector by lazy {
        flowlynxIcon(name = "AutoMirrored.Rounded.ArrowForward", autoMirror =
                true) {
            flowlynxPath {
            moveTo(5.0f, 13.0f)
            horizontalLineToRelative(11.17f)
            lineToRelative(-4.88f, 4.88f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.03f, 0.0f, 1.42f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            lineToRelative(6.59f, -6.59f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
            lineToRelative(-6.58f, -6.6f)
            curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            lineTo(16.17f, 11.0f)
            horizontalLineTo(5.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            close()
            }
        }
    }

    val ArrowUpward: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.ArrowUpward") {
            flowlynxPath {
            moveTo(13.0f, 19.0f)
            verticalLineTo(7.83f)
            lineToRelative(4.88f, 4.88f)
            curveToRelative(0.39f, 0.39f, 1.03f, 0.39f, 1.42f, 0.0f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
            lineToRelative(-6.59f, -6.59f)
            curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
            lineToRelative(-6.6f, 6.58f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            lineTo(11.0f, 7.83f)
            verticalLineTo(19.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            close()
            }
        }
    }

    val AutoAwesome: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.AutoAwesome") {
            flowlynxPath {
            moveTo(19.46f, 8.0f)
            lineToRelative(0.79f, -1.75f)
            lineTo(22.0f, 5.46f)
            curveToRelative(0.39f, -0.18f, 0.39f, -0.73f, 0.0f, -0.91f)
            lineToRelative(-1.75f, -0.79f)
            lineTo(19.46f, 2.0f)
            curveToRelative(-0.18f, -0.39f, -0.73f, -0.39f, -0.91f, 0.0f)
            lineToRelative(-0.79f, 1.75f)
            lineTo(16.0f, 4.54f)
            curveToRelative(-0.39f, 0.18f, -0.39f, 0.73f, 0.0f, 0.91f)
            lineToRelative(1.75f, 0.79f)
            lineTo(18.54f, 8.0f)
            curveTo(18.72f, 8.39f, 19.28f, 8.39f, 19.46f, 8.0f)
            close()
            moveTo(11.5f, 9.5f)
            lineTo(9.91f, 6.0f)
            curveTo(9.56f, 5.22f, 8.44f, 5.22f, 8.09f, 6.0f)
            lineTo(6.5f, 9.5f)
            lineTo(3.0f, 11.09f)
            curveToRelative(-0.78f, 0.36f, -0.78f, 1.47f, 0.0f, 1.82f)
            lineToRelative(3.5f, 1.59f)
            lineTo(8.09f, 18.0f)
            curveToRelative(0.36f, 0.78f, 1.47f, 0.78f, 1.82f, 0.0f)
            lineToRelative(1.59f, -3.5f)
            lineToRelative(3.5f, -1.59f)
            curveToRelative(0.78f, -0.36f, 0.78f, -1.47f, 0.0f, -1.82f)
            lineTo(11.5f, 9.5f)
            close()
            moveTo(18.54f, 16.0f)
            lineToRelative(-0.79f, 1.75f)
            lineTo(16.0f, 18.54f)
            curveToRelative(-0.39f, 0.18f, -0.39f, 0.73f, 0.0f, 0.91f)
            lineToRelative(1.75f, 0.79f)
            lineTo(18.54f, 22.0f)
            curveToRelative(0.18f, 0.39f, 0.73f, 0.39f, 0.91f, 0.0f)
            lineToRelative(0.79f, -1.75f)
            lineTo(22.0f, 19.46f)
            curveToRelative(0.39f, -0.18f, 0.39f, -0.73f, 0.0f, -0.91f)
            lineToRelative(-1.75f, -0.79f)
            lineTo(19.46f, 16.0f)
            curveTo(19.28f, 15.61f, 18.72f, 15.61f, 18.54f, 16.0f)
            close()
            }
        }
    }

    val Bolt: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Bolt") {
            flowlynxPath {
            moveTo(10.67f, 21.0f)
            lineTo(10.67f, 21.0f)
            curveToRelative(-0.35f, 0.0f, -0.62f, -0.31f, -0.57f, -0.66f)
            lineTo(11.0f, 14.0f)
            horizontalLineTo(7.5f)
            curveToRelative(-0.88f, 0.0f, -0.33f, -0.75f, -0.31f, -0.78f)
            curveToRelative(1.26f, -2.23f, 3.15f, -5.53f, 5.65f, -9.93f)
            curveToRelative(0.1f, -0.18f, 0.3f, -0.29f, 0.5f, -0.29f)
            horizontalLineToRelative(0.0f)
            curveToRelative(0.35f, 0.0f, 0.62f, 0.31f, 0.57f, 0.66f)
            lineTo(13.01f, 10.0f)
            horizontalLineToRelative(3.51f)
            curveToRelative(0.4f, 0.0f, 0.62f, 0.19f, 0.4f, 0.66f)
            curveToRelative(-3.29f, 5.74f, -5.2f, 9.09f, -5.75f, 10.05f)
            curveTo(11.07f, 20.89f, 10.88f, 21.0f, 10.67f, 21.0f)
            close()
            }
        }
    }

    val BubbleChart: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.BubbleChart") {
            flowlynxPath {
            moveTo(7.2f, 14.4f)
            moveToRelative(-3.2f, 0.0f)
            arcToRelative(3.2f, 3.2f, 0.0f, true, true, 6.4f, 0.0f)
            arcToRelative(3.2f, 3.2f, 0.0f, true, true, -6.4f, 0.0f)
            }
            flowlynxPath {
            moveTo(14.8f, 18.0f)
            moveToRelative(-2.0f, 0.0f)
            arcToRelative(2.0f, 2.0f, 0.0f, true, true, 4.0f, 0.0f)
            arcToRelative(2.0f, 2.0f, 0.0f, true, true, -4.0f, 0.0f)
            }
            flowlynxPath {
            moveTo(15.2f, 8.8f)
            moveToRelative(-4.8f, 0.0f)
            arcToRelative(4.8f, 4.8f, 0.0f, true, true, 9.6f, 0.0f)
            arcToRelative(4.8f, 4.8f, 0.0f, true, true, -9.6f, 0.0f)
            }
        }
    }

    val Check: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Check") {
            flowlynxPath {
            moveTo(9.0f, 16.17f)
            lineTo(5.53f, 12.7f)
            curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            lineToRelative(4.18f, 4.18f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            lineTo(20.29f, 7.71f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
            curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
            lineTo(9.0f, 16.17f)
            close()
            }
        }
    }

    val Checklist: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Checklist") {
            flowlynxPath {
            moveTo(22.0f, 8.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(-7.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(7.0f)
            curveTo(21.55f, 9.0f, 22.0f, 8.55f, 22.0f, 8.0f)
            close()
            moveTo(13.0f, 16.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(7.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(-7.0f)
            curveTo(13.45f, 15.0f, 13.0f, 15.45f, 13.0f, 16.0f)
            close()
            moveTo(10.47f, 4.63f)
            curveToRelative(0.39f, 0.39f, 0.39f, 1.02f, 0.0f, 1.41f)
            lineToRelative(-4.23f, 4.25f)
            curveToRelative(-0.39f, 0.39f, -1.02f, 0.39f, -1.42f, 0.0f)
            lineTo(2.7f, 8.16f)
            curveToRelative(-0.39f, -0.39f, -0.39f, -1.02f, 0.0f, -1.41f)
            curveToRelative(0.39f, -0.39f, 1.02f, -0.39f, 1.41f, 0.0f)
            lineToRelative(1.42f, 1.42f)
            lineToRelative(3.54f, -3.54f)
            curveTo(9.45f, 4.25f, 10.09f, 4.25f, 10.47f, 4.63f)
            close()
            moveTo(10.48f, 12.64f)
            curveToRelative(0.39f, 0.39f, 0.39f, 1.02f, 0.0f, 1.41f)
            lineToRelative(-4.23f, 4.25f)
            curveToRelative(-0.39f, 0.39f, -1.02f, 0.39f, -1.42f, 0.0f)
            lineTo(2.7f, 16.16f)
            curveToRelative(-0.39f, -0.39f, -0.39f, -1.02f, 0.0f, -1.41f)
            reflectiveCurveToRelative(1.02f, -0.39f, 1.41f, 0.0f)
            lineToRelative(1.42f, 1.42f)
            lineToRelative(3.54f, -3.54f)
            curveTo(9.45f, 12.25f, 10.09f, 12.25f, 10.48f, 12.64f)
            lineTo(10.48f, 12.64f)
            close()
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.ChevronRight") {
            flowlynxPath {
            moveTo(9.29f, 6.71f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            lineTo(13.17f, 12.0f)
            lineToRelative(-3.88f, 3.88f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            lineToRelative(4.59f, -4.59f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
            lineTo(10.7f, 6.7f)
            curveToRelative(-0.38f, -0.38f, -1.02f, -0.38f, -1.41f, 0.01f)
            close()
            }
        }
    }

    val Close: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Close") {
            flowlynxPath {
            moveTo(18.3f, 5.71f)
            curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
            lineTo(12.0f, 10.59f)
            lineTo(7.11f, 5.7f)
            curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            lineTo(10.59f, 12.0f)
            lineTo(5.7f, 16.89f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            lineTo(12.0f, 13.41f)
            lineToRelative(4.89f, 4.89f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
            lineTo(13.41f, 12.0f)
            lineToRelative(4.89f, -4.89f)
            curveToRelative(0.38f, -0.38f, 0.38f, -1.02f, 0.0f, -1.4f)
            close()
            }
        }
    }

    val Code: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Code") {
            flowlynxPath {
            moveTo(8.7f, 15.9f)
            lineTo(4.8f, 12.0f)
            lineToRelative(3.9f, -3.9f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.01f, 0.0f, -1.4f)
            curveToRelative(-0.39f, -0.39f, -1.01f, -0.39f, -1.4f, 0.0f)
            lineToRelative(-4.59f, 4.59f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            lineToRelative(4.59f, 4.6f)
            curveToRelative(0.39f, 0.39f, 1.01f, 0.39f, 1.4f, 0.0f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.01f, 0.0f, -1.4f)
            close()
            moveTo(15.3f, 15.9f)
            lineToRelative(3.9f, -3.9f)
            lineToRelative(-3.9f, -3.9f)
            curveToRelative(-0.39f, -0.39f, -0.39f, -1.01f, 0.0f, -1.4f)
            curveToRelative(0.39f, -0.39f, 1.01f, -0.39f, 1.4f, 0.0f)
            lineToRelative(4.59f, 4.59f)
            curveToRelative(0.39f, 0.39f, 0.39f, 1.02f, 0.0f, 1.41f)
            lineToRelative(-4.59f, 4.6f)
            curveToRelative(-0.39f, 0.39f, -1.01f, 0.39f, -1.4f, 0.0f)
            curveToRelative(-0.39f, -0.39f, -0.39f, -1.01f, 0.0f, -1.4f)
            close()
            }
        }
    }

    val ContentCopy: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.ContentCopy") {
            flowlynxPath {
            moveTo(15.0f, 20.0f)
            horizontalLineTo(5.0f)
            verticalLineTo(7.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(0.0f)
            curveTo(3.45f, 6.0f, 3.0f, 6.45f, 3.0f, 7.0f)
            verticalLineToRelative(13.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(10.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineToRelative(0.0f)
            curveTo(16.0f, 20.45f, 15.55f, 20.0f, 15.0f, 20.0f)
            close()
            moveTo(20.0f, 16.0f)
            verticalLineTo(4.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            horizontalLineTo(9.0f)
            curveTo(7.9f, 2.0f, 7.0f, 2.9f, 7.0f, 4.0f)
            verticalLineToRelative(12.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(9.0f)
            curveTo(19.1f, 18.0f, 20.0f, 17.1f, 20.0f, 16.0f)
            close()
            moveTo(18.0f, 16.0f)
            horizontalLineTo(9.0f)
            verticalLineTo(4.0f)
            horizontalLineToRelative(9.0f)
            verticalLineTo(16.0f)
            close()
            }
        }
    }

    val CreateNewFolder: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.CreateNewFolder") {
            flowlynxPath {
            moveTo(20.0f, 6.0f)
            horizontalLineToRelative(-8.0f)
            lineToRelative(-1.41f, -1.41f)
            curveTo(10.21f, 4.21f, 9.7f, 4.0f, 9.17f, 4.0f)
            lineTo(4.0f, 4.0f)
            curveToRelative(-1.11f, 0.0f, -1.99f, 0.89f, -1.99f, 2.0f)
            lineTo(2.0f, 18.0f)
            curveToRelative(0.0f, 1.11f, 0.89f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            lineTo(22.0f, 8.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(18.0f, 14.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(2.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-2.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(-2.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            reflectiveCurveToRelative(1.0f, 0.45f, 1.0f, 1.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(2.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
            close()
            }
        }
    }

    val DarkMode: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.DarkMode") {
            flowlynxPath {
            moveTo(11.01f, 3.05f)
            curveTo(6.51f, 3.54f, 3.0f, 7.36f, 3.0f, 12.0f)
            curveToRelative(0.0f, 4.97f, 4.03f, 9.0f, 9.0f, 9.0f)
            curveToRelative(4.63f, 0.0f, 8.45f, -3.5f, 8.95f, -8.0f)
            curveToRelative(0.09f, -0.79f, -0.78f, -1.42f, -1.54f, -0.95f)
            curveToRelative(-0.84f, 0.54f, -1.84f, 0.85f, -2.91f, 0.85f)
            curveToRelative(-2.98f, 0.0f, -5.4f, -2.42f, -5.4f, -5.4f)
            curveToRelative(0.0f, -1.06f, 0.31f, -2.06f, 0.84f, -2.89f)
            curveTo(12.39f, 3.94f, 11.9f, 2.98f, 11.01f, 3.05f)
            close()
            }
        }
    }

    val Delete: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Delete") {
            flowlynxPath {
            moveTo(6.0f, 19.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(8.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(9.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            horizontalLineTo(8.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(10.0f)
            close()
            moveTo(18.0f, 4.0f)
            horizontalLineToRelative(-2.5f)
            lineToRelative(-0.71f, -0.71f)
            curveToRelative(-0.18f, -0.18f, -0.44f, -0.29f, -0.7f, -0.29f)
            horizontalLineTo(9.91f)
            curveToRelative(-0.26f, 0.0f, -0.52f, 0.11f, -0.7f, 0.29f)
            lineTo(8.5f, 4.0f)
            horizontalLineTo(6.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(12.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            close()
            }
        }
    }

    val DeleteSweep: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.DeleteSweep") {
            flowlynxPath {
            moveTo(16.0f, 16.0f)
            horizontalLineToRelative(2.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
            horizontalLineToRelative(-2.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
            close()
            moveTo(16.0f, 8.0f)
            horizontalLineToRelative(5.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
            horizontalLineToRelative(-5.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
            close()
            moveTo(16.0f, 12.0f)
            horizontalLineToRelative(4.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
            horizontalLineToRelative(-4.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
            close()
            moveTo(3.0f, 18.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(6.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            lineTo(13.0f, 8.0f)
            lineTo(3.0f, 8.0f)
            verticalLineToRelative(10.0f)
            close()
            moveTo(13.0f, 5.0f)
            horizontalLineToRelative(-2.0f)
            lineToRelative(-0.71f, -0.71f)
            curveToRelative(-0.18f, -0.18f, -0.44f, -0.29f, -0.7f, -0.29f)
            lineTo(6.41f, 4.0f)
            curveToRelative(-0.26f, 0.0f, -0.52f, 0.11f, -0.7f, 0.29f)
            lineTo(5.0f, 5.0f)
            lineTo(3.0f, 5.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(10.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            close()
            }
        }
    }

    val DesktopWindows: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.DesktopWindows") {
            flowlynxPath {
            moveTo(21.0f, 2.0f)
            lineTo(3.0f, 2.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(12.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(7.0f)
            verticalLineToRelative(2.0f)
            lineTo(9.0f, 20.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(6.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(-1.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(7.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            lineTo(23.0f, 4.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(20.0f, 16.0f)
            lineTo(4.0f, 16.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            lineTo(3.0f, 5.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            verticalLineToRelative(10.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            close()
            }
        }
    }

    val Download: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Download") {
            flowlynxPath {
            moveTo(16.59f, 9.0f)
            horizontalLineTo(15.0f)
            verticalLineTo(4.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(-4.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            verticalLineToRelative(5.0f)
            horizontalLineTo(7.41f)
            curveToRelative(-0.89f, 0.0f, -1.34f, 1.08f, -0.71f, 1.71f)
            lineToRelative(4.59f, 4.59f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            lineToRelative(4.59f, -4.59f)
            curveToRelative(0.63f, -0.63f, 0.19f, -1.71f, -0.7f, -1.71f)
            close()
            moveTo(5.0f, 19.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(12.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineTo(6.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            close()
            }
        }
    }

    val DragIndicator: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.DragIndicator") {
            flowlynxPath {
            moveTo(11.0f, 18.0f)
            curveToRelative(0.0f, 1.1f, -0.9f, 2.0f, -2.0f, 2.0f)
            reflectiveCurveToRelative(-2.0f, -0.9f, -2.0f, -2.0f)
            reflectiveCurveToRelative(0.9f, -2.0f, 2.0f, -2.0f)
            reflectiveCurveToRelative(2.0f, 0.9f, 2.0f, 2.0f)
            close()
            moveTo(9.0f, 10.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(9.0f, 4.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(15.0f, 8.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            reflectiveCurveToRelative(-2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            close()
            moveTo(15.0f, 10.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(15.0f, 16.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
            }
        }
    }

    val DriveFileMove: ImageVector by lazy {
        flowlynxIcon(name = "AutoMirrored.Rounded.DriveFileMove", autoMirror =
                true) {
            flowlynxPath {
            moveTo(20.0f, 6.0f)
            horizontalLineToRelative(-8.0f)
            lineToRelative(-1.41f, -1.41f)
            curveTo(10.21f, 4.21f, 9.7f, 4.0f, 9.17f, 4.0f)
            horizontalLineTo(4.0f)
            curveTo(2.9f, 4.0f, 2.0f, 4.9f, 2.0f, 6.0f)
            verticalLineToRelative(12.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(8.0f)
            curveTo(22.0f, 6.9f, 21.1f, 6.0f, 20.0f, 6.0f)
            close()
            moveTo(12.0f, 15.79f)
            verticalLineTo(14.0f)
            horizontalLineTo(9.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            verticalLineToRelative(0.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(-1.79f)
            curveToRelative(0.0f, -0.45f, 0.54f, -0.67f, 0.85f, -0.35f)
            lineToRelative(2.79f, 2.79f)
            curveToRelative(0.2f, 0.2f, 0.2f, 0.51f, 0.0f, 0.71f)
            lineToRelative(-2.79f, 2.79f)
            curveTo(12.54f, 16.46f, 12.0f, 16.24f, 12.0f, 15.79f)
            close()
            }
        }
    }

    val ExpandLess: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.ExpandLess") {
            flowlynxPath {
            moveTo(11.29f, 8.71f)
            lineTo(6.7f, 13.3f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            lineTo(12.0f, 10.83f)
            lineToRelative(3.88f, 3.88f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
            lineTo(12.7f, 8.71f)
            curveToRelative(-0.38f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
            close()
            }
        }
    }

    val ExpandMore: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.ExpandMore") {
            flowlynxPath {
            moveTo(15.88f, 9.29f)
            lineTo(12.0f, 13.17f)
            lineTo(8.12f, 9.29f)
            curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            lineToRelative(4.59f, 4.59f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            lineToRelative(4.59f, -4.59f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
            curveToRelative(-0.39f, -0.38f, -1.03f, -0.39f, -1.42f, 0.0f)
            close()
            }
        }
    }

    val Explore: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Explore") {
            flowlynxPath {
            moveTo(12.0f, 10.9f)
            curveToRelative(-0.61f, 0.0f, -1.1f, 0.49f, -1.1f, 1.1f)
            reflectiveCurveToRelative(0.49f, 1.1f, 1.1f, 1.1f)
            curveToRelative(0.61f, 0.0f, 1.1f, -0.49f, 1.1f, -1.1f)
            reflectiveCurveToRelative(-0.49f, -1.1f, -1.1f, -1.1f)
            close()
            moveTo(12.0f, 2.0f)
            curveTo(6.48f, 2.0f, 2.0f, 6.48f, 2.0f, 12.0f)
            reflectiveCurveToRelative(4.48f, 10.0f, 10.0f, 10.0f)
            reflectiveCurveToRelative(10.0f, -4.48f, 10.0f, -10.0f)
            reflectiveCurveTo(17.52f, 2.0f, 12.0f, 2.0f)
            close()
            moveTo(14.19f, 14.19f)
            lineTo(6.0f, 18.0f)
            lineToRelative(3.81f, -8.19f)
            lineTo(18.0f, 6.0f)
            lineToRelative(-3.81f, 8.19f)
            close()
            }
        }
    }

    val Extension: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Extension") {
            flowlynxPath {
            moveTo(20.5f, 11.0f)
            horizontalLineTo(19.0f)
            verticalLineTo(7.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            horizontalLineToRelative(-4.0f)
            verticalLineTo(3.5f)
            curveTo(13.0f, 2.12f, 11.88f, 1.0f, 10.5f, 1.0f)
            reflectiveCurveTo(8.0f, 2.12f, 8.0f, 3.5f)
            verticalLineTo(5.0f)
            horizontalLineTo(4.0f)
            curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
            verticalLineToRelative(3.8f)
            horizontalLineTo(3.5f)
            curveToRelative(1.49f, 0.0f, 2.7f, 1.21f, 2.7f, 2.7f)
            reflectiveCurveToRelative(-1.21f, 2.7f, -2.7f, 2.7f)
            horizontalLineTo(2.0f)
            verticalLineTo(20.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(3.8f)
            verticalLineToRelative(-1.5f)
            curveToRelative(0.0f, -1.49f, 1.21f, -2.7f, 2.7f, -2.7f)
            reflectiveCurveToRelative(2.7f, 1.21f, 2.7f, 2.7f)
            verticalLineTo(22.0f)
            horizontalLineTo(17.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineToRelative(-4.0f)
            horizontalLineToRelative(1.5f)
            curveToRelative(1.38f, 0.0f, 2.5f, -1.12f, 2.5f, -2.5f)
            reflectiveCurveTo(21.88f, 11.0f, 20.5f, 11.0f)
            close()
            }
        }
    }

    val Favorite: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Favorite") {
            flowlynxPath {
            moveTo(13.35f, 20.13f)
            curveToRelative(-0.76f, 0.69f, -1.93f, 0.69f, -2.69f, -0.01f)
            lineToRelative(-0.11f, -0.1f)
            curveTo(5.3f, 15.27f, 1.87f, 12.16f, 2.0f, 8.28f)
            curveToRelative(0.06f, -1.7f, 0.93f, -3.33f, 2.34f, -4.29f)
            curveToRelative(2.64f, -1.8f, 5.9f, -0.96f, 7.66f, 1.1f)
            curveToRelative(1.76f, -2.06f, 5.02f, -2.91f, 7.66f, -1.1f)
            curveToRelative(1.41f, 0.96f, 2.28f, 2.59f, 2.34f, 4.29f)
            curveToRelative(0.14f, 3.88f, -3.3f, 6.99f, -8.55f, 11.76f)
            lineToRelative(-0.1f, 0.09f)
            close()
            }
        }
    }

    val FileCopy: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.FileCopy") {
            flowlynxPath {
            moveTo(15.0f, 1.0f)
            lineTo(4.0f, 1.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(13.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            lineTo(4.0f, 4.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(10.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            close()
            moveTo(15.59f, 5.59f)
            lineToRelative(4.83f, 4.83f)
            curveToRelative(0.37f, 0.37f, 0.58f, 0.88f, 0.58f, 1.41f)
            lineTo(21.0f, 21.0f)
            curveToRelative(0.0f, 1.1f, -0.9f, 2.0f, -2.0f, 2.0f)
            lineTo(7.99f, 23.0f)
            curveTo(6.89f, 23.0f, 6.0f, 22.1f, 6.0f, 21.0f)
            lineToRelative(0.01f, -14.0f)
            curveToRelative(0.0f, -1.1f, 0.89f, -2.0f, 1.99f, -2.0f)
            horizontalLineToRelative(6.17f)
            curveToRelative(0.53f, 0.0f, 1.04f, 0.21f, 1.42f, 0.59f)
            close()
            moveTo(15.0f, 12.0f)
            horizontalLineToRelative(4.5f)
            lineTo(14.0f, 6.5f)
            lineTo(14.0f, 11.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            close()
            }
        }
    }

    val Folder: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Folder") {
            flowlynxPath {
            moveTo(10.59f, 4.59f)
            curveTo(10.21f, 4.21f, 9.7f, 4.0f, 9.17f, 4.0f)
            horizontalLineTo(4.0f)
            curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
            lineTo(2.0f, 18.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(8.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            horizontalLineToRelative(-8.0f)
            lineToRelative(-1.41f, -1.41f)
            close()
            }
        }
    }

    val FolderOpen: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.FolderOpen") {
            flowlynxPath {
            moveTo(20.0f, 6.0f)
            horizontalLineToRelative(-8.0f)
            lineToRelative(-1.41f, -1.41f)
            curveTo(10.21f, 4.21f, 9.7f, 4.0f, 9.17f, 4.0f)
            lineTo(4.0f, 4.0f)
            curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
            lineTo(2.0f, 18.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            lineTo(22.0f, 8.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(19.0f, 18.0f)
            lineTo(5.0f, 18.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            lineTo(4.0f, 9.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(14.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            verticalLineToRelative(8.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            close()
            }
        }
    }

    val History: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.History") {
            flowlynxPath {
            moveTo(13.26f, 3.0f)
            curveTo(8.17f, 2.86f, 4.0f, 6.95f, 4.0f, 12.0f)
            lineTo(2.21f, 12.0f)
            curveToRelative(-0.45f, 0.0f, -0.67f, 0.54f, -0.35f, 0.85f)
            lineToRelative(2.79f, 2.8f)
            curveToRelative(0.2f, 0.2f, 0.51f, 0.2f, 0.71f, 0.0f)
            lineToRelative(2.79f, -2.8f)
            curveToRelative(0.31f, -0.31f, 0.09f, -0.85f, -0.36f, -0.85f)
            lineTo(6.0f, 12.0f)
            curveToRelative(0.0f, -3.9f, 3.18f, -7.05f, 7.1f, -7.0f)
            curveToRelative(3.72f, 0.05f, 6.85f, 3.18f, 6.9f, 6.9f)
            curveToRelative(0.05f, 3.91f, -3.1f, 7.1f, -7.0f, 7.1f)
            curveToRelative(-1.61f, 0.0f, -3.1f, -0.55f, -4.28f, -1.48f)
            curveToRelative(-0.4f, -0.31f, -0.96f, -0.28f, -1.32f, 0.08f)
            curveToRelative(-0.42f, 0.42f, -0.39f, 1.13f, 0.08f, 1.49f)
            curveTo(9.0f, 20.29f, 10.91f, 21.0f, 13.0f, 21.0f)
            curveToRelative(5.05f, 0.0f, 9.14f, -4.17f, 9.0f, -9.26f)
            curveToRelative(-0.13f, -4.69f, -4.05f, -8.61f, -8.74f, -8.74f)
            close()
            moveTo(12.75f, 8.0f)
            curveToRelative(-0.41f, 0.0f, -0.75f, 0.34f, -0.75f, 0.75f)
            verticalLineToRelative(3.68f)
            curveToRelative(0.0f, 0.35f, 0.19f, 0.68f, 0.49f, 0.86f)
            lineToRelative(3.12f, 1.85f)
            curveToRelative(0.36f, 0.21f, 0.82f, 0.09f, 1.03f, -0.26f)
            curveToRelative(0.21f, -0.36f, 0.09f, -0.82f, -0.26f, -1.03f)
            lineToRelative(-2.88f, -1.71f)
            verticalLineToRelative(-3.4f)
            curveToRelative(0.0f, -0.4f, -0.34f, -0.74f, -0.75f, -0.74f)
            close()
            }
        }
    }

    val Home: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Home") {
            flowlynxPath {
            moveTo(10.0f, 19.0f)
            verticalLineToRelative(-5.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(5.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(3.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineToRelative(-7.0f)
            horizontalLineToRelative(1.7f)
            curveToRelative(0.46f, 0.0f, 0.68f, -0.57f, 0.33f, -0.87f)
            lineTo(12.67f, 3.6f)
            curveToRelative(-0.38f, -0.34f, -0.96f, -0.34f, -1.34f, 0.0f)
            lineToRelative(-8.36f, 7.53f)
            curveToRelative(-0.34f, 0.3f, -0.13f, 0.87f, 0.33f, 0.87f)
            horizontalLineTo(5.0f)
            verticalLineToRelative(7.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(3.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            close()
            }
        }
    }

    val Language: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Language") {
            flowlynxPath {
            moveTo(11.99f, 2.0f)
            curveTo(6.47f, 2.0f, 2.0f, 6.48f, 2.0f, 12.0f)
            reflectiveCurveToRelative(4.47f, 10.0f, 9.99f, 10.0f)
            curveTo(17.52f, 22.0f, 22.0f, 17.52f, 22.0f, 12.0f)
            reflectiveCurveTo(17.52f, 2.0f, 11.99f, 2.0f)
            close()
            moveTo(18.92f, 8.0f)
            horizontalLineToRelative(-2.95f)
            curveToRelative(-0.32f, -1.25f, -0.78f, -2.45f, -1.38f, -3.56f)
            curveToRelative(1.84f, 0.63f, 3.37f, 1.91f, 4.33f, 3.56f)
            close()
            moveTo(12.0f, 4.04f)
            curveToRelative(0.83f, 1.2f, 1.48f, 2.53f, 1.91f, 3.96f)
            horizontalLineToRelative(-3.82f)
            curveToRelative(0.43f, -1.43f, 1.08f, -2.76f, 1.91f, -3.96f)
            close()
            moveTo(4.26f, 14.0f)
            curveTo(4.1f, 13.36f, 4.0f, 12.69f, 4.0f, 12.0f)
            reflectiveCurveToRelative(0.1f, -1.36f, 0.26f, -2.0f)
            horizontalLineToRelative(3.38f)
            curveToRelative(-0.08f, 0.66f, -0.14f, 1.32f, -0.14f, 2.0f)
            reflectiveCurveToRelative(0.06f, 1.34f, 0.14f, 2.0f)
            lineTo(4.26f, 14.0f)
            close()
            moveTo(5.08f, 16.0f)
            horizontalLineToRelative(2.95f)
            curveToRelative(0.32f, 1.25f, 0.78f, 2.45f, 1.38f, 3.56f)
            curveToRelative(-1.84f, -0.63f, -3.37f, -1.9f, -4.33f, -3.56f)
            close()
            moveTo(8.03f, 8.0f)
            lineTo(5.08f, 8.0f)
            curveToRelative(0.96f, -1.66f, 2.49f, -2.93f, 4.33f, -3.56f)
            curveTo(8.81f, 5.55f, 8.35f, 6.75f, 8.03f, 8.0f)
            close()
            moveTo(12.0f, 19.96f)
            curveToRelative(-0.83f, -1.2f, -1.48f, -2.53f, -1.91f, -3.96f)
            horizontalLineToRelative(3.82f)
            curveToRelative(-0.43f, 1.43f, -1.08f, 2.76f, -1.91f, 3.96f)
            close()
            moveTo(14.34f, 14.0f)
            lineTo(9.66f, 14.0f)
            curveToRelative(-0.09f, -0.66f, -0.16f, -1.32f, -0.16f, -2.0f)
            reflectiveCurveToRelative(0.07f, -1.35f, 0.16f, -2.0f)
            horizontalLineToRelative(4.68f)
            curveToRelative(0.09f, 0.65f, 0.16f, 1.32f, 0.16f, 2.0f)
            reflectiveCurveToRelative(-0.07f, 1.34f, -0.16f, 2.0f)
            close()
            moveTo(14.59f, 19.56f)
            curveToRelative(0.6f, -1.11f, 1.06f, -2.31f, 1.38f, -3.56f)
            horizontalLineToRelative(2.95f)
            curveToRelative(-0.96f, 1.65f, -2.49f, 2.93f, -4.33f, 3.56f)
            close()
            moveTo(16.36f, 14.0f)
            curveToRelative(0.08f, -0.66f, 0.14f, -1.32f, 0.14f, -2.0f)
            reflectiveCurveToRelative(-0.06f, -1.34f, -0.14f, -2.0f)
            horizontalLineToRelative(3.38f)
            curveToRelative(0.16f, 0.64f, 0.26f, 1.31f, 0.26f, 2.0f)
            reflectiveCurveToRelative(-0.1f, 1.36f, -0.26f, 2.0f)
            horizontalLineToRelative(-3.38f)
            close()
            }
        }
    }

    val LightMode: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.LightMode") {
            flowlynxPath {
            moveTo(12.0f, 7.0f)
            curveToRelative(-2.76f, 0.0f, -5.0f, 2.24f, -5.0f, 5.0f)
            reflectiveCurveToRelative(2.24f, 5.0f, 5.0f, 5.0f)
            reflectiveCurveToRelative(5.0f, -2.24f, 5.0f, -5.0f)
            reflectiveCurveTo(14.76f, 7.0f, 12.0f, 7.0f)
            lineTo(12.0f, 7.0f)
            close()
            moveTo(2.0f, 13.0f)
            lineToRelative(2.0f, 0.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            lineToRelative(-2.0f, 0.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveTo(1.45f, 13.0f, 2.0f, 13.0f)
            close()
            moveTo(20.0f, 13.0f)
            lineToRelative(2.0f, 0.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            lineToRelative(-2.0f, 0.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveTo(19.45f, 13.0f, 20.0f, 13.0f)
            close()
            moveTo(11.0f, 2.0f)
            verticalLineToRelative(2.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineTo(2.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            reflectiveCurveTo(11.0f, 1.45f, 11.0f, 2.0f)
            close()
            moveTo(11.0f, 20.0f)
            verticalLineToRelative(2.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineToRelative(-2.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            curveTo(11.45f, 19.0f, 11.0f, 19.45f, 11.0f, 20.0f)
            close()
            moveTo(5.99f, 4.58f)
            curveToRelative(-0.39f, -0.39f, -1.03f, -0.39f, -1.41f, 0.0f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.03f, 0.0f, 1.41f)
            lineToRelative(1.06f, 1.06f)
            curveToRelative(0.39f, 0.39f, 1.03f, 0.39f, 1.41f, 0.0f)
            reflectiveCurveToRelative(0.39f, -1.03f, 0.0f, -1.41f)
            lineTo(5.99f, 4.58f)
            close()
            moveTo(18.36f, 16.95f)
            curveToRelative(-0.39f, -0.39f, -1.03f, -0.39f, -1.41f, 0.0f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.03f, 0.0f, 1.41f)
            lineToRelative(1.06f, 1.06f)
            curveToRelative(0.39f, 0.39f, 1.03f, 0.39f, 1.41f, 0.0f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.03f, 0.0f, -1.41f)
            lineTo(18.36f, 16.95f)
            close()
            moveTo(19.42f, 5.99f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.03f, 0.0f, -1.41f)
            curveToRelative(-0.39f, -0.39f, -1.03f, -0.39f, -1.41f, 0.0f)
            lineToRelative(-1.06f, 1.06f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.03f, 0.0f, 1.41f)
            reflectiveCurveToRelative(1.03f, 0.39f, 1.41f, 0.0f)
            lineTo(19.42f, 5.99f)
            close()
            moveTo(7.05f, 18.36f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.03f, 0.0f, -1.41f)
            curveToRelative(-0.39f, -0.39f, -1.03f, -0.39f, -1.41f, 0.0f)
            lineToRelative(-1.06f, 1.06f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.03f, 0.0f, 1.41f)
            reflectiveCurveToRelative(1.03f, 0.39f, 1.41f, 0.0f)
            lineTo(7.05f, 18.36f)
            close()
            }
        }
    }

    val Lock: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Lock") {
            flowlynxPath {
            moveTo(18.0f, 8.0f)
            horizontalLineToRelative(-1.0f)
            lineTo(17.0f, 6.0f)
            curveToRelative(0.0f, -2.76f, -2.24f, -5.0f, -5.0f, -5.0f)
            reflectiveCurveTo(7.0f, 3.24f, 7.0f, 6.0f)
            verticalLineToRelative(2.0f)
            lineTo(6.0f, 8.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(10.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(12.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            lineTo(20.0f, 10.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(12.0f, 17.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, -0.9f, -2.0f, -2.0f)
            reflectiveCurveToRelative(0.9f, -2.0f, 2.0f, -2.0f)
            reflectiveCurveToRelative(2.0f, 0.9f, 2.0f, 2.0f)
            reflectiveCurveToRelative(-0.9f, 2.0f, -2.0f, 2.0f)
            close()
            moveTo(9.0f, 8.0f)
            lineTo(9.0f, 6.0f)
            curveToRelative(0.0f, -1.66f, 1.34f, -3.0f, 3.0f, -3.0f)
            reflectiveCurveToRelative(3.0f, 1.34f, 3.0f, 3.0f)
            verticalLineToRelative(2.0f)
            lineTo(9.0f, 8.0f)
            close()
            }
        }
    }

    val MoreVert: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.MoreVert") {
            flowlynxPath {
            moveTo(12.0f, 8.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            reflectiveCurveToRelative(-2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            close()
            moveTo(12.0f, 10.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(12.0f, 16.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
            }
        }
    }

    val MusicNote: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.MusicNote") {
            flowlynxPath {
            moveTo(12.0f, 5.0f)
            verticalLineToRelative(8.55f)
            curveToRelative(-0.94f, -0.54f, -2.1f, -0.75f, -3.33f, -0.32f)
            curveToRelative(-1.34f, 0.48f, -2.37f, 1.67f, -2.61f, 3.07f)
            curveToRelative(-0.46f, 2.74f, 1.86f, 5.08f, 4.59f, 4.65f)
            curveToRelative(1.96f, -0.31f, 3.35f, -2.11f, 3.35f, -4.1f)
            verticalLineTo(7.0f)
            horizontalLineToRelative(2.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            horizontalLineToRelative(-2.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            close()
            }
        }
    }

    val OpenInNew: ImageVector by lazy {
        flowlynxIcon(name = "AutoMirrored.Rounded.OpenInNew", autoMirror = true) {
            flowlynxPath {
            moveTo(18.0f, 19.0f)
            horizontalLineTo(6.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            verticalLineTo(6.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(5.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineTo(5.0f)
            curveToRelative(-1.11f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(14.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(14.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineToRelative(-6.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
            verticalLineToRelative(5.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            close()
            moveTo(14.0f, 4.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(2.59f)
            lineToRelative(-9.13f, 9.13f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0.0f, 1.41f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0.0f)
            lineTo(19.0f, 6.41f)
            verticalLineTo(9.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineTo(4.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(-5.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            close()
            }
        }
    }

    val Palette: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Palette") {
            flowlynxPath {
            moveTo(12.0f, 2.0f)
            curveTo(6.49f, 2.0f, 2.0f, 6.49f, 2.0f, 12.0f)
            reflectiveCurveToRelative(4.49f, 10.0f, 10.0f, 10.0f)
            curveToRelative(1.38f, 0.0f, 2.5f, -1.12f, 2.5f, -2.5f)
            curveToRelative(0.0f, -0.61f, -0.23f, -1.2f, -0.64f, -1.67f)
            curveToRelative(-0.08f, -0.1f, -0.13f, -0.21f, -0.13f, -0.33f)
            curveToRelative(0.0f, -0.28f, 0.22f, -0.5f, 0.5f, -0.5f)
            horizontalLineTo(16.0f)
            curveToRelative(3.31f, 0.0f, 6.0f, -2.69f, 6.0f, -6.0f)
            curveTo(22.0f, 6.04f, 17.51f, 2.0f, 12.0f, 2.0f)
            close()
            moveTo(17.5f, 13.0f)
            curveToRelative(-0.83f, 0.0f, -1.5f, -0.67f, -1.5f, -1.5f)
            curveToRelative(0.0f, -0.83f, 0.67f, -1.5f, 1.5f, -1.5f)
            reflectiveCurveToRelative(1.5f, 0.67f, 1.5f, 1.5f)
            curveTo(19.0f, 12.33f, 18.33f, 13.0f, 17.5f, 13.0f)
            close()
            moveTo(14.5f, 9.0f)
            curveTo(13.67f, 9.0f, 13.0f, 8.33f, 13.0f, 7.5f)
            curveTo(13.0f, 6.67f, 13.67f, 6.0f, 14.5f, 6.0f)
            reflectiveCurveTo(16.0f, 6.67f, 16.0f, 7.5f)
            curveTo(16.0f, 8.33f, 15.33f, 9.0f, 14.5f, 9.0f)
            close()
            moveTo(5.0f, 11.5f)
            curveTo(5.0f, 10.67f, 5.67f, 10.0f, 6.5f, 10.0f)
            reflectiveCurveTo(8.0f, 10.67f, 8.0f, 11.5f)
            curveTo(8.0f, 12.33f, 7.33f, 13.0f, 6.5f, 13.0f)
            reflectiveCurveTo(5.0f, 12.33f, 5.0f, 11.5f)
            close()
            moveTo(11.0f, 7.5f)
            curveTo(11.0f, 8.33f, 10.33f, 9.0f, 9.5f, 9.0f)
            reflectiveCurveTo(8.0f, 8.33f, 8.0f, 7.5f)
            curveTo(8.0f, 6.67f, 8.67f, 6.0f, 9.5f, 6.0f)
            reflectiveCurveTo(11.0f, 6.67f, 11.0f, 7.5f)
            close()
            }
        }
    }

    val PushPin: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.PushPin") {
            flowlynxPath(pathFillType = EvenOdd) {
            moveTo(19.0f, 12.87f)
            curveToRelative(0.0f, -0.47f, -0.34f, -0.85f, -0.8f, -0.98f)
            curveTo(16.93f, 11.54f, 16.0f, 10.38f, 16.0f, 9.0f)
            verticalLineTo(4.0f)
            lineToRelative(1.0f, 0.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineTo(7.0f)
            curveTo(6.45f, 2.0f, 6.0f, 2.45f, 6.0f, 3.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            lineToRelative(1.0f, 0.0f)
            verticalLineToRelative(5.0f)
            curveToRelative(0.0f, 1.38f, -0.93f, 2.54f, -2.2f, 2.89f)
            curveTo(5.34f, 12.02f, 5.0f, 12.4f, 5.0f, 12.87f)
            verticalLineTo(13.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(4.98f)
            lineTo(11.0f, 21.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            lineToRelative(-0.02f, -7.0f)
            horizontalLineTo(18.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineTo(12.87f)
            close()
            }
        }
    }

    val Refresh: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Refresh") {
            flowlynxPath {
            moveTo(17.65f, 6.35f)
            curveToRelative(-1.63f, -1.63f, -3.94f, -2.57f, -6.48f, -2.31f)
            curveToRelative(-3.67f, 0.37f, -6.69f, 3.35f, -7.1f, 7.02f)
            curveTo(3.52f, 15.91f, 7.27f, 20.0f, 12.0f, 20.0f)
            curveToRelative(3.19f, 0.0f, 5.93f, -1.87f, 7.21f, -4.56f)
            curveToRelative(0.32f, -0.67f, -0.16f, -1.44f, -0.9f, -1.44f)
            curveToRelative(-0.37f, 0.0f, -0.72f, 0.2f, -0.88f, 0.53f)
            curveToRelative(-1.13f, 2.43f, -3.84f, 3.97f, -6.8f, 3.31f)
            curveToRelative(-2.22f, -0.49f, -4.01f, -2.3f, -4.48f, -4.52f)
            curveTo(5.31f, 9.44f, 8.26f, 6.0f, 12.0f, 6.0f)
            curveToRelative(1.66f, 0.0f, 3.14f, 0.69f, 4.22f, 1.78f)
            lineToRelative(-1.51f, 1.51f)
            curveToRelative(-0.63f, 0.63f, -0.19f, 1.71f, 0.7f, 1.71f)
            horizontalLineTo(19.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineTo(6.41f)
            curveToRelative(0.0f, -0.89f, -1.08f, -1.34f, -1.71f, -0.71f)
            lineToRelative(-0.64f, 0.65f)
            close()
            }
        }
    }

    val RocketLaunch: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.RocketLaunch") {
            flowlynxPath {
            moveTo(9.19f, 6.35f)
            curveToRelative(-2.04f, 2.29f, -3.44f, 5.58f, -3.57f, 5.89f)
            lineToRelative(-2.26f, -0.97f)
            curveToRelative(-0.65f, -0.28f, -0.81f, -1.13f, -0.31f, -1.63f)
            lineToRelative(3.01f, -3.01f)
            curveToRelative(0.47f, -0.47f, 1.15f, -0.68f, 1.81f, -0.55f)
            lineTo(9.19f, 6.35f)
            lineTo(9.19f, 6.35f)
            close()
            moveTo(10.68f, 16.51f)
            curveToRelative(0.3f, 0.3f, 0.74f, 0.38f, 1.12f, 0.2f)
            curveToRelative(1.16f, -0.54f, 3.65f, -1.81f, 5.26f, -3.42f)
            curveToRelative(4.59f, -4.59f, 4.63f, -8.33f, 4.36f, -9.93f)
            curveToRelative(-0.07f, -0.4f, -0.39f, -0.72f, -0.79f, -0.79f)
            curveToRelative(-1.6f, -0.27f, -5.34f, -0.23f, -9.93f, 4.36f)
            curveToRelative(-1.61f, 1.61f, -2.87f, 4.1f, -3.42f, 5.26f)
            curveToRelative(-0.18f, 0.38f, -0.09f, 0.83f, 0.2f, 1.12f)
            lineTo(10.68f, 16.51f)
            close()
            moveTo(17.65f, 14.81f)
            curveToRelative(-2.29f, 2.04f, -5.58f, 3.44f, -5.89f, 3.57f)
            lineToRelative(0.97f, 2.26f)
            curveToRelative(0.28f, 0.65f, 1.13f, 0.81f, 1.63f, 0.31f)
            lineToRelative(3.01f, -3.01f)
            curveToRelative(0.47f, -0.47f, 0.68f, -1.15f, 0.55f, -1.81f)
            lineTo(17.65f, 14.81f)
            lineTo(17.65f, 14.81f)
            close()
            moveTo(8.94f, 17.41f)
            curveToRelative(0.2f, 1.06f, -0.15f, 2.04f, -0.82f, 2.71f)
            curveToRelative(-0.77f, 0.77f, -3.16f, 1.34f, -4.71f, 1.64f)
            curveToRelative(-0.69f, 0.13f, -1.3f, -0.48f, -1.17f, -1.17f)
            curveToRelative(0.3f, -1.55f, 0.86f, -3.94f, 1.64f, -4.71f)
            curveToRelative(0.67f, -0.67f, 1.65f, -1.02f, 2.71f, -0.82f)
            curveTo(7.76f, 15.28f, 8.72f, 16.24f, 8.94f, 17.41f)
            close()
            moveTo(13.0f, 9.0f)
            curveToRelative(0.0f, -1.1f, 0.9f, -2.0f, 2.0f, -2.0f)
            reflectiveCurveToRelative(2.0f, 0.9f, 2.0f, 2.0f)
            reflectiveCurveToRelative(-0.9f, 2.0f, -2.0f, 2.0f)
            reflectiveCurveTo(13.0f, 10.1f, 13.0f, 9.0f)
            close()
            }
        }
    }

    val School: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.School") {
            flowlynxPath {
            moveTo(5.0f, 13.18f)
            verticalLineToRelative(2.81f)
            curveToRelative(0.0f, 0.73f, 0.4f, 1.41f, 1.04f, 1.76f)
            lineToRelative(5.0f, 2.73f)
            curveToRelative(0.6f, 0.33f, 1.32f, 0.33f, 1.92f, 0.0f)
            lineToRelative(5.0f, -2.73f)
            curveToRelative(0.64f, -0.35f, 1.04f, -1.03f, 1.04f, -1.76f)
            verticalLineToRelative(-2.81f)
            lineToRelative(-6.04f, 3.3f)
            curveToRelative(-0.6f, 0.33f, -1.32f, 0.33f, -1.92f, 0.0f)
            lineTo(5.0f, 13.18f)
            close()
            moveTo(11.04f, 3.52f)
            lineToRelative(-8.43f, 4.6f)
            curveToRelative(-0.69f, 0.38f, -0.69f, 1.38f, 0.0f, 1.76f)
            lineToRelative(8.43f, 4.6f)
            curveToRelative(0.6f, 0.33f, 1.32f, 0.33f, 1.92f, 0.0f)
            lineTo(21.0f, 10.09f)
            lineTo(21.0f, 16.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            lineTo(23.0f, 9.59f)
            curveToRelative(0.0f, -0.37f, -0.2f, -0.7f, -0.52f, -0.88f)
            lineToRelative(-9.52f, -5.19f)
            curveToRelative(-0.6f, -0.32f, -1.32f, -0.32f, -1.92f, 0.0f)
            close()
            }
        }
    }

    val Science: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Science") {
            flowlynxPath {
            moveTo(20.54f, 17.73f)
            lineTo(15.0f, 11.0f)
            verticalLineTo(5.0f)
            horizontalLineToRelative(1.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineTo(8.0f)
            curveTo(7.45f, 3.0f, 7.0f, 3.45f, 7.0f, 4.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(1.0f)
            verticalLineToRelative(6.0f)
            lineToRelative(-5.54f, 6.73f)
            curveTo(3.14f, 18.12f, 3.0f, 18.56f, 3.0f, 19.0f)
            curveToRelative(0.01f, 1.03f, 0.82f, 2.0f, 2.0f, 2.0f)
            horizontalLineTo(19.0f)
            curveToRelative(1.19f, 0.0f, 2.0f, -0.97f, 2.0f, -2.0f)
            curveTo(21.0f, 18.56f, 20.86f, 18.12f, 20.54f, 17.73f)
            close()
            }
        }
    }

    val Search: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Search") {
            flowlynxPath {
            moveTo(15.5f, 14.0f)
            horizontalLineToRelative(-0.79f)
            lineToRelative(-0.28f, -0.27f)
            curveToRelative(1.2f, -1.4f, 1.82f, -3.31f, 1.48f, -5.34f)
            curveToRelative(-0.47f, -2.78f, -2.79f, -5.0f, -5.59f, -5.34f)
            curveToRelative(-4.23f, -0.52f, -7.79f, 3.04f, -7.27f, 7.27f)
            curveToRelative(0.34f, 2.8f, 2.56f, 5.12f, 5.34f, 5.59f)
            curveToRelative(2.03f, 0.34f, 3.94f, -0.28f, 5.34f, -1.48f)
            lineToRelative(0.27f, 0.28f)
            verticalLineToRelative(0.79f)
            lineToRelative(4.25f, 4.25f)
            curveToRelative(0.41f, 0.41f, 1.08f, 0.41f, 1.49f, 0.0f)
            curveToRelative(0.41f, -0.41f, 0.41f, -1.08f, 0.0f, -1.49f)
            lineTo(15.5f, 14.0f)
            close()
            moveTo(9.5f, 14.0f)
            curveTo(7.01f, 14.0f, 5.0f, 11.99f, 5.0f, 9.5f)
            reflectiveCurveTo(7.01f, 5.0f, 9.5f, 5.0f)
            reflectiveCurveTo(14.0f, 7.01f, 14.0f, 9.5f)
            reflectiveCurveTo(11.99f, 14.0f, 9.5f, 14.0f)
            close()
            }
        }
    }

    val Settings: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Settings") {
            flowlynxPath {
            moveTo(19.5f, 12.0f)
            curveToRelative(0.0f, -0.23f, -0.01f, -0.45f, -0.03f, -0.68f)
            lineToRelative(1.86f, -1.41f)
            curveToRelative(0.4f, -0.3f, 0.51f, -0.86f, 0.26f, -1.3f)
            lineToRelative(-1.87f, -3.23f)
            curveToRelative(-0.25f, -0.44f, -0.79f, -0.62f, -1.25f, -0.42f)
            lineToRelative(-2.15f, 0.91f)
            curveToRelative(-0.37f, -0.26f, -0.76f, -0.49f, -1.17f, -0.68f)
            lineToRelative(-0.29f, -2.31f)
            curveTo(14.8f, 2.38f, 14.37f, 2.0f, 13.87f, 2.0f)
            horizontalLineToRelative(-3.73f)
            curveTo(9.63f, 2.0f, 9.2f, 2.38f, 9.14f, 2.88f)
            lineTo(8.85f, 5.19f)
            curveToRelative(-0.41f, 0.19f, -0.8f, 0.42f, -1.17f, 0.68f)
            lineTo(5.53f, 4.96f)
            curveToRelative(-0.46f, -0.2f, -1.0f, -0.02f, -1.25f, 0.42f)
            lineTo(2.41f, 8.62f)
            curveToRelative(-0.25f, 0.44f, -0.14f, 0.99f, 0.26f, 1.3f)
            lineToRelative(1.86f, 1.41f)
            curveTo(4.51f, 11.55f, 4.5f, 11.77f, 4.5f, 12.0f)
            reflectiveCurveToRelative(0.01f, 0.45f, 0.03f, 0.68f)
            lineToRelative(-1.86f, 1.41f)
            curveToRelative(-0.4f, 0.3f, -0.51f, 0.86f, -0.26f, 1.3f)
            lineToRelative(1.87f, 3.23f)
            curveToRelative(0.25f, 0.44f, 0.79f, 0.62f, 1.25f, 0.42f)
            lineToRelative(2.15f, -0.91f)
            curveToRelative(0.37f, 0.26f, 0.76f, 0.49f, 1.17f, 0.68f)
            lineToRelative(0.29f, 2.31f)
            curveTo(9.2f, 21.62f, 9.63f, 22.0f, 10.13f, 22.0f)
            horizontalLineToRelative(3.73f)
            curveToRelative(0.5f, 0.0f, 0.93f, -0.38f, 0.99f, -0.88f)
            lineToRelative(0.29f, -2.31f)
            curveToRelative(0.41f, -0.19f, 0.8f, -0.42f, 1.17f, -0.68f)
            lineToRelative(2.15f, 0.91f)
            curveToRelative(0.46f, 0.2f, 1.0f, 0.02f, 1.25f, -0.42f)
            lineToRelative(1.87f, -3.23f)
            curveToRelative(0.25f, -0.44f, 0.14f, -0.99f, -0.26f, -1.3f)
            lineToRelative(-1.86f, -1.41f)
            curveTo(19.49f, 12.45f, 19.5f, 12.23f, 19.5f, 12.0f)
            close()
            moveTo(12.04f, 15.5f)
            curveToRelative(-1.93f, 0.0f, -3.5f, -1.57f, -3.5f, -3.5f)
            reflectiveCurveToRelative(1.57f, -3.5f, 3.5f, -3.5f)
            reflectiveCurveToRelative(3.5f, 1.57f, 3.5f, 3.5f)
            reflectiveCurveTo(13.97f, 15.5f, 12.04f, 15.5f)
            close()
            }
        }
    }

    val Shield: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Shield") {
            flowlynxPath {
            moveTo(11.3f, 2.26f)
            lineToRelative(-6.0f, 2.25f)
            curveTo(4.52f, 4.81f, 4.0f, 5.55f, 4.0f, 6.39f)
            verticalLineToRelative(4.7f)
            curveToRelative(0.0f, 4.83f, 3.13f, 9.37f, 7.43f, 10.75f)
            curveToRelative(0.37f, 0.12f, 0.77f, 0.12f, 1.14f, 0.0f)
            curveToRelative(4.3f, -1.38f, 7.43f, -5.91f, 7.43f, -10.75f)
            verticalLineToRelative(-4.7f)
            curveToRelative(0.0f, -0.83f, -0.52f, -1.58f, -1.3f, -1.87f)
            lineToRelative(-6.0f, -2.25f)
            curveTo(12.25f, 2.09f, 11.75f, 2.09f, 11.3f, 2.26f)
            close()
            }
        }
    }

    val ShoppingBag: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.ShoppingBag") {
            flowlynxPath {
            moveTo(18.0f, 6.0f)
            horizontalLineToRelative(-2.0f)
            curveToRelative(0.0f, -2.21f, -1.79f, -4.0f, -4.0f, -4.0f)
            reflectiveCurveTo(8.0f, 3.79f, 8.0f, 6.0f)
            horizontalLineTo(6.0f)
            curveTo(4.9f, 6.0f, 4.0f, 6.9f, 4.0f, 8.0f)
            verticalLineToRelative(12.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(12.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(8.0f)
            curveTo(20.0f, 6.9f, 19.1f, 6.0f, 18.0f, 6.0f)
            close()
            moveTo(10.0f, 10.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
            verticalLineTo(8.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(10.0f)
            close()
            moveTo(12.0f, 4.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, 0.9f, 2.0f, 2.0f)
            horizontalLineToRelative(-4.0f)
            curveTo(10.0f, 4.9f, 10.9f, 4.0f, 12.0f, 4.0f)
            close()
            moveTo(16.0f, 10.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            reflectiveCurveToRelative(-1.0f, -0.45f, -1.0f, -1.0f)
            verticalLineTo(8.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(10.0f)
            close()
            }
        }
    }

    val Star: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Star") {
            flowlynxPath {
            moveTo(12.0f, 17.27f)
            lineToRelative(4.15f, 2.51f)
            curveToRelative(0.76f, 0.46f, 1.69f, -0.22f, 1.49f, -1.08f)
            lineToRelative(-1.1f, -4.72f)
            lineToRelative(3.67f, -3.18f)
            curveToRelative(0.67f, -0.58f, 0.31f, -1.68f, -0.57f, -1.75f)
            lineToRelative(-4.83f, -0.41f)
            lineToRelative(-1.89f, -4.46f)
            curveToRelative(-0.34f, -0.81f, -1.5f, -0.81f, -1.84f, 0.0f)
            lineTo(9.19f, 8.63f)
            lineTo(4.36f, 9.04f)
            curveToRelative(-0.88f, 0.07f, -1.24f, 1.17f, -0.57f, 1.75f)
            lineToRelative(3.67f, 3.18f)
            lineToRelative(-1.1f, 4.72f)
            curveToRelative(-0.2f, 0.86f, 0.73f, 1.54f, 1.49f, 1.08f)
            lineTo(12.0f, 17.27f)
            close()
            }
        }
    }

    val Storefront: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Storefront") {
            flowlynxPath {
            moveTo(21.9f, 7.89f)
            lineToRelative(-1.05f, -3.37f)
            curveToRelative(-0.22f, -0.9f, -1.0f, -1.52f, -1.91f, -1.52f)
            horizontalLineTo(5.05f)
            curveToRelative(-0.9f, 0.0f, -1.69f, 0.63f, -1.9f, 1.52f)
            lineTo(2.1f, 7.89f)
            curveTo(1.64f, 9.86f, 2.95f, 11.0f, 3.0f, 11.06f)
            verticalLineTo(19.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(14.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineToRelative(-7.94f)
            curveTo(22.12f, 9.94f, 22.09f, 8.65f, 21.9f, 7.89f)
            close()
            moveTo(13.0f, 5.0f)
            horizontalLineToRelative(1.96f)
            lineToRelative(0.54f, 3.52f)
            curveTo(15.59f, 9.23f, 15.11f, 10.0f, 14.22f, 10.0f)
            curveTo(13.55f, 10.0f, 13.0f, 9.41f, 13.0f, 8.69f)
            verticalLineTo(5.0f)
            close()
            moveTo(6.44f, 8.86f)
            curveTo(6.36f, 9.51f, 5.84f, 10.0f, 5.23f, 10.0f)
            curveTo(4.3f, 10.0f, 3.88f, 9.03f, 4.04f, 8.36f)
            lineTo(5.05f, 5.0f)
            horizontalLineToRelative(1.97f)
            lineTo(6.44f, 8.86f)
            close()
            moveTo(11.0f, 8.69f)
            curveTo(11.0f, 9.41f, 10.45f, 10.0f, 9.71f, 10.0f)
            curveToRelative(-0.75f, 0.0f, -1.3f, -0.7f, -1.22f, -1.48f)
            lineTo(9.04f, 5.0f)
            horizontalLineTo(11.0f)
            verticalLineTo(8.69f)
            close()
            moveTo(18.77f, 10.0f)
            curveToRelative(-0.61f, 0.0f, -1.14f, -0.49f, -1.21f, -1.14f)
            lineTo(16.98f, 5.0f)
            lineToRelative(1.93f, -0.01f)
            lineToRelative(1.05f, 3.37f)
            curveTo(20.12f, 9.03f, 19.71f, 10.0f, 18.77f, 10.0f)
            close()
            }
        }
    }

    val SwapHoriz: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.SwapHoriz") {
            flowlynxPath {
            moveTo(6.14f, 11.86f)
            lineToRelative(-2.78f, 2.79f)
            curveToRelative(-0.19f, 0.2f, -0.19f, 0.51f, 0.0f, 0.71f)
            lineToRelative(2.78f, 2.79f)
            curveToRelative(0.31f, 0.32f, 0.85f, 0.09f, 0.85f, -0.35f)
            lineTo(6.99f, 16.0f)
            lineTo(13.0f, 16.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            lineTo(6.99f, 14.0f)
            verticalLineToRelative(-1.79f)
            curveToRelative(0.0f, -0.45f, -0.54f, -0.67f, -0.85f, -0.35f)
            close()
            moveTo(20.65f, 8.65f)
            lineToRelative(-2.78f, -2.79f)
            curveToRelative(-0.31f, -0.32f, -0.85f, -0.09f, -0.85f, 0.35f)
            lineTo(17.02f, 8.0f)
            lineTo(11.0f, 8.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(6.01f)
            verticalLineToRelative(1.79f)
            curveToRelative(0.0f, 0.45f, 0.54f, 0.67f, 0.85f, 0.35f)
            lineToRelative(2.78f, -2.79f)
            curveToRelative(0.2f, -0.19f, 0.2f, -0.51f, 0.01f, -0.7f)
            close()
            }
        }
    }

    val Tune: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Tune") {
            flowlynxPath {
            moveTo(3.0f, 18.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(5.0f)
            verticalLineToRelative(-2.0f)
            lineTo(4.0f, 17.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            close()
            moveTo(3.0f, 6.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(9.0f)
            lineTo(13.0f, 5.0f)
            lineTo(4.0f, 5.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            close()
            moveTo(13.0f, 20.0f)
            verticalLineToRelative(-1.0f)
            horizontalLineToRelative(7.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(-7.0f)
            verticalLineToRelative(-1.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
            verticalLineToRelative(4.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            close()
            moveTo(7.0f, 10.0f)
            verticalLineToRelative(1.0f)
            lineTo(4.0f, 11.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(1.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineToRelative(-4.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
            close()
            moveTo(21.0f, 12.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(-9.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(9.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            close()
            moveTo(16.0f, 9.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            lineTo(17.0f, 7.0f)
            horizontalLineToRelative(3.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(-3.0f)
            lineTo(17.0f, 4.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
            verticalLineToRelative(4.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            close()
            }
        }
    }

    val Work: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Work") {
            flowlynxPath {
            moveTo(20.0f, 6.0f)
            horizontalLineToRelative(-4.0f)
            lineTo(16.0f, 4.0f)
            curveToRelative(0.0f, -1.11f, -0.89f, -2.0f, -2.0f, -2.0f)
            horizontalLineToRelative(-4.0f)
            curveToRelative(-1.11f, 0.0f, -2.0f, 0.89f, -2.0f, 2.0f)
            verticalLineToRelative(2.0f)
            lineTo(4.0f, 6.0f)
            curveToRelative(-1.11f, 0.0f, -1.99f, 0.89f, -1.99f, 2.0f)
            lineTo(2.0f, 19.0f)
            curveToRelative(0.0f, 1.11f, 0.89f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.11f, 0.0f, 2.0f, -0.89f, 2.0f, -2.0f)
            lineTo(22.0f, 8.0f)
            curveToRelative(0.0f, -1.11f, -0.89f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(14.0f, 6.0f)
            horizontalLineToRelative(-4.0f)
            lineTo(10.0f, 4.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(2.0f)
            close()
            }
        }
    }

    val MenuBook: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.MenuBook") {
            flowlynxPath {
            moveTo(21.0f, 5.0f)
            curveToRelative(-1.11f, -0.35f, -2.33f, -0.5f, -3.5f, -0.5f)
            curveToRelative(-1.95f, 0.0f, -4.05f, 0.4f, -5.5f, 1.5f)
            curveToRelative(-1.45f, -1.1f, -3.55f, -1.5f, -5.5f, -1.5f)
            reflectiveCurveTo(2.45f, 4.9f, 1.0f, 6.0f)
            verticalLineToRelative(14.65f)
            curveToRelative(0.0f, 0.25f, 0.25f, 0.5f, 0.5f, 0.5f)
            curveToRelative(0.1f, 0.0f, 0.15f, -0.05f, 0.25f, -0.05f)
            curveTo(3.1f, 20.45f, 5.05f, 20.0f, 6.5f, 20.0f)
            curveToRelative(1.95f, 0.0f, 4.05f, 0.4f, 5.5f, 1.5f)
            curveToRelative(1.35f, -0.85f, 3.8f, -1.5f, 5.5f, -1.5f)
            curveToRelative(1.65f, 0.0f, 3.35f, 0.3f, 4.75f, 1.05f)
            curveToRelative(0.1f, 0.05f, 0.15f, 0.05f, 0.25f, 0.05f)
            curveToRelative(0.25f, 0.0f, 0.5f, -0.25f, 0.5f, -0.5f)
            verticalLineTo(6.0f)
            curveToRelative(-0.6f, -0.45f, -1.25f, -0.75f, -2.0f, -1.0f)
            close()
            moveTo(21.0f, 18.5f)
            curveToRelative(-1.1f, -0.35f, -2.3f, -0.5f, -3.5f, -0.5f)
            curveToRelative(-1.7f, 0.0f, -4.15f, 0.65f, -5.5f, 1.5f)
            verticalLineTo(8.0f)
            curveToRelative(1.35f, -0.85f, 3.8f, -1.5f, 5.5f, -1.5f)
            curveToRelative(1.2f, 0.0f, 2.4f, 0.15f, 3.5f, 0.5f)
            verticalLineToRelative(11.5f)
            close()
            }
        }
    }

    val SportsEsports: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.SportsEsports") {
            flowlynxPath {
            moveTo(21.58f, 16.09f)
            lineToRelative(-1.09f, -7.66f)
            curveTo(20.21f, 6.46f, 18.52f, 5.0f, 16.53f, 5.0f)
            horizontalLineTo(7.47f)
            curveTo(5.48f, 5.0f, 3.79f, 6.46f, 3.51f, 8.43f)
            lineToRelative(-1.09f, 7.66f)
            curveTo(2.2f, 17.63f, 3.39f, 19.0f, 4.94f, 19.0f)
            curveToRelative(0.68f, 0.0f, 1.32f, -0.27f, 1.8f, -0.75f)
            lineTo(9.0f, 16.0f)
            horizontalLineToRelative(6.0f)
            lineToRelative(2.25f, 2.25f)
            curveToRelative(0.48f, 0.48f, 1.13f, 0.75f, 1.8f, 0.75f)
            curveTo(20.61f, 19.0f, 21.8f, 17.63f, 21.58f, 16.09f)
            close()
            moveTo(11.0f, 11.0f)
            horizontalLineTo(9.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(8.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineTo(6.0f)
            verticalLineToRelative(-1.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(8.0f)
            horizontalLineToRelative(1.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(11.0f)
            close()
            moveTo(15.0f, 10.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
            reflectiveCurveToRelative(1.0f, 0.45f, 1.0f, 1.0f)
            reflectiveCurveTo(15.55f, 10.0f, 15.0f, 10.0f)
            close()
            moveTo(17.0f, 13.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
            reflectiveCurveToRelative(1.0f, 0.45f, 1.0f, 1.0f)
            reflectiveCurveTo(17.55f, 13.0f, 17.0f, 13.0f)
            close()
            }
        }
    }

    val Flight: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Flight") {
            flowlynxPath {
            moveTo(21.0f, 16.0f)
            verticalLineToRelative(-2.0f)
            lineToRelative(-8.0f, -5.0f)
            verticalLineTo(3.5f)
            curveToRelative(0.0f, -0.83f, -0.67f, -1.5f, -1.5f, -1.5f)
            reflectiveCurveTo(10.0f, 2.67f, 10.0f, 3.5f)
            verticalLineTo(9.0f)
            lineToRelative(-8.0f, 5.0f)
            verticalLineToRelative(2.0f)
            lineToRelative(8.0f, -2.5f)
            verticalLineTo(19.0f)
            lineToRelative(-2.0f, 1.5f)
            verticalLineTo(22.0f)
            lineToRelative(3.5f, -1.0f)
            lineToRelative(3.5f, 1.0f)
            verticalLineToRelative(-1.5f)
            lineTo(13.0f, 19.0f)
            verticalLineToRelative(-5.5f)
            lineToRelative(8.0f, 2.5f)
            close()
            }
        }
    }

    val AccountBalanceWallet: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.AccountBalanceWallet") {
            flowlynxPath {
            moveTo(21.0f, 18.0f)
            verticalLineToRelative(1.0f)
            curveToRelative(0.0f, 1.1f, -0.9f, 2.0f, -2.0f, 2.0f)
            horizontalLineTo(5.0f)
            curveToRelative(-1.11f, 0.0f, -2.0f, -0.9f, -2.0f, -2.0f)
            verticalLineTo(5.0f)
            curveToRelative(0.0f, -1.1f, 0.89f, -2.0f, 2.0f, -2.0f)
            horizontalLineToRelative(14.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, 0.9f, 2.0f, 2.0f)
            verticalLineToRelative(1.0f)
            horizontalLineToRelative(-9.0f)
            curveToRelative(-1.11f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(8.0f)
            curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(9.0f)
            close()
            moveTo(12.0f, 16.0f)
            horizontalLineToRelative(10.0f)
            verticalLineTo(8.0f)
            horizontalLineTo(12.0f)
            verticalLineToRelative(8.0f)
            close()
            moveTo(16.0f, 13.5f)
            curveToRelative(-0.83f, 0.0f, -1.5f, -0.67f, -1.5f, -1.5f)
            reflectiveCurveToRelative(0.67f, -1.5f, 1.5f, -1.5f)
            reflectiveCurveToRelative(1.5f, 0.67f, 1.5f, 1.5f)
            reflectiveCurveToRelative(-0.67f, 1.5f, -1.5f, 1.5f)
            close()
            }
        }
    }

    val Movie: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Movie") {
            flowlynxPath {
            moveTo(18.0f, 4.0f)
            lineToRelative(2.0f, 4.0f)
            horizontalLineToRelative(-3.0f)
            lineToRelative(-2.0f, -4.0f)
            horizontalLineToRelative(-2.0f)
            lineToRelative(2.0f, 4.0f)
            horizontalLineToRelative(-3.0f)
            lineToRelative(-2.0f, -4.0f)
            horizontalLineTo(8.0f)
            lineToRelative(2.0f, 4.0f)
            horizontalLineTo(7.0f)
            lineTo(5.0f, 4.0f)
            horizontalLineTo(4.0f)
            curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
            lineTo(2.0f, 18.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(4.0f)
            horizontalLineToRelative(-4.0f)
            close()
            }
        }
    }

    val Notifications: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Notifications") {
            flowlynxPath {
            moveTo(12.0f, 22.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            horizontalLineToRelative(-4.0f)
            curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
            close()
            moveTo(18.0f, 16.0f)
            verticalLineToRelative(-5.0f)
            curveToRelative(0.0f, -3.07f, -1.64f, -5.64f, -4.5f, -6.32f)
            verticalLineTo(4.0f)
            curveToRelative(0.0f, -0.83f, -0.67f, -1.5f, -1.5f, -1.5f)
            reflectiveCurveToRelative(-1.5f, 0.67f, -1.5f, 1.5f)
            verticalLineToRelative(0.68f)
            curveTo(7.63f, 5.36f, 6.0f, 7.92f, 6.0f, 11.0f)
            verticalLineToRelative(5.0f)
            lineToRelative(-1.29f, 1.29f)
            curveToRelative(-0.63f, 0.63f, -0.19f, 1.71f, 0.7f, 1.71f)
            horizontalLineToRelative(13.17f)
            curveToRelative(0.89f, 0.0f, 1.34f, -1.08f, 0.71f, -1.71f)
            lineTo(18.0f, 16.0f)
            close()
            }
        }
    }

    val Share: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Share") {
            flowlynxPath {
            moveTo(18.0f, 16.08f)
            curveToRelative(-0.76f, 0.0f, -1.44f, 0.3f, -1.96f, 0.77f)
            lineTo(8.91f, 12.7f)
            curveToRelative(0.05f, -0.23f, 0.09f, -0.46f, 0.09f, -0.7f)
            reflectiveCurveToRelative(-0.04f, -0.47f, -0.09f, -0.7f)
            lineToRelative(7.05f, -4.11f)
            curveToRelative(0.54f, 0.5f, 1.25f, 0.81f, 2.04f, 0.81f)
            curveToRelative(1.66f, 0.0f, 3.0f, -1.34f, 3.0f, -3.0f)
            reflectiveCurveToRelative(-1.34f, -3.0f, -3.0f, -3.0f)
            reflectiveCurveToRelative(-3.0f, 1.34f, -3.0f, 3.0f)
            curveToRelative(0.0f, 0.24f, 0.04f, 0.47f, 0.09f, 0.7f)
            lineTo(8.04f, 9.81f)
            curveTo(7.5f, 9.31f, 6.79f, 9.0f, 6.0f, 9.0f)
            curveToRelative(-1.66f, 0.0f, -3.0f, 1.34f, -3.0f, 3.0f)
            reflectiveCurveToRelative(1.34f, 3.0f, 3.0f, 3.0f)
            curveToRelative(0.79f, 0.0f, 1.5f, -0.31f, 2.04f, -0.81f)
            lineToRelative(7.12f, 4.16f)
            curveToRelative(-0.05f, 0.21f, -0.08f, 0.43f, -0.08f, 0.65f)
            curveToRelative(0.0f, 1.61f, 1.31f, 2.92f, 2.92f, 2.92f)
            reflectiveCurveToRelative(2.92f, -1.31f, 2.92f, -2.92f)
            reflectiveCurveToRelative(-1.31f, -2.92f, -2.92f, -2.92f)
            close()
            }
        }
    }

    val Description: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Description") {
            flowlynxPath {
            moveTo(14.0f, 2.0f)
            horizontalLineTo(6.0f)
            curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
            lineTo(4.0f, 20.0f)
            curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 1.99f, 2.0f)
            horizontalLineTo(18.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(8.0f)
            lineToRelative(-6.0f, -6.0f)
            close()
            moveTo(15.0f, 18.0f)
            horizontalLineTo(9.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(6.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
            close()
            moveTo(15.0f, 14.0f)
            horizontalLineTo(9.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            reflectiveCurveToRelative(0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(6.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            reflectiveCurveToRelative(-0.45f, 1.0f, -1.0f, 1.0f)
            close()
            moveTo(13.0f, 9.0f)
            verticalLineTo(3.5f)
            lineTo(18.5f, 9.0f)
            horizontalLineTo(13.0f)
            close()
            }
        }
    }

    val Image: ImageVector by lazy {
        flowlynxIcon(name = "Rounded.Image") {
            flowlynxPath {
            moveTo(21.0f, 19.0f)
            verticalLineTo(5.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            horizontalLineTo(5.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(14.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(14.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            close()
            moveTo(8.9f, 13.98f)
            lineToRelative(2.1f, 2.53f)
            lineToRelative(3.1f, -3.99f)
            curveToRelative(0.2f, -0.26f, 0.6f, -0.26f, 0.8f, 0.01f)
            lineToRelative(3.51f, 4.68f)
            curveToRelative(0.25f, 0.33f, 0.01f, 0.8f, -0.4f, 0.8f)
            horizontalLineTo(6.02f)
            curveToRelative(-0.42f, 0.0f, -0.65f, -0.48f, -0.39f, -0.81f)
            lineTo(8.12f, 14.0f)
            curveToRelative(0.19f, -0.26f, 0.57f, -0.27f, 0.78f, -0.02f)
            close()
            }
        }
    }

}
