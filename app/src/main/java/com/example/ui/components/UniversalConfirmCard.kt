package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.i18n.ApmcStrings
import com.example.data.model.AppLanguage
import com.example.data.model.PendingOpStatus
import com.example.data.model.UniversalPendingOp
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LocalBrandPalette
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

internal object ConfirmCardFormatter {
    private val QUOTED_SEGMENT_REGEX = Regex("\"([^\"]*)\"")
    private val WEIGHT_TOKEN_REGEX = Regex("(?<![\\d.,])(\\d[\\d,]*(?:\\.\\d+)?)\\s+(kg|qtl|MT)\\b", RegexOption.IGNORE_CASE)
    private val GROUPED_WHOLE_FORMAT = DecimalFormat("#,###", DecimalFormatSymbols(Locale.US))

    fun formatGroupedNumber(rawNumber: String): String {
        val cleaned = rawNumber.replace(",", "").trim()
        if (cleaned.isEmpty()) return rawNumber
        val parts = cleaned.split(".", limit = 2)
        val whole = parts[0].toLongOrNull() ?: return rawNumber
        val formattedWhole = GROUPED_WHOLE_FORMAT.format(whole)
        val frac = parts.getOrNull(1)?.trimEnd('0')
        return if (frac.isNullOrEmpty()) formattedWhole else "$formattedWhole.$frac"
    }

    fun cleanDisplayText(raw: String, formatWeights: Boolean = true): String {
        var cleaned = raw.trim()
            .replace(QUOTED_SEGMENT_REGEX) { it.groupValues[1] }
            .replace("\"", "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        if (formatWeights) {
            cleaned = WEIGHT_TOKEN_REGEX.replace(cleaned) { m ->
                "${formatGroupedNumber(m.groupValues[1])} ${m.groupValues[2]}"
            }
        }
        return cleaned
    }
}

@Composable
fun UniversalConfirmCard(
    op: UniversalPendingOp,
    lang: AppLanguage,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val palette = LocalBrandPalette.current
    val expired = op.isExpired()
    val cleanTitle = ConfirmCardFormatter.cleanDisplayText(op.title)
    val cleanSummary = ConfirmCardFormatter.cleanDisplayText(op.summary)
    val cleanStepLabel = op.workflowStepLabel?.let { ConfirmCardFormatter.cleanDisplayText(it, formatWeights = false) }
    val cleanFinancialImpact = ConfirmCardFormatter.cleanDisplayText(op.financialImpact)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surface,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                op.status == PendingOpStatus.EXECUTED -> palette.credit
                op.status == PendingOpStatus.FAILED || op.status == PendingOpStatus.STALE || expired -> palette.danger
                else -> Gold400
            }
        ),
        modifier = Modifier.fillMaxWidth().testTag("universal_confirm_card_${op.operationId}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Surface(shape = RoundedCornerShape(6.dp), color = palette.goldSoft) {
                    Text(
                        text = op.module.value.replace('_', ' ').uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.goldText,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = cleanTitle,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = palette.ink,
                    modifier = Modifier.weight(1f)
                )
            }
            if (!cleanStepLabel.isNullOrBlank()) {
                Text(cleanStepLabel, style = MaterialTheme.typography.labelSmall, color = palette.forestPrimary)
            }
            if (cleanSummary.isNotBlank()) {
                Text(cleanSummary, style = MaterialTheme.typography.bodySmall, color = palette.muted)
            }
            if (op.proposedValues.isNotEmpty()) {
                Surface(shape = RoundedCornerShape(10.dp), color = palette.surfaceElevated, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        op.proposedValues.forEach { (k, v) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    ConfirmCardFormatter.cleanDisplayText(k, formatWeights = false),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.muted,
                                    modifier = Modifier.weight(0.40f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    ConfirmCardFormatter.cleanDisplayText(v),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontFamily = IbmPlexMonoFamily),
                                    color = palette.ink,
                                    modifier = Modifier.weight(0.60f)
                                )
                            }
                        }
                    }
                }
            }
            if (cleanFinancialImpact.isNotBlank()) {
                Text(
                    cleanFinancialImpact,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontFamily = IbmPlexMonoFamily),
                    color = palette.forestPrimary
                )
            }
            op.warnings.forEach { w ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Warning, contentDescription = null, tint = palette.goldText, modifier = Modifier.size(14.dp))
                    Text(ConfirmCardFormatter.cleanDisplayText(w), style = MaterialTheme.typography.labelSmall, color = palette.goldText)
                }
            }

            when {
                op.status == PendingOpStatus.EXECUTED -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.credit, modifier = Modifier.size(16.dp))
                        Text(
                            op.resultSummary?.let { ConfirmCardFormatter.cleanDisplayText(it) } ?: ApmcStrings.tr(lang, "savedAndVerified"),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.credit
                        )
                    }
                }
                op.status == PendingOpStatus.CANCELLED -> {
                    Text(ApmcStrings.tr(lang, "cancelledNothingSaved"), style = MaterialTheme.typography.bodySmall, color = palette.muted)
                }
                op.status == PendingOpStatus.FAILED || op.status == PendingOpStatus.STALE -> {
                    Text(op.error ?: ApmcStrings.tr(lang, "unableToExecute"), style = MaterialTheme.typography.bodySmall, color = palette.danger)
                }
                expired -> {
                    Text(ApmcStrings.tr(lang, "cardExpiredHint"), style = MaterialTheme.typography.bodySmall, color = palette.danger)
                }
                else -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            enabled = !busy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("universal_cancel_${op.operationId}")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(ApmcStrings.tr(lang, "cancel"))
                        }
                        Button(
                            onClick = onConfirm,
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1.3f).heightIn(min = 48.dp).testTag("universal_confirm_${op.operationId}")
                        ) {
                            if (busy) {
                                CircularProgressIndicator(color = Gold300, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(ApmcStrings.tr(lang, "confirmAndSave"))
                            }
                        }
                    }
                }
            }
        }
    }
}
