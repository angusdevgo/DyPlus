package com.angus.dylite.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Apple Liquid Glass card/pill surface following the /ui Bloom Grass x Apple Glass spec:
 * 145-degree subtle translucent gradient + delicate specular rim border (top-left bright -> morandi tint).
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    elevated: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = LocalBloomTokens.current
    val shape: Shape = RoundedCornerShape(cornerRadius)
    val baseColor = if (elevated) tokens.bgLayer2 else tokens.bgLayer1
    val fillBrush = Brush.linearGradient(
        colors = listOf(
            baseColor.copy(alpha = if (tokens.isDark) 0.90f else 0.94f),
            baseColor.copy(alpha = if (tokens.isDark) 0.80f else 0.88f),
        )
    )
    val rimBrush = Brush.linearGradient(
        colors = listOf(tokens.glassBorderTop, tokens.glassBorderBottom)
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(fillBrush, shape)
            .border(width = 0.8.dp, brush = rimBrush, shape = shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

/**
 * Compact dark Apple Glass pill for video overlays (always readable over arbitrary video frames).
 */
@Composable
fun VideoGlassPill(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val bgBrush = if (selected) {
        Brush.linearGradient(
            listOf(Color(0xFF7AD6AE).copy(alpha = 0.28f), Color(0xFF80C4A6).copy(alpha = 0.18f))
        )
    } else {
        Brush.linearGradient(
            listOf(Color(0xFF141816).copy(alpha = 0.72f), Color(0xFF101312).copy(alpha = 0.58f))
        )
    }
    val rimBrush = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = if (selected) 0.28f else 0.16f),
            Color(0xFF80C4A6).copy(alpha = if (selected) 0.34f else 0.14f),
        )
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush, shape)
            .border(width = 0.75.dp, brush = rimBrush, shape = shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}
