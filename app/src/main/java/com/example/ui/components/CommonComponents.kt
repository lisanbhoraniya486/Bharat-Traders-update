package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.ToastItem
import com.example.data.model.ToastType
import com.example.data.model.TransactionType
import com.example.data.util.MoneyUtil
import com.example.ui.theme.Forest800
import com.example.ui.theme.Forest950
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette
import com.example.ui.theme.OfflineAmber
import com.example.ui.theme.PlayfairDisplayFamily

@Composable
fun BrandLogo(
    inverted: Boolean = false,
    compact: Boolean = false,
    businessName: String = "BHARAT TRADERS",
    modifier: Modifier = Modifier
) {
    val palette = LocalBrandPalette.current
    val badgeSize = if (compact) 34.dp else 40.dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(badgeSize)
                .clip(RoundedCornerShape(10.dp))
                .background(Forest800)
                .border(1.dp, Gold400.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(badgeSize * 0.68f)) {
                val w = size.width
                val h = size.height
                drawRoundRect(
                    color = Gold400,
                    topLeft = Offset(w * 0.14f, h * 0.08f),
                    size = Size(w * 0.72f, h * 0.84f),
                    cornerRadius = CornerRadius(w * 0.1f, w * 0.1f),
                    style = Stroke(width = w * 0.075f)
                )
                drawLine(
                    color = Gold400,
                    start = Offset(w * 0.34f, h * 0.1f),
                    end = Offset(w * 0.34f, h * 0.9f),
                    strokeWidth = w * 0.06f
                )
                drawLine(LightCanvas, Offset(w * 0.46f, h * 0.32f), Offset(w * 0.74f, h * 0.32f), w * 0.065f, StrokeCap.Round)
                drawLine(LightCanvas, Offset(w * 0.46f, h * 0.50f), Offset(w * 0.74f, h * 0.50f), w * 0.065f, StrokeCap.Round)
                drawLine(Gold400, Offset(w * 0.46f, h * 0.68f), Offset(w * 0.64f, h * 0.68f), w * 0.065f, StrokeCap.Round)
            }
        }
        Text(
            text = businessName.ifBlank { "BHARAT TRADERS" },
            fontFamily = PlayfairDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 15.5.sp else 18.sp,
            color = if (inverted) LightCanvas else palette.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun GoogleSignInButton(
    text: String,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalBrandPalette.current
    Surface(
        onClick = { if (!isLoading) onClick() },
        shape = RoundedCornerShape(12.dp),
        color = if (palette.isDark) palette.surface else Color.White,
        border = BorderStroke(1.dp, palette.border),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag("google_sign_in_button")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 20.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = palette.forestPrimary
                )
            } else {
                // Multi-color Google "G" emblem
                Canvas(modifier = Modifier.size(20.dp)) {
                    val stroke = size.width * 0.19f
                    val inset = stroke / 2f
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    val tl = Offset(inset, inset)
                    drawArc(Color(0xFF4285F4), -25f, 75f, false, tl, arcSize, style = Stroke(stroke))
                    drawArc(Color(0xFF34A853), 50f, 100f, false, tl, arcSize, style = Stroke(stroke))
                    drawArc(Color(0xFFFBBC05), 150f, 75f, false, tl, arcSize, style = Stroke(stroke))
                    drawArc(Color(0xFFEA4335), 225f, 110f, false, tl, arcSize, style = Stroke(stroke))
                    drawLine(
                        color = Color(0xFF4285F4),
                        start = Offset(size.width * 0.50f, size.height * 0.50f),
                        end = Offset(size.width * 0.96f, size.height * 0.50f),
                        strokeWidth = stroke
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.ink
            )
        }
    }
}

@Composable
fun OfflineBanner(lang: AppLanguage) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .background(OfflineAmber)
            .padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = tr(lang, "offlineBanner"),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White
        )
    }
}

@Composable
fun BalanceText(
    amountPaise: Long,
    showSign: Boolean = false,
    fontSize: androidx.compose.ui.unit.TextUnit = 15.sp,
    fontWeight: FontWeight = FontWeight.SemiBold,
    color: Color? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalBrandPalette.current
    val resolvedColor = color ?: when {
        amountPaise > 0L -> palette.debit
        amountPaise < 0L -> palette.credit
        else -> palette.muted
    }
    Text(
        text = MoneyUtil.formatINR(amountPaise, showSign = showSign),
        fontFamily = IbmPlexMonoFamily,
        fontWeight = fontWeight,
        fontSize = fontSize,
        color = resolvedColor,
        maxLines = 1,
        modifier = modifier
    )
}

@Composable
fun TxTypeBadge(type: TransactionType, lang: AppLanguage, reversed: Boolean = false) {
    val palette = LocalBrandPalette.current
    val (bg, fg, label) = if (reversed) {
        Triple(palette.border.copy(alpha = 0.6f), palette.reversed, tr(lang, "reversed"))
    } else when (type) {
        TransactionType.CREDIT -> Triple(palette.creditBg, palette.credit, tr(lang, "creditLabel"))
        TransactionType.DEBIT -> Triple(palette.debitBg, palette.debit, tr(lang, "debitLabel"))
        TransactionType.PAYMENT -> Triple(palette.paymentBg, palette.payment, tr(lang, "paymentLabel"))
    }
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun WorkerBalanceBadge(balancePaise: Long, lang: AppLanguage) {
    val palette = LocalBrandPalette.current
    val (bg, fg, label) = when {
        balancePaise > 0L -> Triple(palette.debitBg, palette.debit, tr(lang, "pending"))
        balancePaise < 0L -> Triple(palette.creditBg, palette.credit, tr(lang, "advance"))
        else -> Triple(palette.forestSoft, palette.forestPrimary, tr(lang, "settled"))
    }
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun MetricCard(
    label: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    tintBg: Color,
    subtext: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalBrandPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tintBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                }
            }
            Text(
                text = value,
                fontFamily = IbmPlexMonoFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = palette.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtext.isNullOrBlank()) {
                Text(
                    text = subtext,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.subtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalBrandPalette.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(palette.forestSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(24.dp))
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, color = palette.ink)
            Spacer(modifier = Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.muted)
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("empty_state_action")
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun DraggableAiButton(
    onDragDeltaY: (Float) -> Unit,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp, topStart = 20.dp, bottomStart = 20.dp),
        color = Forest800,
        border = BorderStroke(1.5.dp, Gold400.copy(alpha = 0.8f)),
        shadowElevation = 8.dp,
        modifier = modifier
            .size(52.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDragDeltaY(dragAmount.y)
                }
            }
            .testTag("floating_ai_button")
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = contentDescription,
                tint = Gold300,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun ToastStack(
    items: List<ToastItem>,
    onDismiss: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalBrandPalette.current
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        items.takeLast(3).forEach { item ->
            val (bg, fg, icon) = when (item.type) {
                ToastType.SUCCESS -> Triple(Forest800, Gold300, Icons.Rounded.CheckCircle)
                ToastType.WARNING -> Triple(palette.goldSoft, palette.goldText, Icons.Rounded.Warning)
                ToastType.ERROR -> Triple(palette.dangerBg, palette.danger, Icons.Rounded.ErrorOutline)
                ToastType.INFO -> Triple(palette.surface, palette.ink, Icons.Rounded.Info)
            }
            AnimatedVisibility(
                visible = true,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = bg,
                    border = BorderStroke(
                        1.dp,
                        when (item.type) {
                            ToastType.ERROR -> palette.danger.copy(alpha = 0.45f)
                            ToastType.WARNING -> Gold400
                            else -> Gold400.copy(alpha = 0.4f)
                        }
                    ),
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                    ) {
                        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = item.message,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = if (item.type == ToastType.SUCCESS) LightCanvas else fg,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onDismiss(item.id) }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Dismiss",
                                tint = if (item.type == ToastType.SUCCESS) LightCanvas else fg,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    cancelLabel: String,
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalBrandPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = palette.ink) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium, color = palette.muted) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDestructive) palette.danger else Forest800,
                    contentColor = if (isDestructive) Color.White else Gold300
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("confirm_dialog_ok")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.testTag("confirm_dialog_cancel")
            ) {
                Text(cancelLabel, color = palette.ink)
            }
        }
    )
}
