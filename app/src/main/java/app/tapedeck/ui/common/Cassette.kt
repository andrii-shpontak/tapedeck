package app.tapedeck.ui.common

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tapedeck.R

private val CASE = Color(0xFFF2E6D0)
private val LABEL = Color(0xFFE8743B)
private val INK = Color(0xFF1E2A38)
private val FOOT = Color(0xFFD6C6A8)

// Same artwork as docs/logo.svg, cropped to the cassette: view box 24,33 to 84,75.
private const val VIEW_X = 24f
private const val VIEW_Y = 33f
private const val VIEW_WIDTH = 60f
private const val VIEW_HEIGHT = 42f
private const val REEL_Y = 50f
private val REEL_CENTERS = listOf(44.5f, 63.5f)

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()

private val CASE_PATH = path("M29,34 h50 a4,4 0 0 1 4,4 v32 a4,4 0 0 1 -4,4 h-50 a4,4 0 0 1 -4,-4 v-32 a4,4 0 0 1 4,-4 z")
private val LABEL_PATH = path("M32,38 h44 a2,2 0 0 1 2,2 v18 a2,2 0 0 1 -2,2 h-44 a2,2 0 0 1 -2,-2 v-18 a2,2 0 0 1 2,-2 z")
private val STRIPE_PATH = path("M32,41 h44 v1.6 h-44 z")
private val WINDOW_PATH = path("M42,44 h24 a5,5 0 0 1 5,5 v2 a5,5 0 0 1 -5,5 h-24 a5,5 0 0 1 -5,-5 v-2 a5,5 0 0 1 5,-5 z")
private val FOOT_PATH = path("M36,74 L40,65 H68 L72,74 Z")

@Composable
fun animationsEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }
}

@Composable
fun CassetteIcon(modifier: Modifier = Modifier) {
    val angle = if (animationsEnabled()) {
        rememberInfiniteTransition(label = "cassette").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 1400, easing = LinearEasing), RepeatMode.Restart),
            label = "reel",
        ).value
    } else {
        0f
    }
    val description = stringResource(R.string.status_running)
    Box(
        modifier = modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(INK)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(36.dp, 36.dp * VIEW_HEIGHT / VIEW_WIDTH)) {
            val scale = size.width / VIEW_WIDTH
            withTransform({
                scale(scale, scale, pivot = Offset.Zero)
                translate(-VIEW_X, -VIEW_Y)
            }) {
                drawPath(CASE_PATH, CASE)
                drawPath(LABEL_PATH, LABEL)
                drawPath(STRIPE_PATH, CASE)
                drawPath(WINDOW_PATH, INK)
                drawPath(FOOT_PATH, FOOT)
                for (cx in REEL_CENTERS) drawReel(cx, angle)
            }
        }
    }
}

private fun DrawScope.drawReel(cx: Float, angle: Float) {
    withTransform({ rotate(angle, pivot = Offset(cx, REEL_Y)) }) {
        drawCircle(CASE, radius = 4.8f, center = Offset(cx, REEL_Y))
        drawCircle(INK, radius = 1.6f, center = Offset(cx, REEL_Y))
        val spokes = Path().apply {
            moveTo(cx, 47.4f)
            relativeLineTo(0f, -1.6f)
            moveTo(cx + 2.25f, 51.3f)
            relativeLineTo(1.4f, 0.8f)
            moveTo(cx - 2.25f, 51.3f)
            relativeLineTo(-1.4f, 0.8f)
        }
        drawPath(spokes, INK, style = Stroke(width = 1.1f, cap = StrokeCap.Round))
    }
}
