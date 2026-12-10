package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.PlusJakartaSansFamily

@Composable
fun CreatorSignatureFooter(
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val signatureDesc = stringResource(R.string.cd_creator_signature)

    val pillColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerLowest
    } else {
        Color(0xFFFFFFFF)
    }
    val pillBorderColor = if (isDark) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        Color(0xFFEAE6DE)
    }
    val mutedSlate = if (isDark) Color(0xFFAAB4C6) else Color(0xFF56657A)
    val adiColor = if (isDark) Color(0xFFF3F6FC) else Color(0xFF0E1726)
    val devGold = if (isDark) Color(0xFFFACC15) else Color(0xFFE8A900)
    val dotGold = Color(0xFFF9B814)
    val tilakRed = Color(0xFFE51919)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = signatureDesc
            }
            .testTag("creator_signature_footer"),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = pillColor,
            shadowElevation = if (isDark) 2.dp else 4.dp,
            border = BorderStroke(1.dp, pillBorderColor),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
            ) {
                // Glowing golden status dot
                Canvas(
                    modifier = Modifier.size(16.dp),
                ) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                dotGold.copy(alpha = 0.42f),
                                dotGold.copy(alpha = 0.0f),
                            ),
                            center = center,
                            radius = size.minDimension * 0.56f,
                        ),
                        radius = size.minDimension * 0.56f,
                        center = center,
                    )
                    drawCircle(
                        color = dotGold,
                        radius = size.minDimension * 0.27f,
                        center = center,
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Text(
                    text = "CREATED BY",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.5.sp,
                    letterSpacing = 1.4.sp,
                    color = mutedSlate,
                )

                Spacer(modifier = Modifier.width(8.dp))

                // Stylized "AdiDevloper" brand mark with glowing red tilak on the 'i'
                Row(
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = "Ad",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.5.sp,
                        letterSpacing = (-0.3).sp,
                        color = adiColor,
                    )

                    Box(
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        // Dotless 'i' stem so the red tilak replaces the dot cleanly
                        Text(
                            text = "\u0131",
                            fontFamily = PlusJakartaSansFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.5.sp,
                            letterSpacing = (-0.2).sp,
                            color = adiColor,
                        )
                        // Glowing red tilak (teardrop + small dot) above the stem
                        Canvas(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .offset(y = (-4.5).dp)
                                .size(width = 11.dp, height = 12.dp),
                        ) {
                            val cx = size.width / 2f
                            val cy = size.height * 0.44f

                            // Soft red aura glow
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        tilakRed.copy(alpha = 0.38f),
                                        tilakRed.copy(alpha = 0.0f),
                                    ),
                                    center = Offset(cx, cy),
                                    radius = size.maxDimension * 0.62f,
                                ),
                                radius = size.maxDimension * 0.62f,
                                center = Offset(cx, cy),
                            )

                            // Upper teardrop tilak stroke
                            val tilakPath = Path().apply {
                                moveTo(cx, size.height * 0.08f)
                                cubicTo(
                                    cx + size.width * 0.24f,
                                    size.height * 0.26f,
                                    cx + size.width * 0.20f,
                                    size.height * 0.62f,
                                    cx,
                                    size.height * 0.68f,
                                )
                                cubicTo(
                                    cx - size.width * 0.20f,
                                    size.height * 0.62f,
                                    cx - size.width * 0.24f,
                                    size.height * 0.26f,
                                    cx,
                                    size.height * 0.08f,
                                )
                                close()
                            }
                            drawPath(path = tilakPath, color = tilakRed)

                            // Small crimson dot just beneath the teardrop
                            drawCircle(
                                color = tilakRed,
                                radius = size.width * 0.105f,
                                center = Offset(cx, size.height * 0.80f),
                            )
                        }
                    }

                    Text(
                        text = "Dev",
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.5.sp,
                        letterSpacing = (-0.2).sp,
                        color = devGold,
                    )

                    Text(
                        text = "loper",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.5.sp,
                        letterSpacing = 0.1.sp,
                        color = mutedSlate,
                        modifier = Modifier.padding(bottom = 0.5.dp),
                    )
                }
            }
        }
    }
}
