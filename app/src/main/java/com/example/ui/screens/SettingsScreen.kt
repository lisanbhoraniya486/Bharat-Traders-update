package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.AppTheme
import com.example.data.model.AuditLog
import com.example.data.model.BusinessProfile
import com.example.data.model.IntegrityReport
import com.example.data.util.MoneyUtil
import com.example.data.util.Validators
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LocalBrandPalette

@Composable
fun SettingsScreen(
    profile: BusinessProfile,
    auditLogs: List<AuditLog>,
    integrityReport: IntegrityReport?,
    lang: AppLanguage,
    theme: AppTheme,
    onChangeLang: (AppLanguage) -> Unit,
    onChangeTheme: (AppTheme) -> Unit,
    onSaveProfile: (Map<String, Any>) -> Unit,
    onVerifyBalances: () -> Unit,
    onOpenBackup: () -> Unit,
    onLogout: () -> Unit
) {
    val palette = LocalBrandPalette.current
    var businessName by remember(profile.businessName) { mutableStateOf(profile.businessName) }
    var ownerName by remember(profile.ownerName) { mutableStateOf(profile.ownerName) }
    var mobile by remember(profile.mobile) { mutableStateOf(profile.mobile) }
    var village by remember(profile.village) { mutableStateOf(profile.village) }
    var district by remember(profile.district) { mutableStateOf(profile.district) }
    var state by remember(profile.state) { mutableStateOf(profile.state) }
    var pinCode by remember(profile.pinCode) { mutableStateOf(profile.pinCode) }
    var address by remember(profile.address) { mutableStateOf(profile.address) }
    var pdfFooter by remember(profile.pdfFooterNote) { mutableStateOf(profile.pdfFooterNote) }
    var waTemplate by remember(profile.whatsappTemplate) { mutableStateOf(profile.whatsappTemplate) }

    LaunchedEffect(profile.businessName, profile.mobile, profile.village) {
        businessName = profile.businessName
        ownerName = profile.ownerName
        mobile = profile.mobile
        village = profile.village
        district = profile.district
        state = profile.state
        pinCode = profile.pinCode
        address = profile.address
        pdfFooter = profile.pdfFooterNote
        waTemplate = profile.whatsappTemplate
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(tr(lang, "settings"), style = MaterialTheme.typography.headlineMedium, color = palette.ink)
        }

        // Language & Appearance Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr(lang, "appPreferences"), style = MaterialTheme.typography.titleMedium, color = palette.ink)
                    Text(tr(lang, "languageLabel"), style = MaterialTheme.typography.labelMedium, color = palette.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLanguage.entries.forEach { l ->
                            FilterChip(
                                selected = lang == l,
                                onClick = { onChangeLang(l) },
                                label = { Text(l.displayName) },
                                modifier = Modifier.testTag("lang_chip_${l.code}")
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(if (theme == AppTheme.DARK) Icons.Rounded.DarkMode else Icons.Rounded.LightMode, contentDescription = null, tint = palette.forestPrimary)
                            Text(tr(lang, "darkMode"), style = MaterialTheme.typography.bodyMedium, color = palette.ink)
                        }
                        Switch(
                            checked = theme == AppTheme.DARK,
                            onCheckedChange = { onChangeTheme(if (it) AppTheme.DARK else AppTheme.LIGHT) },
                            modifier = Modifier.testTag("settings_dark_switch")
                        )
                    }
                }
            }
        }

        // Backup & Balance Verification Shortcut
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onOpenBackup,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("settings_open_backup")
                    ) {
                        Icon(Icons.Rounded.Cloud, contentDescription = null, tint = palette.forestPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(tr(lang, "driveBackupSettingsHeading"), color = palette.ink)
                    }
                    Button(
                        onClick = onVerifyBalances,
                        colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("settings_verify_balances")
                    ) {
                        Icon(Icons.Rounded.Verified, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(tr(lang, "recalculate"))
                    }
                    integrityReport?.let { rep ->
                        Text(
                            text = "${tr(lang, "allBalancesVerifiedPrefix")} ${rep.checkedWorkers} ${tr(lang, "allBalancesVerifiedSuffix")} (${rep.fixedCount} fixed)",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.credit
                        )
                    }
                }
            }
        }

        // Business Profile Form
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr(lang, "businessProfileHeading"), style = MaterialTheme.typography.titleMedium, color = palette.ink)
                    OutlinedTextField(value = businessName, onValueChange = { businessName = it }, label = { Text(tr(lang, "businessName")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = ownerName, onValueChange = { ownerName = it }, label = { Text("Owner Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = mobile, onValueChange = { mobile = it }, label = { Text(tr(lang, "businessMobile")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text(tr(lang, "businessAddress")) }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = village, onValueChange = { village = it }, label = { Text(tr(lang, "village")) }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = district, onValueChange = { district = it }, label = { Text(tr(lang, "district")) }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = state, onValueChange = { state = it }, label = { Text(tr(lang, "state")) }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = pinCode, onValueChange = { pinCode = it }, label = { Text(tr(lang, "pinCode")) }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = pdfFooter, onValueChange = { pdfFooter = it }, label = { Text("PDF Footer Note") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = waTemplate, onValueChange = { waTemplate = it }, label = { Text("WhatsApp Template") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            onSaveProfile(
                                mapOf(
                                    "businessName" to Validators.clip(businessName.ifBlank { "BHARAT TRADERS" }, Validators.MAX_BUSINESS_NAME),
                                    "ownerName" to Validators.clip(ownerName, Validators.MAX_OWNER_NAME),
                                    "mobile" to Validators.clip(mobile, Validators.MAX_MOBILE),
                                    "address" to Validators.clip(address, Validators.MAX_ADDRESS),
                                    "village" to Validators.clip(village, Validators.MAX_VILLAGE),
                                    "district" to Validators.clip(district, Validators.MAX_DISTRICT),
                                    "state" to Validators.clip(state, Validators.MAX_STATE),
                                    "pinCode" to Validators.clip(pinCode, Validators.MAX_PIN),
                                    "pdfFooterNote" to Validators.clip(pdfFooter, Validators.MAX_PDF_FOOTER),
                                    "whatsappTemplate" to Validators.clip(waTemplate, Validators.MAX_WHATSAPP_TEMPLATE)
                                )
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("settings_save_profile")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(tr(lang, "saveChanges"))
                    }
                }
            }
        }

        // Audit Log Viewer
        item {
            Text(tr(lang, "auditLogHeading"), style = MaterialTheme.typography.titleMedium, color = palette.ink)
        }
        items(auditLogs.take(25), key = { it.id }) { log ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(log.action, fontFamily = IbmPlexMonoFamily, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.forestPrimary)
                        Text(MoneyUtil.formatTimestamp(log.createdAt), style = MaterialTheme.typography.labelSmall, color = palette.subtle)
                    }
                    Text(log.summary, style = MaterialTheme.typography.bodySmall, color = palette.ink)
                }
            }
        }

        // Sign Out
        item {
            OutlinedButton(
                onClick = onLogout,
                border = BorderStroke(1.dp, palette.danger),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("settings_logout_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = palette.danger, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(tr(lang, "signOut").ifBlank { "Sign Out" }, color = palette.danger)
            }
        }
    }
}
