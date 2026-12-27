package com.example.ui.modals

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.export.ExportService
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.PdfPreviewRequest
import com.example.data.util.MoneyUtil
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette
import com.example.ui.theme.PlayfairDisplayFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private enum class StatementPreset { THIS_MONTH, LAST_MONTH, ALL_TIME }

@Composable
fun PdfPreviewModal(
    request: PdfPreviewRequest,
    profile: BusinessProfile,
    allTransactions: List<LedgerTransaction>,
    lang: AppLanguage,
    onNotify: (Boolean, String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalBrandPalette.current
    val context = LocalContext.current
    val worker = request.worker

    var preset by remember { mutableStateOf(StatementPreset.THIS_MONTH) }
    var waMobile by remember(worker.id) { mutableStateOf(worker.mobile) }
    var generatedFile by remember { mutableStateOf<File?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isGenerating by remember { mutableStateOf(false) }

    val (startDate, endDate, periodLabel) = remember(preset, allTransactions, worker.id) {
        when (preset) {
            StatementPreset.THIS_MONTH -> MoneyUtil.getMonthRange(0)
            StatementPreset.LAST_MONTH -> MoneyUtil.getMonthRange(-1)
            StatementPreset.ALL_TIME -> {
                val earliest = allTransactions.filter { it.workerId == worker.id }.minOfOrNull { it.date }
                    ?: MoneyUtil.daysAgoISO(365)
                Triple(earliest, MoneyUtil.todayISO(), tr(lang, "allTime"))
            }
        }
    }
    var waMessage by remember(worker.id, startDate, endDate) {
        mutableStateOf(
            ExportService.buildStatementShareText(
                profile = profile,
                worker = worker,
                allTransactions = allTransactions,
                startDate = startDate,
                endDate = endDate
            )
        )
    }

    LaunchedEffect(worker.id, startDate, endDate, lang) {
        isGenerating = true
        try {
            val (file, bmp) = withContext(Dispatchers.IO) {
                val pdf = ExportService.generateWorkerStatementPdf(
                    context = context,
                    profile = profile,
                    worker = worker,
                    allTransactions = allTransactions,
                    startDate = startDate,
                    endDate = endDate,
                    lang = lang
                )
                pdf to ExportService.renderFirstPdfPage(pdf, widthPx = 860)
            }
            generatedFile = file
            previewBitmap = bmp
        } catch (e: Exception) {
            onNotify(false, e.localizedMessage ?: "Failed to generate PDF preview.")
        } finally {
            isGenerating = false
        }
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val src = generatedFile ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                src.inputStream().use { inp -> inp.copyTo(out) }
            }
            onNotify(true, "Saved statement PDF (${src.name})")
        } catch (e: Exception) {
            onNotify(false, e.localizedMessage ?: "Unable to save PDF.")
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            shadowElevation = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .widthIn(max = 600.dp)
                .heightIn(max = 800.dp)
        ) {
            Column {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Forest800)
                        .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = Gold300, modifier = Modifier.size(22.dp))
                        Column {
                            Text(
                                text = tr(lang, "statementPreview"),
                                fontFamily = PlayfairDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge,
                                color = LightCanvas
                            )
                            Text("${worker.fullName} • $periodLabel", style = MaterialTheme.typography.labelSmall, color = Gold300)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = tr(lang, "close"), tint = LightCanvas)
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(Gold400.copy(alpha = 0.75f)))

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    // Period preset chips
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            StatementPreset.THIS_MONTH to tr(lang, "thisMonth"),
                            StatementPreset.LAST_MONTH to tr(lang, "lastMonth"),
                            StatementPreset.ALL_TIME to tr(lang, "allTime")
                        ).forEach { (p, label) ->
                            FilterChip(
                                selected = preset == p,
                                onClick = { preset = p },
                                label = { Text(label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = palette.forestSoft,
                                    selectedLabelColor = palette.forestPrimary
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // A4 Page 1 Preview
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, palette.border),
                        shadowElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth().aspectRatio(595f / 842f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isGenerating) {
                                CircularProgressIndicator(color = Forest800)
                            } else if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap!!.asImageBitmap(),
                                    contentDescription = "Statement PDF preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                )
                            } else {
                                Text("Preview unavailable", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                        }
                    }

                    // Save & Share PDF buttons
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val src = generatedFile ?: return@OutlinedButton
                                savePdfLauncher.launch(src.name)
                            },
                            enabled = generatedFile != null && !isGenerating,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("pdf_save_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp), tint = palette.forestPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text(tr(lang, "downloadPdf"), color = palette.ink, maxLines = 1)
                        }
                        Button(
                            onClick = {
                                val src = generatedFile ?: return@Button
                                ExportService.shareFile(context, src, "application/pdf", "Share Statement PDF")
                            },
                            enabled = generatedFile != null && !isGenerating,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("pdf_share_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr(lang, "sharePdf"), maxLines = 1)
                        }
                    }

                    HorizontalDivider(color = palette.border)

                    // WhatsApp share section
                    Text(
                        text = tr(lang, "sendWhatsApp"),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = palette.ink
                    )
                    OutlinedTextField(
                        value = waMobile,
                        onValueChange = { waMobile = it.filter { ch -> ch.isDigit() || ch == '+' || ch == ' ' }.take(16) },
                        label = { Text(tr(lang, "mobile")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.credit,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = palette.ink,
                            unfocusedTextColor = palette.ink
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("pdf_whatsapp_number")
                    )
                    OutlinedTextField(
                        value = waMessage,
                        onValueChange = { waMessage = it },
                        label = { Text("Message Preview (review before opening WhatsApp)") },
                        minLines = 3,
                        maxLines = 6,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.credit,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = palette.ink,
                            unfocusedTextColor = palette.ink
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("pdf_whatsapp_message")
                    )
                    Button(
                        onClick = {
                            val opened = ExportService.openWhatsApp(context, waMobile, waMessage)
                            if (!opened) {
                                onNotify(false, "Enter a valid 10-digit WhatsApp number.")
                            } else {
                                onNotify(true, "Opened WhatsApp — review recipient, attach PDF, and tap Send manually.")
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.credit, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pdf_whatsapp_send")
                    ) {
                        Icon(Icons.Rounded.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr(lang, "openWhatsApp"), fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = tr(lang, "waHonestNote"),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.subtle
                    )
                }
            }
        }
    }
}
