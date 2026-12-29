package com.angus.dylite.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Standard Material Design 3 (MD3) Motion tokens & transition specs.
 */
object Md3Motion {
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val Emphasized = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    fun sharedAxisX(forward: Boolean): ContentTransform {
        val enterOffset: (Int) -> Int = { if (forward) (it * 0.18f).toInt() else -(it * 0.18f).toInt() }
        val exitOffset: (Int) -> Int = { if (forward) -(it * 0.12f).toInt() else (it * 0.12f).toInt() }
        val enter = slideInHorizontally(
            animationSpec = tween(durationMillis = 300, easing = EmphasizedDecelerate),
            initialOffsetX = enterOffset,
        ) + fadeIn(
            animationSpec = tween(durationMillis = 220, delayMillis = 45, easing = EmphasizedDecelerate),
        )
        val exit = slideOutHorizontally(
            animationSpec = tween(durationMillis = 180, easing = EmphasizedAccelerate),
            targetOffsetX = exitOffset,
        ) + fadeOut(
            animationSpec = tween(durationMillis = 120, easing = EmphasizedAccelerate),
        )
        return enter togetherWith exit
    }

    fun fadeThroughEnter(): EnterTransition =
        fadeIn(animationSpec = tween(durationMillis = 240, easing = EmphasizedDecelerate)) +
            scaleIn(
                initialScale = 0.96f,
                animationSpec = tween(durationMillis = 260, easing = EmphasizedDecelerate),
            )

    fun fadeThroughExit(): ExitTransition =
        fadeOut(animationSpec = tween(durationMillis = 140, easing = EmphasizedAccelerate))

    fun sheetSlideEnter(): EnterTransition =
        slideInHorizontally(
            animationSpec = tween(durationMillis = 280, easing = EmphasizedDecelerate),
            initialOffsetX = { (it * 0.14f).toInt() },
        ) + fadeIn(animationSpec = tween(durationMillis = 200, easing = EmphasizedDecelerate))

    fun sheetSlideExit(): ExitTransition =
        slideOutHorizontally(
            animationSpec = tween(durationMillis = 160, easing = EmphasizedAccelerate),
            targetOffsetX = { (it * 0.10f).toInt() },
        ) + fadeOut(animationSpec = tween(durationMillis = 130, easing = EmphasizedAccelerate))
}

/**
 * Material 3 Expressive smooth scalloped-cookie / wavy-circle shape.
 * Reused by both the rotating scalloped loading indicator and the author profile avatar.
 */
class ScallopedCookieShape(
    private val lobes: Int = 10,
    private val amplitudeFraction: Float = 0.068f,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = buildScallopedPath(
            cx = size.width / 2f,
            cy = size.height / 2f,
            baseRadius = minOf(size.width, size.height) * 0.5f / (1f + amplitudeFraction),
            lobes = lobes,
            amplitudeFraction = amplitudeFraction,
        )
        return Outline.Generic(path)
    }
}

private fun buildScallopedPath(
    cx: Float,
    cy: Float,
    baseRadius: Float,
    lobes: Int,
    amplitudeFraction: Float,
): Path {
    val steps = lobes * 14
    val path = Path()
    for (i in 0 until steps) {
        val angle = (2.0 * PI * i / steps).toFloat()
        val r = baseRadius * (1f + amplitudeFraction * cos(lobes * angle))
        val x = cx + r * cos(angle)
        val y = cy + r * sin(angle)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/**
 * Material 3 Expressive dark-circle + rotating white scalloped-cookie loading indicator.
 */
@Composable
fun DyDotLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    primaryColor: Color = Color.White,
    secondaryColor: Color = Color(0xDC141414),
) {
    val transition = rememberInfiniteTransition(label = "dyScallopedLoader")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scallopedAngle",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "scallopedPulse",
    )

    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val outerR = minOf(this.size.width, this.size.height) * 0.5f

        // Dark circular backdrop
        drawCircle(
            color = secondaryColor,
            radius = outerR,
            center = Offset(cx, cy),
        )

        // Rotating white scalloped cookie core
        val coreR = outerR * 0.62f * pulse
        val path = buildScallopedPath(
            cx = cx,
            cy = cy,
            baseRadius = coreR,
            lobes = 10,
            amplitudeFraction = 0.072f,
        )
        rotate(degrees = angle, pivot = Offset(cx, cy)) {
            drawPath(path = path, color = primaryColor)
        }
    }
}

/**
 * Subtle 2dp expanding-shimmer buffering bar along the bottom edge (MyDV/Douyin style).
 * Never obstructs the center video frame and only animates while buffering.
 */
@Composable
fun VideoBufferingBar(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    val transition = rememberInfiniteTransition(label = "videoBuffering")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "bufferingProgress",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp),
    ) {
        val halfWidth = (size.width * 0.5f) * (0.12f + 0.88f * progress)
        val alpha = (1f - progress).coerceIn(0.12f, 0.92f)
        val cx = size.width / 2f
        val left = (cx - halfWidth).coerceAtLeast(0f)
        val width = (halfWidth * 2f).coerceAtMost(size.width)
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    color.copy(alpha = 0f),
                    color.copy(alpha = alpha),
                    color.copy(alpha = 0f),
                ),
                startX = left,
                endX = left + width,
            ),
            topLeft = Offset(left, 0f),
            size = Size(width, size.height),
            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
        )
    }
}
