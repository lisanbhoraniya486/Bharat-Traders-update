package com.example.ui.modals

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.LedgerTransaction
import com.example.data.model.PaymentMethod
import com.example.data.model.TransactionType
import com.example.data.model.TxDraft
import com.example.data.model.Worker
import com.example.data.util.MoneyUtil
import com.example.data.util.Validators
import com.example.ui.components.BalanceText
import com.example.ui.components.TxTypeBadge
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette
import com.example.ui.theme.PlayfairDisplayFamily
import java.util.Calendar

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionModal(
    workers: List<Worker>,
    existingTx: LedgerTransaction?,
    initialWorkerId: String?,
    initialType: TransactionType,
    lang: AppLanguage,
    onDismiss: () -> Unit,
    onSave: (draft: TxDraft, amountPaise: Long, onResult: (Boolean) -> Unit) -> Unit
) {
    val palette = LocalBrandPalette.current
    val context = LocalContext.current
    val isEdit = existingTx != null

    var workerId by remember(existingTx?.id, initialWorkerId) {
        mutableStateOf(existingTx?.workerId ?: initialWorkerId ?: "")
    }
    var workerQuery by remember { mutableStateOf("") }
    var showPicker by remember { mutableStateOf(workerId.isBlank()) }

    var txType by remember(existingTx?.id, initialType) {
        mutableStateOf(existingTx?.txType ?: initialType)
    }
    var amount by remember(existingTx?.id) {
        mutableStateOf(existingTx?.let { MoneyUtil.paiseToEditableRupees(it.amountPaise) } ?: "")
    }
    var date by remember(existingTx?.id) {
        mutableStateOf(existingTx?.date?.ifBlank { MoneyUtil.todayISO() } ?: MoneyUtil.todayISO())
    }
    var time by remember(existingTx?.id) {
        mutableStateOf(existingTx?.time?.ifBlank { MoneyUtil.nowTimeHHMM() } ?: MoneyUtil.nowTimeHHMM())
    }
    var description by remember(existingTx?.id) { mutableStateOf(existingTx?.description ?: "") }
    var workDetails by remember(existingTx?.id) { mutableStateOf(existingTx?.workDetails ?: "") }
    var paymentMethod by remember(existingTx?.id) {
        mutableStateOf(existingTx?.method?.takeIf { it != PaymentMethod.NONE } ?: PaymentMethod.CASH)
    }
    var referenceNumber by remember(existingTx?.id) { mutableStateOf(existingTx?.referenceNumber ?: "") }
    var notes by remember(existingTx?.id) { mutableStateOf(existingTx?.notes ?: "") }

    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirmStep by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    val selectedWorker = remember(workerId, workers) { workers.firstOrNull { it.id == workerId } }
    val filteredWorkers = remember(workerQuery, workers) {
        val q = workerQuery.trim().lowercase()
        val list = if (q.isEmpty()) workers else workers.filter {
            it.fullName.lowercase().contains(q) ||
                it.village.lowercase().contains(q) ||
                it.workerCode.lowercase().contains(q) ||
                it.mobile.contains(q)
        }
        list.take(8)
    }

    val parsedPaise = remember(amount) { MoneyUtil.parseRupeesToPaise(amount) ?: 0L }

    // Live projected balance calculation
    val projectedPaise = remember(selectedWorker, existingTx, txType, parsedPaise) {
        val current = selectedWorker?.outstandingBalancePaise ?: 0L
        val afterUndoOld = if (existingTx != null && !existingTx.isReversed && existingTx.workerId == selectedWorker?.id) {
            when (existingTx.txType) {
                TransactionType.CREDIT -> current - existingTx.amountPaise
                TransactionType.DEBIT, TransactionType.PAYMENT -> current + existingTx.amountPaise
            }
        } else current
        when (txType) {
            TransactionType.CREDIT -> afterUndoOld + parsedPaise
            TransactionType.DEBIT, TransactionType.PAYMENT -> afterUndoOld - parsedPaise
        }
    }

    val draft = TxDraft(
        workerId = workerId,
        date = date,
        time = time,
        type = txType,
        amount = amount,
        description = description,
        workDetails = workDetails,
        paymentMethod = paymentMethod,
        referenceNumber = referenceNumber,
        notes = notes,
        clientRequestId = existingTx?.clientRequestId?.ifBlank { MoneyUtil.generateSafeId("txreq") }
            ?: MoneyUtil.generateSafeId("txreq")
    )

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.forestPrimary,
        unfocusedBorderColor = palette.border,
        focusedLabelColor = palette.forestPrimary,
        cursorColor = palette.forestPrimary,
        focusedTextColor = palette.ink,
        unfocusedTextColor = palette.ink
    )

    fun openDatePicker() {
        val cal = Calendar.getInstance()
        val parts = date.split("-").mapNotNull { it.toIntOrNull() }
        if (parts.size == 3) cal.set(parts[0], parts[1] - 1, parts[2])
        DatePickerDialog(
            context,
            { _, y, m, d ->
                date = "%04d-%02d-%02d".format(y, m + 1, d)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    fun openTimePicker() {
        val parts = time.split(":").mapNotNull { it.toIntOrNull() }
        val h = parts.getOrNull(0) ?: Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val min = parts.getOrNull(1) ?: Calendar.getInstance().get(Calendar.MINUTE)
        TimePickerDialog(
            context,
            { _, hourOfDay, minute ->
                time = "%02d:%02d".format(hourOfDay, minute)
            },
            h,
            min,
            true
        ).show()
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            shadowElevation = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 22.dp)
                .widthIn(max = 560.dp)
                .heightIn(max = 760.dp)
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            if (confirmStep) Icons.Rounded.CheckCircle else Icons.Rounded.ReceiptLong,
                            contentDescription = null,
                            tint = Gold300,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = when {
                                    confirmStep -> tr(lang, "confirmAndSave")
                                    isEdit -> tr(lang, "editTransaction")
                                    else -> tr(lang, "newTransaction")
                                },
                                fontFamily = PlayfairDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge,
                                color = LightCanvas
                            )
                            if (existingTx != null) {
                                Text(existingTx.txCode, fontFamily = IbmPlexMonoFamily, style = MaterialTheme.typography.labelSmall, color = Gold300)
                            }
                        }
                    }
                    IconButton(onClick = { if (!isSaving) onDismiss() }) {
                        Icon(Icons.Rounded.Close, contentDescription = tr(lang, "close"), tint = LightCanvas)
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(Gold400.copy(alpha = 0.75f)))

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp)
                ) {
                    if (!confirmStep) {
                        if (errors.isNotEmpty()) {
                            Surface(
                                color = palette.dangerBg,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.3f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    errors.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = palette.danger) }
                                }
                            }
                        }

                        // Worker picker
                        Text(tr(lang, "selectWorker"), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.ink)
                        if (selectedWorker != null && !showPicker) {
                            Surface(
                                onClick = { if (!isEdit) showPicker = true },
                                shape = RoundedCornerShape(12.dp),
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.forestPrimary.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth().testTag("tx_selected_worker")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(selectedWorker.fullName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                        Text("${selectedWorker.workerCode} • ${selectedWorker.village}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                                    }
                                    BalanceText(selectedWorker.outstandingBalancePaise, fontSize = 14.sp)
                                }
                            }
                        }

                        AnimatedVisibility(visible = showPicker && !isEdit) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = workerQuery,
                                    onValueChange = { workerQuery = it },
                                    placeholder = { Text(tr(lang, "searchWorkersPlaceholder")) },
                                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.muted) },
                                    singleLine = true,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("tx_worker_search")
                                )
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, palette.border),
                                    color = palette.canvas,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column {
                                        if (filteredWorkers.isEmpty()) {
                                            Text(
                                                "No matching workers found.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = palette.muted,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        } else {
                                            filteredWorkers.forEachIndexed { idx, w ->
                                                if (idx > 0) HorizontalDivider(color = palette.border)
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            workerId = w.id
                                                            showPicker = false
                                                            errors = emptyList()
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(w.fullName, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text("${w.workerCode} • ${w.village}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                                                    }
                                                    BalanceText(w.outstandingBalancePaise, fontSize = 13.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Transaction Type Selector
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(
                                Triple(TransactionType.CREDIT, tr(lang, "creditLabel"), palette.credit to palette.creditBg),
                                Triple(TransactionType.DEBIT, tr(lang, "debitLabel"), palette.debit to palette.debitBg),
                                Triple(TransactionType.PAYMENT, tr(lang, "paymentLabel"), palette.payment to palette.paymentBg)
                            ).forEach { (type, label, colors) ->
                                val selected = txType == type
                                Surface(
                                    onClick = { txType = type },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) colors.second else palette.canvas,
                                    border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) colors.first else palette.border),
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("tx_type_${type.value.lowercase()}")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = if (selected) colors.first else palette.muted,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        // Amount
                        OutlinedTextField(
                            value = amount,
                            onValueChange = { amount = it; errors = emptyList() },
                            label = { Text("${tr(lang, "amount")} *") },
                            prefix = { Text("₹ ", fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold, color = palette.forestPrimary) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.SemiBold),
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("tx_form_amount")
                        )

                        // Date & Time row
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                onClick = { openDatePicker() },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, palette.border),
                                color = palette.canvas,
                                modifier = Modifier.weight(1.2f).height(48.dp).testTag("tx_date_picker")
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(MoneyUtil.formatDateDDMMYYYY(date), fontFamily = IbmPlexMonoFamily, style = MaterialTheme.typography.bodyMedium, color = palette.ink)
                                }
                            }
                            Surface(
                                onClick = { openTimePicker() },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, palette.border),
                                color = palette.canvas,
                                modifier = Modifier.weight(0.9f).height(48.dp).testTag("tx_time_picker")
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(time, fontFamily = IbmPlexMonoFamily, style = MaterialTheme.typography.bodyMedium, color = palette.ink)
                                }
                            }
                        }

                        // Description
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it; errors = emptyList() },
                            label = { Text("${tr(lang, "description")} *") },
                            singleLine = true,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("tx_form_description")
                        )

                        // Payment Method Chips
                        Text(tr(lang, "paymentMethod"), style = MaterialTheme.typography.labelMedium, color = palette.muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(PaymentMethod.CASH, PaymentMethod.UPI, PaymentMethod.BANK_TRANSFER, PaymentMethod.OTHER).forEach { pm ->
                                FilterChip(
                                    selected = paymentMethod == pm,
                                    onClick = { paymentMethod = pm },
                                    label = { Text(pm.value) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = palette.forestSoft,
                                        selectedLabelColor = palette.forestPrimary
                                    )
                                )
                            }
                        }

                        OutlinedTextField(
                            value = workDetails,
                            onValueChange = { workDetails = it },
                            label = { Text(tr(lang, "workDetails")) },
                            singleLine = true,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = referenceNumber,
                            onValueChange = { referenceNumber = it },
                            label = { Text(tr(lang, "referenceNumber")) },
                            singleLine = true,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text(tr(lang, "notes")) },
                            maxLines = 2,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Live Projected Balance Preview
                        if (selectedWorker != null && parsedPaise > 0L) {
                            ProjectedBalanceCard(
                                currentPaise = selectedWorker.outstandingBalancePaise,
                                projectedPaise = projectedPaise,
                                lang = lang
                            )
                        }
                    } else {
                        // Step 2: Review & Confirm
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = palette.canvas,
                            border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(selectedWorker?.fullName ?: "—", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                        Text("${selectedWorker?.workerCode ?: ""} • ${selectedWorker?.village ?: ""}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                                    }
                                    TxTypeBadge(txType, lang)
                                }
                                HorizontalDivider(color = palette.border)
                                SummaryRow(tr(lang, "amount"), MoneyUtil.formatINR(parsedPaise), mono = true)
                                SummaryRow(tr(lang, "date"), "${MoneyUtil.formatDateDDMMYYYY(date)}  $time", mono = true)
                                SummaryRow(tr(lang, "description"), description.trim())
                                SummaryRow(tr(lang, "paymentMethod"), paymentMethod.value)
                                if (workDetails.isNotBlank()) SummaryRow(tr(lang, "workDetails"), workDetails.trim())
                                if (referenceNumber.isNotBlank()) SummaryRow(tr(lang, "referenceNumber"), referenceNumber.trim())
                                if (notes.isNotBlank()) SummaryRow(tr(lang, "notes"), notes.trim())
                            }
                        }

                        if (selectedWorker != null) {
                            ProjectedBalanceCard(
                                currentPaise = selectedWorker.outstandingBalancePaise,
                                projectedPaise = projectedPaise,
                                lang = lang
                            )
                        }
                    }
                }

                HorizontalDivider(color = palette.border)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    if (!confirmStep) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("tx_form_cancel")
                        ) {
                            Text(tr(lang, "cancel"), color = palette.ink)
                        }
                        Button(
                            onClick = {
                                val res = Validators.validateTxDraft(draft)
                                if (!res.valid) {
                                    errors = res.errors
                                } else {
                                    errors = emptyList()
                                    confirmStep = true
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                            modifier = Modifier.weight(1.4f).height(48.dp).testTag("tx_form_review")
                        ) {
                            Text(tr(lang, "reviewEntry"), fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { if (!isSaving) confirmStep = false },
                            enabled = !isSaving,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp), tint = palette.ink)
                            Spacer(Modifier.width(6.dp))
                            Text(tr(lang, "edit"), color = palette.ink)
                        }
                        Button(
                            onClick = {
                                isSaving = true
                                onSave(draft, parsedPaise) { ok ->
                                    isSaving = false
                                    if (ok) onDismiss()
                                }
                            },
                            enabled = !isSaving,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                            modifier = Modifier.weight(1.4f).height(48.dp).testTag("tx_form_confirm_save")
                        ) {
                            if (isSaving) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Gold300)
                            } else {
                                Text(tr(lang, "confirmAndSave"), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectedBalanceCard(currentPaise: Long, projectedPaise: Long, lang: AppLanguage) {
    val palette = LocalBrandPalette.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.forestSoft,
        border = BorderStroke(1.dp, palette.forestPrimary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(12.dp)
        ) {
            Column {
                Text(tr(lang, "currentBalance"), style = MaterialTheme.typography.labelSmall, color = palette.muted)
                BalanceText(currentPaise, fontSize = 14.sp)
            }
            Text("→", style = MaterialTheme.typography.titleMedium, color = palette.forestPrimary)
            Column(horizontalAlignment = Alignment.End) {
                Text(tr(lang, "projectedBalance"), style = MaterialTheme.typography.labelSmall, color = palette.muted)
                BalanceText(projectedPaise, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, mono: Boolean = false) {
    val palette = LocalBrandPalette.current
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.muted)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontFamily = if (mono) IbmPlexMonoFamily else null,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = palette.ink
        )
    }
}
