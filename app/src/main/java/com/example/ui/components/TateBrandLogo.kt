package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.appString
import com.example.ui.theme.TateCrimsonLight

/**
 * Custom TATE brand logo combining:
 * 1. A public transport minibus silhouette (upper/left transit body)
 * 2. A wallet / payment card emblem (integrated lower-right badge)
 * 3. A technology transaction-tracking pulse & nodes (signal waves & tracking path)
 */
@Composable
fun TateLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    accentColor: Color = MaterialTheme.colorScheme.secondary,
    crimsonAccent: Color = TateCrimsonLight,
    surfaceColor: Color = MaterialTheme.colorScheme.surface,
) {
    Canvas(
        modifier = modifier
            .size(size)
            .testTag("tate_brand_logo"),
    ) {
        val w = this.size.width
        val h = this.size.height

        // Outer rounded shield / engine frame
        drawRoundRect(
            color = primaryColor,
            topLeft = Offset(0f, 0f),
            size = Size(w, h),
            cornerRadius = CornerRadius(w * 0.24f, w * 0.24f),
        )

        // Subtle technology circuit tracking path across top-right
        val circuitStroke = Stroke(width = w * 0.032f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val trackPath = Path().apply {
            moveTo(w * 0.14f, h * 0.22f)
            lineTo(w * 0.30f, h * 0.22f)
            lineTo(w * 0.38f, h * 0.14f)
            lineTo(w * 0.72f, h * 0.14f)
        }
        drawPath(
            path = trackPath,
            color = Color.White.copy(alpha = 0.28f),
            style = circuitStroke,
        )
        drawCircle(
            color = crimsonAccent,
            radius = w * 0.045f,
            center = Offset(w * 0.75f, h * 0.14f),
        )

        // Public transport vehicle (minibus front silhouette)
        val busLeft = w * 0.18f
        val busTop = h * 0.25f
        val busW = w * 0.48f
        val busH = h * 0.44f
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(busLeft, busTop),
            size = Size(busW, busH),
            cornerRadius = CornerRadius(w * 0.09f, w * 0.09f),
        )
        // Minibus windshield
        drawRoundRect(
            color = primaryColor,
            topLeft = Offset(busLeft + busW * 0.13f, busTop + busH * 0.16f),
            size = Size(busW * 0.74f, busH * 0.36f),
            cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
        )
        // Headlights
        drawCircle(
            color = accentColor,
            radius = w * 0.038f,
            center = Offset(busLeft + busW * 0.22f, busTop + busH * 0.76f),
        )
        drawCircle(
            color = accentColor,
            radius = w * 0.038f,
            center = Offset(busLeft + busW * 0.78f, busTop + busH * 0.76f),
        )
        // Bus wheels
        drawRoundRect(
            color = Color.White.copy(alpha = 0.9f),
            topLeft = Offset(busLeft + busW * 0.10f, busTop + busH - w * 0.01f),
            size = Size(busW * 0.18f, h * 0.07f),
            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.9f),
            topLeft = Offset(busLeft + busW * 0.72f, busTop + busH - w * 0.01f),
            size = Size(busW * 0.18f, h * 0.07f),
            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
        )

        // Wallet / Payment card symbol overlapping bottom-right
        val walletLeft = w * 0.46f
        val walletTop = h * 0.50f
        val walletW = w * 0.40f
        val walletH = h * 0.30f
        drawRoundRect(
            color = primaryColor,
            topLeft = Offset(walletLeft - w * 0.025f, walletTop - w * 0.025f),
            size = Size(walletW + w * 0.05f, walletH + w * 0.05f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
        )
        drawRoundRect(
            color = accentColor,
            topLeft = Offset(walletLeft, walletTop),
            size = Size(walletW, walletH),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
        )
        // Wallet clasp & card slot
        drawRoundRect(
            color = surfaceColor,
            topLeft = Offset(walletLeft + walletW * 0.58f, walletTop + walletH * 0.32f),
            size = Size(walletW * 0.42f, walletH * 0.36f),
            cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
        )
        drawCircle(
            color = crimsonAccent,
            radius = w * 0.028f,
            center = Offset(walletLeft + walletW * 0.72f, walletTop + walletH * 0.50f),
        )

        // Transaction-tracking pulse line below
        val pulsePath = Path().apply {
            moveTo(w * 0.16f, h * 0.85f)
            lineTo(w * 0.34f, h * 0.85f)
            lineTo(w * 0.40f, h * 0.79f)
            lineTo(w * 0.46f, h * 0.89f)
            lineTo(w * 0.52f, h * 0.85f)
            lineTo(w * 0.84f, h * 0.85f)
        }
        drawPath(
            path = pulsePath,
            color = Color.White,
            style = Stroke(width = w * 0.03f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun TateBrandHeader(
    modifier: Modifier = Modifier,
    logoSize: Dp = 84.dp,
    centered: Boolean = true,
) {
    if (centered) {
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TateLogoMark(size = logoSize)
            Spacer(Modifier.height(2.dp))
            Text(
                text = appString(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = appString(R.string.app_subtitle_english_primary),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
        }
    } else {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TateLogoMark(size = logoSize)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = appString(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = appString(R.string.app_subtitle_english_primary),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
