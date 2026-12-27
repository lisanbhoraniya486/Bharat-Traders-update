package com.example.ui.modals

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.Worker
import com.example.data.model.WorkerDraft
import com.example.data.util.MoneyUtil
import com.example.data.util.Validators
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette
import com.example.ui.theme.PlayfairDisplayFamily
import kotlin.math.abs

@Composable
fun WorkerFormModal(
    existingWorker: Worker?,
    allWorkers: List<Worker>,
    lang: AppLanguage,
    onDismiss: () -> Unit,
    onSave: (draft: WorkerDraft, openingBalancePaise: Long, onResult: (Boolean) -> Unit) -> Unit
) {
    val palette = LocalBrandPalette.current
    val isEdit = existingWorker != null

    var fullName by remember(existingWorker?.id) { mutableStateOf(existingWorker?.fullName ?: "") }
    var village by remember(existingWorker?.id) { mutableStateOf(existingWorker?.village ?: "") }
    var mobile by remember(existingWorker?.id) { mutableStateOf(existingWorker?.mobile ?: "") }
    var fatherName by remember(existingWorker?.id) { mutableStateOf(existingWorker?.fatherOrHusbandName ?: "") }
    var address by remember(existingWorker?.id) { mutableStateOf(existingWorker?.address ?: "") }
    var district by remember(existingWorker?.id) { mutableStateOf(existingWorker?.district ?: "") }
    var stateName by remember(existingWorker?.id) { mutableStateOf(existingWorker?.state?.ifBlank { "Gujarat" } ?: "Gujarat") }
    var pinCode by remember(existingWorker?.id) { mutableStateOf(existingWorker?.pinCode ?: "") }
    var joiningDate by remember(existingWorker?.id) { mutableStateOf(existingWorker?.joiningDate?.ifBlank { MoneyUtil.todayISO() } ?: MoneyUtil.todayISO()) }
    var workType by remember(existingWorker?.id) { mutableStateOf(existingWorker?.workType ?: "") }
    var notes by remember(existingWorker?.id) { mutableStateOf(existingWorker?.notes ?: "") }
    var openingBalance by remember(existingWorker?.id) {
        mutableStateOf(
            if (existingWorker != null && existingWorker.openingBalancePaise != 0L) {
                MoneyUtil.paiseToEditableRupees(abs(existingWorker.openingBalancePaise))
            } else ""
        )
    }
    var openingDirection by remember(existingWorker?.id) {
        mutableStateOf(
            if (existingWorker != null && existingWorker.openingBalancePaise < 0L) "payable" else "receivable"
        )
    }
    var showOptional by remember { mutableStateOf(isEdit && (fatherName.isNotBlank() || address.isNotBlank() || district.isNotBlank() || workType.isNotBlank() || notes.isNotBlank())) }
    var ackDuplicate by remember { mutableStateOf(false) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var isSaving by remember { mutableStateOf(false) }

    val draft = WorkerDraft(
        id = existingWorker?.id,
        fullName = fullName,
        mobile = mobile,
        village = village,
        fatherOrHusbandName = fatherName,
        address = address,
        district = district,
        state = stateName,
        pinCode = pinCode,
        joiningDate = joiningDate,
        workType = workType,
        notes = notes,
        openingBalance = openingBalance,
        openingDirection = openingDirection
    )

    val duplicates = remember(fullName, village, mobile, allWorkers, existingWorker?.id) {
        if (fullName.trim().length < 2 && mobile.replace(Regex("\\D"), "").length < 7) emptyList()
        else Validators.findDuplicateWorkers(draft, allWorkers, excludeId = existingWorker?.id)
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.forestPrimary,
        unfocusedBorderColor = palette.border,
        focusedLabelColor = palette.forestPrimary,
        cursorColor = palette.forestPrimary,
        focusedTextColor = palette.ink,
        unfocusedTextColor = palette.ink
    )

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
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 560.dp)
                .heightIn(max = 740.dp)
        ) {
            Column {
                // Branded header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Forest800)
                        .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = Gold300, modifier = Modifier.size(22.dp))
                        Column {
                            Text(
                                text = if (isEdit) tr(lang, "editWorker") else tr(lang, "addWorker"),
                                fontFamily = PlayfairDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge,
                                color = LightCanvas
                            )
                            if (existingWorker != null) {
                                Text(
                                    text = existingWorker.workerCode,
                                    fontFamily = IbmPlexMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Gold300
                                )
                            }
                        }
                    }
                    IconButton(onClick = { if (!isSaving) onDismiss() }) {
                        Icon(Icons.Rounded.Close, contentDescription = tr(lang, "close"), tint = LightCanvas)
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(Gold400.copy(alpha = 0.75f)))

                // Scrollable body
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp)
                ) {
                    if (errors.isNotEmpty()) {
                        Surface(
                            color = palette.dangerBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                errors.forEach { err ->
                                    Text(err, style = MaterialTheme.typography.bodySmall, color = palette.danger)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it; errors = emptyList() },
                        label = { Text("${tr(lang, "fullName")} *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("worker_form_name")
                    )

                    OutlinedTextField(
                        value = village,
                        onValueChange = { village = it; errors = emptyList() },
                        label = { Text("${tr(lang, "village")} *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("worker_form_village")
                    )

                    OutlinedTextField(
                        value = mobile,
                        onValueChange = { mobile = it.filter { ch -> ch.isDigit() || ch == '+' || ch == ' ' }.take(16); errors = emptyList() },
                        label = { Text(tr(lang, "mobile")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("worker_form_mobile")
                    )

                    // Duplicate warning + acknowledgment
                    AnimatedVisibility(visible = duplicates.isNotEmpty()) {
                        Surface(
                            color = palette.debitBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, palette.debit.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = palette.debit, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = tr(lang, "duplicateWarning"),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = palette.debit
                                    )
                                }
                                duplicates.take(3).forEach { dup ->
                                    Text(
                                        text = "• ${dup.fullName} (${dup.workerCode}) — ${dup.village}${if (dup.mobile.isNotBlank()) " • ${dup.mobile}" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.ink
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { ackDuplicate = !ackDuplicate }
                                        .padding(top = 2.dp)
                                ) {
                                    Checkbox(
                                        checked = ackDuplicate,
                                        onCheckedChange = { ackDuplicate = it },
                                        colors = CheckboxDefaults.colors(checkedColor = palette.debit)
                                    )
                                    Text(
                                        text = "Save anyway as a separate worker",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = palette.ink
                                    )
                                }
                            }
                        }
                    }

                    // Opening balance + direction toggle
                    Text(
                        text = tr(lang, "openingBalance"),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.ink
                    )
                    OutlinedTextField(
                        value = openingBalance,
                        onValueChange = { openingBalance = it; errors = emptyList() },
                        label = { Text("Amount (₹)") },
                        prefix = { Text("₹ ", fontFamily = IbmPlexMonoFamily, color = palette.muted) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("worker_form_opening")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilterChip(
                            selected = openingDirection == "receivable",
                            onClick = { openingDirection = "receivable" },
                            label = { Text(tr(lang, "payableByWorker"), maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.debitBg,
                                selectedLabelColor = palette.debit
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = openingDirection == "payable",
                            onClick = { openingDirection = "payable" },
                            label = { Text(tr(lang, "advance"), maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.creditBg,
                                selectedLabelColor = palette.credit
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Optional details toggle
                    Surface(
                        onClick = { showOptional = !showOptional },
                        shape = RoundedCornerShape(12.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = tr(lang, "optionalDetails"),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.forestPrimary
                            )
                            Icon(
                                imageVector = if (showOptional) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = palette.forestPrimary
                            )
                        }
                    }

                    AnimatedVisibility(visible = showOptional) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = fatherName,
                                onValueChange = { fatherName = it },
                                label = { Text(tr(lang, "fatherName")) },
                                singleLine = true,
                                colors = fieldColors,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = workType,
                                onValueChange = { workType = it },
                                label = { Text(tr(lang, "workType")) },
                                singleLine = true,
                                colors = fieldColors,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = address,
                                onValueChange = { address = it },
                                label = { Text(tr(lang, "address")) },
                                maxLines = 2,
                                colors = fieldColors,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = district,
                                    onValueChange = { district = it },
                                    label = { Text(tr(lang, "district")) },
                                    singleLine = true,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = pinCode,
                                    onValueChange = { pinCode = it.filter(Char::isDigit).take(10) },
                                    label = { Text(tr(lang, "pinCode")) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = stateName,
                                    onValueChange = { stateName = it },
                                    label = { Text(tr(lang, "state")) },
                                    singleLine = true,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = joiningDate,
                                    onValueChange = { joiningDate = it },
                                    label = { Text(tr(lang, "joiningDate")) },
                                    placeholder = { Text("YYYY-MM-DD") },
                                    singleLine = true,
                                    colors = fieldColors,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            OutlinedTextField(
                                value = notes,
                                onValueChange = { notes = it },
                                label = { Text(tr(lang, "notes")) },
                                maxLines = 3,
                                colors = fieldColors,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                HorizontalDivider(color = palette.border)
                // Sticky footer actions
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("worker_form_cancel")
                    ) {
                        Text(tr(lang, "cancel"), color = palette.ink)
                    }
                    Button(
                        onClick = {
                            val validation = Validators.validateWorkerDraft(draft)
                            if (!validation.valid) {
                                errors = validation.errors
                                return@Button
                            }
                            if (duplicates.isNotEmpty() && !ackDuplicate) {
                                errors = listOf("Please confirm saving despite duplicate worker match above.")
                                return@Button
                            }
                            isSaving = true
                            onSave(draft, validation.openingBalancePaise) { ok ->
                                isSaving = false
                                if (ok) onDismiss()
                            }
                        },
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                        modifier = Modifier.weight(1.3f).height(48.dp).testTag("worker_form_save")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Gold300)
                        } else {
                            Text(if (isEdit) tr(lang, "saveChanges") else tr(lang, "addWorker"), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
