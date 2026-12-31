package com.example.ui.screens.apmc

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import com.example.data.export.ApmcPdfGenerator
import com.example.data.export.ExportService
import com.example.data.i18n.ApmcStrings
import com.example.data.model.ApmcSale
import com.example.data.model.AppLanguage
import com.example.data.model.BusinessProfile
import com.example.data.model.Buyer
import com.example.data.model.BuyerDraft
import com.example.data.model.BuyerPayment
import com.example.data.model.Farmer
import com.example.data.model.FarmerDraft
import com.example.data.model.FarmerPayment
import com.example.data.model.SaleAllocation
import com.example.data.model.WeightUnit
import com.example.data.util.ApmcMath
import com.example.data.util.MoneyUtil
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LocalBrandPalette

@Composable
fun FarmersSection(
    farmers: List<Farmer>,
    sales: List<ApmcSale>,
    farmerPayments: List<FarmerPayment>,
    profile: BusinessProfile,
    lang: AppLanguage,
    onBack: () -> Unit,
    onSave: (FarmerDraft, (Boolean, String?) -> Unit) -> Unit,
    onToggleStatus: (Farmer) -> Unit
) {
    val palette = LocalBrandPalette.current
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Farmer?>(null) }
    var showForm by remember { mutableStateOf(false) }

    val filtered = remember(farmers, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) farmers
        else farmers.filter {
            it.fullName.lowercase().contains(q) || it.village.lowercase().contains(q) ||
                it.mobile.contains(q) || it.farmerCode.lowercase().contains(q)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ApmcSubHeader(
            title = ApmcStrings.tr(lang, "farmers"),
            subtitle = ApmcStrings.tr(lang, "totalSeparateWorkers").replace("{n}", farmers.size.toString()),
            onBack = onBack,
            lang = lang,
            trailing = {
                Button(
                    onClick = { editing = null; showForm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    modifier = Modifier.testTag("apmc_add_farmer_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(ApmcStrings.tr(lang, "addFarmer"))
                }
            }
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            placeholder = { Text(ApmcStrings.tr(lang, "searchFarmerHint")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("apmc_farmer_search")
        )
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (filtered.isEmpty()) {
                item { ApmcEmptyBox(ApmcStrings.tr(lang, "noRecordsYet")) }
            }
            items(filtered, key = { it.id }) { f ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth().testTag("apmc_farmer_card_${f.id}")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(f.fullName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                Text("${f.farmerCode} · ${f.village}${if (f.mobile.isNotBlank()) " · ${f.mobile}" else ""}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            ApmcStatusPill(f.status, positive = f.isActive)
                        }
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("${ApmcStrings.tr(lang, "arrivedLabel")}: ${ApmcMath.formatWeight(f.totalArrivedGrams, WeightUnit.KG)}", style = MaterialTheme.typography.labelSmall, color = palette.muted)
                            Text(
                                "${ApmcStrings.tr(lang, "payableLabel")}: ${MoneyUtil.formatINR(f.outstandingPayablePaise)}",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold),
                                color = if (f.outstandingPayablePaise > 0) palette.danger else palette.credit
                            )
                        }
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = {
                                val file = ApmcPdfGenerator.generateFarmerStatementPdf(context, profile, f, sales, farmerPayments, lang)
                                ExportService.shareFile(context, file, "application/pdf", ApmcStrings.tr(lang, "shareFarmerPdf"))
                            }) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = ApmcStrings.tr(lang, "exportFarmerPdfDesc"), tint = palette.forestPrimary)
                            }
                            IconButton(onClick = { editing = f; showForm = true }) {
                                Icon(Icons.Rounded.Edit, contentDescription = ApmcStrings.tr(lang, "editFarmer"), tint = palette.forestPrimary)
                            }
                            IconButton(onClick = { onToggleStatus(f) }) {
                                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = ApmcStrings.tr(lang, "toggleStatusDesc"), tint = if (f.isActive) palette.danger else palette.credit)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showForm) {
        var name by remember(editing) { mutableStateOf(editing?.fullName ?: "") }
        var father by remember(editing) { mutableStateOf(editing?.fatherName ?: "") }
        var village by remember(editing) { mutableStateOf(editing?.village ?: "") }
        var mobile by remember(editing) { mutableStateOf(editing?.mobile ?: "") }
        var address by remember(editing) { mutableStateOf(editing?.address ?: "") }
        var notes by remember(editing) { mutableStateOf(editing?.notes ?: "") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showForm = false },
            title = { Text(if (editing == null) ApmcStrings.tr(lang, "addFarmer") else ApmcStrings.tr(lang, "editFarmer")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(name, { name = it }, label = { Text(ApmcStrings.tr(lang, "fullNameReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("farmer_name_input"))
                    OutlinedTextField(father, { father = it }, label = { Text(ApmcStrings.tr(lang, "fatherName")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(village, { village = it }, label = { Text(ApmcStrings.tr(lang, "villageReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("farmer_village_input"))
                    OutlinedTextField(mobile, { mobile = it }, label = { Text(ApmcStrings.tr(lang, "mobile")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(address, { address = it }, label = { Text(ApmcStrings.tr(lang, "address")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(notes, { notes = it }, label = { Text(ApmcStrings.tr(lang, "notes")) }, modifier = Modifier.fillMaxWidth())
                    if (err != null) Text(err!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSave(
                            FarmerDraft(
                                id = editing?.id,
                                fullName = name,
                                fatherName = father,
                                village = village,
                                mobile = mobile,
                                address = address,
                                notes = notes,
                                status = editing?.status ?: "active"
                            )
                        ) { ok, msg -> if (ok) showForm = false else err = msg }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    modifier = Modifier.testTag("farmer_save_btn")
                ) { Text(ApmcStrings.tr(lang, "save")) }
            },
            dismissButton = { TextButton(onClick = { showForm = false }) { Text(ApmcStrings.tr(lang, "cancel")) } }
        )
    }
}

@Composable
fun BuyersSection(
    buyers: List<Buyer>,
    allocations: List<SaleAllocation>,
    buyerPayments: List<BuyerPayment>,
    profile: BusinessProfile,
    lang: AppLanguage,
    onBack: () -> Unit,
    onSave: (BuyerDraft, (Boolean, String?) -> Unit) -> Unit,
    onToggleStatus: (Buyer) -> Unit
) {
    val palette = LocalBrandPalette.current
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Buyer?>(null) }
    var showForm by remember { mutableStateOf(false) }

    val filtered = remember(buyers, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) buyers
        else buyers.filter {
            it.businessName.lowercase().contains(q) || it.ownerName.lowercase().contains(q) ||
                it.village.lowercase().contains(q) || it.buyerCode.lowercase().contains(q) || it.mobile.contains(q)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ApmcSubHeader(
            title = ApmcStrings.tr(lang, "buyers"),
            subtitle = ApmcStrings.tr(lang, "totalSeparateWorkers").replace("{n}", buyers.size.toString()),
            onBack = onBack,
            lang = lang,
            trailing = {
                Button(
                    onClick = { editing = null; showForm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    modifier = Modifier.testTag("apmc_add_buyer_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(ApmcStrings.tr(lang, "addBuyer"))
                }
            }
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            placeholder = { Text(ApmcStrings.tr(lang, "searchBuyerHint")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("apmc_buyer_search")
        )
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (filtered.isEmpty()) {
                item { ApmcEmptyBox(ApmcStrings.tr(lang, "noRecordsYet")) }
            }
            items(filtered, key = { it.id }) { b ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth().testTag("apmc_buyer_card_${b.id}")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(b.businessName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                Text("${b.buyerCode} · ${b.ownerName} · ${b.village}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            ApmcStatusPill(b.status, positive = b.isActive)
                        }
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("${ApmcStrings.tr(lang, "purchasedLabel")}: ${ApmcMath.formatWeight(b.totalPurchasedGrams, WeightUnit.KG)}", style = MaterialTheme.typography.labelSmall, color = palette.muted)
                            Text(
                                "${ApmcStrings.tr(lang, "receivableLabel")}: ${MoneyUtil.formatINR(b.outstandingReceivablePaise)}",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold),
                                color = if (b.outstandingReceivablePaise > 0) palette.goldText else palette.credit
                            )
                        }
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = {
                                val file = ApmcPdfGenerator.generateBuyerStatementPdf(context, profile, b, allocations, buyerPayments, lang)
                                ExportService.shareFile(context, file, "application/pdf", ApmcStrings.tr(lang, "shareBuyerPdf"))
                            }) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = ApmcStrings.tr(lang, "exportBuyerPdfDesc"), tint = palette.forestPrimary)
                            }
                            IconButton(onClick = { editing = b; showForm = true }) {
                                Icon(Icons.Rounded.Edit, contentDescription = ApmcStrings.tr(lang, "editBuyer"), tint = palette.forestPrimary)
                            }
                            IconButton(onClick = { onToggleStatus(b) }) {
                                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = ApmcStrings.tr(lang, "toggleStatusDesc"), tint = if (b.isActive) palette.danger else palette.credit)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showForm) {
        var bName by remember(editing) { mutableStateOf(editing?.businessName ?: "") }
        var oName by remember(editing) { mutableStateOf(editing?.ownerName ?: "") }
        var village by remember(editing) { mutableStateOf(editing?.village ?: "") }
        var mobile by remember(editing) { mutableStateOf(editing?.mobile ?: "") }
        var gstin by remember(editing) { mutableStateOf(editing?.gstin ?: "") }
        var notes by remember(editing) { mutableStateOf(editing?.notes ?: "") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showForm = false },
            title = { Text(if (editing == null) ApmcStrings.tr(lang, "addBuyer") else ApmcStrings.tr(lang, "editBuyer")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(bName, { bName = it }, label = { Text(ApmcStrings.tr(lang, "businessNameReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("buyer_name_input"))
                    OutlinedTextField(oName, { oName = it }, label = { Text(ApmcStrings.tr(lang, "ownerName")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(village, { village = it }, label = { Text(ApmcStrings.tr(lang, "villageCityReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("buyer_village_input"))
                    OutlinedTextField(mobile, { mobile = it }, label = { Text(ApmcStrings.tr(lang, "mobile")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(gstin, { gstin = it }, label = { Text(ApmcStrings.tr(lang, "gstin")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(notes, { notes = it }, label = { Text(ApmcStrings.tr(lang, "notes")) }, modifier = Modifier.fillMaxWidth())
                    if (err != null) Text(err!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSave(
                            BuyerDraft(
                                id = editing?.id,
                                businessName = bName,
                                ownerName = oName,
                                village = village,
                                mobile = mobile,
                                gstin = gstin,
                                notes = notes,
                                status = editing?.status ?: "active"
                            )
                        ) { ok, msg -> if (ok) showForm = false else err = msg }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    modifier = Modifier.testTag("buyer_save_btn")
                ) { Text(ApmcStrings.tr(lang, "save")) }
            },
            dismissButton = { TextButton(onClick = { showForm = false }) { Text(ApmcStrings.tr(lang, "cancel")) } }
        )
    }
}
