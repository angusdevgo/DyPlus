package com.angus.dylite.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.angus.dylite.R
import com.angus.dylite.ui.theme.Md3Motion
import kotlinx.coroutines.delay

private val AgreementAccent = Color(0xFF7AD6AE)
private val AgreementBgTop = Color(0xFF0B0E0D)
private val AgreementCardBg = Color(0xFF17191B)

private val AGREEMENT_CLAUSES = listOf(
    "本应用仅供个人学习和研究使用，请勿用于商业用途。",
    "本应用所有内容均来自互联网，本应用不提供任何内容存储服务。",
    "使用本应用即表示您同意遵守相关法律法规，不得利用本应用从事违法活动。",
    "本应用不承担因使用本应用而产生的任何法律责任。",
    "本应用保留随时修改本协议的权利，修改后的协议将在应用内公布。",
)

@Composable
fun UserAgreementScreen(
    onAgree: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    var entered by remember { mutableStateOf(false) }
    var cardEntered by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        entered = true
        delay(110L)
        cardEntered = true
    }

    val heroAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "heroAlpha",
    )
    val heroScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.86f,
        animationSpec = tween(durationMillis = 460, easing = Md3Motion.Emphasized),
        label = "heroScale",
    )

    val infinite = rememberInfiniteTransition(label = "agreementFloat")
    val iconFloatY by infinite.animateFloat(
        initialValue = -3.5f,
        targetValue = 3.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "iconFloatY",
    )
    val haloScale by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "haloScale",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AgreementBgTop),
    ) {
        // Subtle radial ambient glow behind hero icon
        Canvas(modifier = Modifier.fillMaxSize()) {
            val glowCenter = Offset(size.width * 0.5f, size.height * 0.22f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        AgreementAccent.copy(alpha = 0.16f),
                        AgreementAccent.copy(alpha = 0.04f),
                        Color.Transparent,
                    ),
                    center = glowCenter,
                    radius = size.width * 0.72f,
                ),
                center = glowCenter,
                radius = size.width * 0.72f,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Upper Hero Area
            Column(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = heroAlpha
                        scaleX = heroScale
                        scaleY = heroScale
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    // Breathing translucent halo ring
                    Box(
                        modifier = Modifier
                            .size(116.dp)
                            .graphicsLayer {
                                scaleX = haloScale
                                scaleY = haloScale
                            }
                            .clip(RoundedCornerShape(32.dp))
                            .background(AgreementAccent.copy(alpha = 0.11f))
                            .border(1.dp, AgreementAccent.copy(alpha = 0.18f), RoundedCornerShape(32.dp)),
                    )
                    // Floating app icon
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = "DyPlus",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(86.dp)
                            .graphicsLayer { translationY = iconFloatY }
                            .clip(RoundedCornerShape(24.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp)),
                    )
                }

                Spacer(Modifier.height(18.dp))
                Text(
                    text = "欢迎使用",
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.62f),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "DyPlus",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    letterSpacing = 0.8.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "短视频、精选与搜索",
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.52f),
                )
            }

            // Bottom Elevated Agreement Sheet Card
            AnimatedVisibility(
                visible = cardEntered,
                enter = slideInVertically(
                    initialOffsetY = { it / 2 },
                    animationSpec = tween(durationMillis = 380, easing = Md3Motion.Emphasized),
                ) + fadeIn(tween(durationMillis = 300)),
                exit = slideOutVertically(
                    targetOffsetY = { it / 2 },
                    animationSpec = tween(durationMillis = 240),
                ) + fadeOut(tween(durationMillis = 200)),
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxWidth(),
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = AgreementCardBg,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                    ) {
                        // Header row: tinted shield icon + title
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(AgreementAccent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = AgreementAccent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Text(
                                text = "用户许可协议",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        // Scrollable clauses container with slim right-edge scrollbar
                        val scrollState = rememberScrollState()
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(scrollState)
                                    .padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "欢迎使用 DyPlus！\n在使用本应用之前，请仔细阅读以下协议：",
                                    style = MaterialTheme.typography.bodySmall,
                                    lineHeight = 20.sp,
                                    color = Color.White.copy(alpha = 0.66f),
                                )
                                AGREEMENT_CLAUSES.forEachIndexed { idx, clause ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.09f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "${idx + 1}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = AgreementAccent,
                                            )
                                        }
                                        Text(
                                            text = clause,
                                            style = MaterialTheme.typography.bodyMedium,
                                            lineHeight = 21.sp,
                                            color = Color.White.copy(alpha = 0.88f),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "点击“同意并继续”即表示您已阅读并同意以上所有协议。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.48f),
                                )
                                Spacer(Modifier.height(6.dp))
                            }

                            // Slim scrollbar indicator on the right edge when content is scrollable
                            if (scrollState.maxValue > 0) {
                                Canvas(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .fillMaxHeight()
                                        .width(3.dp),
                                ) {
                                    val totalRange = scrollState.maxValue.toFloat() + size.height
                                    val thumbH = (size.height * (size.height / totalRange)).coerceIn(36f, size.height * 0.6f)
                                    val fraction = scrollState.value.toFloat() / scrollState.maxValue.toFloat()
                                    val thumbY = fraction * (size.height - thumbH)
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.08f),
                                        cornerRadius = CornerRadius(4f, 4f),
                                    )
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.36f),
                                        topLeft = Offset(0f, thumbY),
                                        size = Size(size.width, thumbH),
                                        cornerRadius = CornerRadius(4f, 4f),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        // Primary CTA button: 同意并继续
                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAgree()
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AgreementAccent,
                                contentColor = Color(0xFF0E1A15),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                        ) {
                            Text(
                                text = "同意并继续",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        // Secondary decline button: 不同意，退出
                        TextButton(
                            onClick = onDecline,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "不同意，退出",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.56f),
                            )
                        }
                    }
                }
            }
        }
    }
}
