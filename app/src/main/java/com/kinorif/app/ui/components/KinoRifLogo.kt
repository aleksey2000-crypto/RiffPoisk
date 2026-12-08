package com.kinorif.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinorif.app.ui.theme.KinoColors

@Composable
fun KinoRifLogo(
    iconSize: Dp = 44.dp,
    showSubtitle: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Canvas(modifier = Modifier.size(iconSize)) {
            val w = size.width
            val h = size.height
            val accentGradient = Brush.linearGradient(
                colors = listOf(KinoColors.Accent, KinoColors.AccentSecondary),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )

            // Subtle outer search ring
            drawCircle(
                brush = accentGradient,
                radius = w * 0.44f,
                center = Offset(w * 0.50f, h * 0.50f),
                alpha = 0.45f,
                style = Stroke(width = w * 0.035f)
            )

            // Upper curved wing of R (matching user's uploaded logo)
            val upperWing = Path().apply {
                moveTo(w * 0.24f, h * 0.30f)
                lineTo(w * 0.55f, h * 0.30f)
                cubicTo(
                    w * 0.72f, h * 0.30f,
                    w * 0.80f, h * 0.38f,
                    w * 0.79f, h * 0.49f
                )
                cubicTo(
                    w * 0.78f, h * 0.57f,
                    w * 0.72f, h * 0.62f,
                    w * 0.64f, h * 0.64f
                )
                cubicTo(
                    w * 0.70f, h * 0.58f,
                    w * 0.70f, h * 0.50f,
                    w * 0.62f, h * 0.46f
                )
                cubicTo(
                    w * 0.54f, h * 0.42f,
                    w * 0.40f, h * 0.41f,
                    w * 0.24f, h * 0.30f
                )
                close()
            }
            drawPath(path = upperWing, color = Color.White)

            // Lower curved leg of R
            val lowerLeg = Path().apply {
                moveTo(w * 0.34f, h * 0.56f)
                cubicTo(
                    w * 0.42f, h * 0.50f,
                    w * 0.52f, h * 0.53f,
                    w * 0.60f, h * 0.61f
                )
                lineTo(w * 0.76f, h * 0.76f)
                lineTo(w * 0.60f, h * 0.76f)
                lineTo(w * 0.48f, h * 0.64f)
                cubicTo(
                    w * 0.42f, h * 0.60f,
                    w * 0.38f, h * 0.59f,
                    w * 0.34f, h * 0.56f
                )
                close()
            }
            drawPath(path = lowerLeg, color = Color.White)

            // RiffPoisk search accent handle
            drawLine(
                brush = accentGradient,
                start = Offset(w * 0.74f, h * 0.77f),
                end = Offset(w * 0.89f, h * 0.90f),
                strokeWidth = w * 0.06f,
                cap = StrokeCap.Round
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Riff",
                    color = KinoColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp
                )
                Text(
                    text = "Poisk",
                    color = KinoColors.Accent,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp
                )
            }
            if (showSubtitle) {
                Text(
                    text = "УМНЫЙ ПОИСК И ОФЛАЙН-КИНОТЕАТР",
                    color = KinoColors.TextSecondary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp
                )
            }
        }
    }
}
