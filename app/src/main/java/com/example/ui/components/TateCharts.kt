package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.ReportBucketSummary
import com.example.ui.appString
import kotlin.math.max

@Composable
fun IncomeComparisonChart(
    buckets: List<ReportBucketSummary>,
    modifier: Modifier = Modifier,
) {
    // Show chronological progression (left = oldest, right = newest), up to 10 buckets
    val chartData = remember(buckets) {
        buckets.take(10).reversed()
    }
    var selectedIdx by remember(chartData) {
        mutableIntStateOf((chartData.size - 1).coerceAtLeast(0))
    }

    val telebirrColor = MaterialTheme.colorScheme.tertiary
    val cashColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val selectedBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    val currency = appString(R.string.currency_etb)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("income_comparison_chart"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = appString(R.string.chart_income_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                )
            }

            // Legend
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendItem(
                    color = telebirrColor,
                    label = appString(R.string.badge_telebirr),
                )
                LegendItem(
                    color = cashColor,
                    label = appString(R.string.badge_cash),
                )
            }

            if (chartData.isEmpty() || chartData.all { it.totalAmountEtb <= 0.0 }) {
                Text(
                    text = appString(R.string.chart_empty_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                val maxVal = remember(chartData) {
                    max(1.0, chartData.maxOf { max(it.telebirrAmountEtb, it.cashAmountEtb) })
                }

                val selectedBucket = chartData.getOrNull(selectedIdx)
                if (selectedBucket != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = selectedBucket.title,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${appString(R.string.badge_telebirr)}: ${EthiopicCalendarConverter.formatEtb(selectedBucket.telebirrAmountEtb)} $currency  •  ${appString(R.string.badge_cash)}: ${EthiopicCalendarConverter.formatEtb(selectedBucket.cashAmountEtb)} $currency",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                val columnWidthDp = 56.dp
                val needsScroll = chartData.size > 5

                Row(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .width(46.dp)
                            .height(160.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = EthiopicCalendarConverter.formatEtb(maxVal),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Text(
                            text = EthiopicCalendarConverter.formatEtb(maxVal / 2.0),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Text(
                            text = "0",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    val chartModifier = if (needsScroll) {
                        Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                    } else {
                        Modifier.weight(1f)
                    }

                    Column(modifier = chartModifier) {
                        val canvasWidthModifier = if (needsScroll) {
                            Modifier.width(columnWidthDp * chartData.size)
                        } else {
                            Modifier.fillMaxWidth()
                        }

                        Canvas(
                            modifier = canvasWidthModifier.height(160.dp),
                        ) {
                            val topPad = 8.dp.toPx()
                            val bottomPad = 6.dp.toPx()
                            val chartH = size.height - topPad - bottomPad
                            val baselineY = size.height - bottomPad

                            // Grid lines
                            listOf(topPad, topPad + chartH * 0.5f, baselineY).forEach { y ->
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 1.dp.toPx(),
                                )
                            }

                            val slotW = size.width / chartData.size
                            val barW = (slotW * 0.28f).coerceIn(8.dp.toPx(), 18.dp.toPx())
                            val pairGap = 4.dp.toPx()

                            chartData.forEachIndexed { idx, bucket ->
                                val slotStart = idx * slotW
                                if (idx == selectedIdx) {
                                    drawRoundRect(
                                        color = selectedBg,
                                        topLeft = Offset(slotStart + 2.dp.toPx(), 0f),
                                        size = Size(slotW - 4.dp.toPx(), size.height),
                                        cornerRadius = CornerRadius(6.dp.toPx()),
                                    )
                                }

                                val tbRatio = (bucket.telebirrAmountEtb / maxVal).toFloat().coerceIn(0f, 1f)
                                val cashRatio = (bucket.cashAmountEtb / maxVal).toFloat().coerceIn(0f, 1f)
                                val tbH = if (bucket.telebirrAmountEtb > 0.0) max(4.dp.toPx(), chartH * tbRatio) else 0f
                                val cashH = if (bucket.cashAmountEtb > 0.0) max(4.dp.toPx(), chartH * cashRatio) else 0f

                                val groupW = barW * 2 + pairGap
                                val groupStart = slotStart + (slotW - groupW) / 2f

                                if (tbH > 0f) {
                                    drawRoundRect(
                                        color = telebirrColor,
                                        topLeft = Offset(groupStart, baselineY - tbH),
                                        size = Size(barW, tbH),
                                        cornerRadius = CornerRadius(4.dp.toPx()),
                                    )
                                }
                                if (cashH > 0f) {
                                    drawRoundRect(
                                        color = cashColor,
                                        topLeft = Offset(groupStart + barW + pairGap, baselineY - cashH),
                                        size = Size(barW, cashH),
                                        cornerRadius = CornerRadius(4.dp.toPx()),
                                    )
                                }
                            }
                        }

                        Row(modifier = canvasWidthModifier) {
                            chartData.forEachIndexed { idx, bucket ->
                                val itemMod = if (needsScroll) {
                                    Modifier.width(columnWidthDp)
                                } else {
                                    Modifier.weight(1f)
                                }
                                Box(
                                    modifier = itemMod
                                        .clip(MaterialTheme.shapes.small)
                                        .clickable { selectedIdx = idx }
                                        .padding(horizontal = 2.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = bucket.shortLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (idx == selectedIdx) FontWeight.Bold else FontWeight.Normal,
                                        ),
                                        color = if (idx == selectedIdx) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PassengerCountChart(
    buckets: List<ReportBucketSummary>,
    modifier: Modifier = Modifier,
) {
    val chartData = remember(buckets) {
        buckets.take(10).reversed()
    }
    var selectedIdx by remember(chartData) {
        mutableIntStateOf((chartData.size - 1).coerceAtLeast(0))
    }

    val barColor = MaterialTheme.colorScheme.primary
    val lineColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val selectedBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("passenger_count_chart"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = appString(R.string.chart_passengers_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )

            if (chartData.isEmpty() || chartData.all { it.passengerCount <= 0 }) {
                Text(
                    text = appString(R.string.chart_empty_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                val maxPax = remember(chartData) {
                    max(1, chartData.maxOf { it.passengerCount })
                }

                val selectedBucket = chartData.getOrNull(selectedIdx)
                if (selectedBucket != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "${selectedBucket.title}  •  ${appString(R.string.report_passengers_count, selectedBucket.passengerCount)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                val columnWidthDp = 52.dp
                val needsScroll = chartData.size > 6

                Row(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .width(34.dp)
                            .height(140.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = maxPax.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = ((maxPax + 1) / 2).toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "0",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    val chartModifier = if (needsScroll) {
                        Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                    } else {
                        Modifier.weight(1f)
                    }

                    Column(modifier = chartModifier) {
                        val canvasWidthModifier = if (needsScroll) {
                            Modifier.width(columnWidthDp * chartData.size)
                        } else {
                            Modifier.fillMaxWidth()
                        }

                        Canvas(modifier = canvasWidthModifier.height(140.dp)) {
                            val topPad = 10.dp.toPx()
                            val bottomPad = 6.dp.toPx()
                            val chartH = size.height - topPad - bottomPad
                            val baselineY = size.height - bottomPad

                            listOf(topPad, topPad + chartH * 0.5f, baselineY).forEach { y ->
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 1.dp.toPx(),
                                )
                            }

                            val slotW = size.width / chartData.size
                            val barW = (slotW * 0.42f).coerceIn(10.dp.toPx(), 24.dp.toPx())
                            val trendPath = Path()
                            val points = mutableListOf<Offset>()

                            chartData.forEachIndexed { idx, bucket ->
                                val slotStart = idx * slotW
                                val centerX = slotStart + slotW / 2f
                                if (idx == selectedIdx) {
                                    drawRoundRect(
                                        color = selectedBg,
                                        topLeft = Offset(slotStart + 2.dp.toPx(), 0f),
                                        size = Size(slotW - 4.dp.toPx(), size.height),
                                        cornerRadius = CornerRadius(6.dp.toPx()),
                                    )
                                }

                                val ratio = (bucket.passengerCount.toFloat() / maxPax.toFloat()).coerceIn(0f, 1f)
                                val barH = if (bucket.passengerCount > 0) max(4.dp.toPx(), chartH * ratio) else 0f
                                val barTop = baselineY - barH

                                if (barH > 0f) {
                                    drawRoundRect(
                                        color = barColor.copy(alpha = 0.85f),
                                        topLeft = Offset(centerX - barW / 2f, barTop),
                                        size = Size(barW, barH),
                                        cornerRadius = CornerRadius(4.dp.toPx()),
                                    )
                                }
                                points += Offset(centerX, barTop)
                            }

                            if (points.size > 1) {
                                points.forEachIndexed { i, pt ->
                                    if (i == 0) trendPath.moveTo(pt.x, pt.y) else trendPath.lineTo(pt.x, pt.y)
                                }
                                drawPath(
                                    path = trendPath,
                                    color = lineColor,
                                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                                )
                            }
                            points.forEach { pt ->
                                drawCircle(
                                    color = lineColor,
                                    radius = 3.5.dp.toPx(),
                                    center = pt,
                                )
                            }
                        }

                        Row(modifier = canvasWidthModifier) {
                            chartData.forEachIndexed { idx, bucket ->
                                val itemMod = if (needsScroll) {
                                    Modifier.width(columnWidthDp)
                                } else {
                                    Modifier.weight(1f)
                                }
                                Box(
                                    modifier = itemMod
                                        .clip(MaterialTheme.shapes.small)
                                        .clickable { selectedIdx = idx }
                                        .padding(horizontal = 2.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = bucket.shortLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (idx == selectedIdx) FontWeight.Bold else FontWeight.Normal,
                                        ),
                                        color = if (idx == selectedIdx) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendItem(
    color: androidx.compose.ui.graphics.Color,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
