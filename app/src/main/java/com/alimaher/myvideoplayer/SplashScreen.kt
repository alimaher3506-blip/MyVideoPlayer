package com.alimaher.myvideoplayer

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Beat where the compose splash matches the system splash window exactly. */
private const val BRAND_HOLD_MS = 220L

/** Length of the orange to active theme crossfade, inside the 550-700ms brand window. */
private const val THEME_BLEND_MS = 620

private const val MARK_START_SCALE = 0.96f

/** Material standard cubic-bezier(0.4, 0.0, 0.2, 1.0), the same curve used for theme motion. */
private val SplashEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

/**
 * Deep amber that the launch window and the first compose frame share, so the app never shows a
 * black frame between the system splash and the brand gradient.
 */
internal val NovaSplashBaseColor = Color(0xFF3A1600)

/**
 * The single brand gradient. The launch window background is composed from these same stops, so
 * the system splash, the window and the first compose frame are one continuous colour.
 */
internal val NovaBrandSplashGradient = listOf(
    Color(0xFFFF8C00),
    Color(0xFFE65C00),
    Color(0xFFB83D00),
)

/**
 * Launch splash: holds the brand gradient for [BRAND_HOLD_MS] so it continues the launch window
 * without a seam, then crossfades over [THEME_BLEND_MS] into the gradient of the theme the user
 * currently has active.
 */
@Composable
fun SplashScreen(
    themeGradient: List<Color>,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val themeBrush = remember(themeGradient) {
        Brush.verticalGradient(
            colors = if (themeGradient.size >= 2) themeGradient else NovaBrandSplashGradient,
        )
    }
    var showActiveTheme by remember { mutableStateOf(false) }
    var showBrand by remember { mutableStateOf(false) }

    val brand by animateFloatAsState(
        targetValue = if (showBrand) 1f else 0f,
        animationSpec = tween(durationMillis = BRAND_HOLD_MS.toInt(), easing = SplashEasing),
        label = "splashBrandReveal",
    )
    val blend by animateFloatAsState(
        targetValue = if (showActiveTheme) 1f else 0f,
        animationSpec = tween(durationMillis = THEME_BLEND_MS, easing = SplashEasing),
        label = "splashThemeBlend",
    )

    LaunchedEffect(Unit) {
        showBrand = true
        delay(BRAND_HOLD_MS)
        showActiveTheme = true
        delay(THEME_BLEND_MS.toLong())
        onFinished()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NovaSplashBaseColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = brand }
                .background(Brush.verticalGradient(colors = NovaBrandSplashGradient)),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = blend }
                .background(themeBrush),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp)
                .graphicsLayer {
                    val markScale = MARK_START_SCALE + (1f - MARK_START_SCALE) * blend
                    scaleX = markScale
                    scaleY = markScale
                },
        ) {
            // The launcher layer carries the adaptive-icon safe-zone padding; a clipped window
            // trims that padding so the mark optically centres against the wordmark.
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clipToBounds(),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.requiredSize(176.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.app_name),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.graphicsLayer { alpha = blend },
            )
        }
    }
}
