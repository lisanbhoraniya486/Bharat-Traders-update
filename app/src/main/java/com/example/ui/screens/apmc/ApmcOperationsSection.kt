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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.i18n.ApmcStrings
import com.example.data.model.ApmcSale
import com.example.data.model.AppLanguage
import com.example.data.model.Arrival
import com.example.data.model.ArrivalDraft
import com.example.data.model.Buyer
import com.example.data.model.CommissionType
import com.example.data.model.Commodity
import com.example.data.model.CommodityDraft
import com.example.data.model.Farmer
import com.example.data.model.SaleAllocationDraft
import com.example.data.model.SaleDraft
import com.example.data.model.WeightUnit
import com.example.data.util.ApmcMath
import com.example.data.util.MoneyUtil
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LocalBrandPalette

@Composable
fun CommoditiesSection(
    commodities: List<Commodity>,
    lang: AppLanguage,
    onBack: () -> Unit,
    onSave: (CommodityDraft, Commodity?, (Boolean, String?) -> Unit) -> Unit
) {
    val palette = LocalBrandPalette.current
    var showForm by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Commodity?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        ApmcSubHeader(
            title = ApmcStrings.tr(lang, "commodities"),
            subtitle = ApmcStrings.tr(lang, "commoditiesSubtitle"),
            onBack = onBack,
            lang = lang,
            trailing = {
                Button(
                    onClick = { editing = null; showForm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    modifier = Modifier.testTag("apmc_add_commodity_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(ApmcStrings.tr(lang, "addCommodity"))
                }
            }
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (commodities.isEmpty()) item { ApmcEmptyBox(ApmcStrings.tr(lang, "noRecordsYet")) }
            items(commodities, key = { it.id }) { c ->
                val ruleLabel = when (c.commissionTypeEnum) {
                    CommissionType.PERCENT -> "${ApmcMath.bpsToPercentString(c.commissionRateBps)}%"
                    CommissionType.FIXED_PER_UNIT -> "${MoneyUtil.formatINR(c.commissionFixedPaise)} / ${c.unitEnum.shortLabel}"
                    CommissionType.FIXED_PER_SALE -> "${MoneyUtil.formatINR(c.commissionFixedPaise)} / ${ApmcStrings.tr(lang, "perSale")}"
                }
                Surface(
                    onClick = { editing = c; showForm = true },
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                            Text("${c.code} · ${ApmcStrings.tr(lang, "defaultShort")} ${c.unitEnum.shortLabel} · ${ApmcStrings.tr(lang, "effShort")} ${c.effectiveFrom}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                        }
                        ApmcStatusPill(ruleLabel, positive = true, warn = true)
                    }
                }
            }
        }
    }

    if (showForm) {
        var name by remember(editing) { mutableStateOf(editing?.name ?: "") }
        var code by remember(editing) { mutableStateOf(editing?.code ?: "") }
        var unit by remember(editing) { mutableStateOf(editing?.unitEnum ?: WeightUnit.KG) }
        var commType by remember(editing) { mutableStateOf(editing?.commissionTypeEnum ?: CommissionType.PERCENT) }
        var pct by remember(editing) { mutableStateOf(editing?.let { ApmcMath.bpsToPercentString(it.commissionRateBps) } ?: "2") }
        var fixed by remember(editing) { mutableStateOf(editing?.let { MoneyUtil.paiseToEditableRupees(it.commissionFixedPaise) } ?: "0") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showForm = false },
            title = { Text(if (editing == null) ApmcStrings.tr(lang, "addCommodity") else ApmcStrings.tr(lang, "updateCommodity")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(name, { name = it }, label = { Text(ApmcStrings.tr(lang, "commodityNameReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(code, { code = it }, label = { Text(ApmcStrings.tr(lang, "codeOptional")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    ApmcDropdown(ApmcStrings.tr(lang, "defaultUnit"), WeightUnit.entries, unit, { it.shortLabel }, { unit = it })
                    ApmcDropdown(ApmcStrings.tr(lang, "commissionType"), CommissionType.entries, commType, { it.value }, { commType = it })
                    if (commType == CommissionType.PERCENT) {
                        OutlinedTextField(pct, { pct = it }, label = { Text(ApmcStrings.tr(lang, "commissionPctLabel")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    } else {
                        OutlinedTextField(fixed, { fixed = it }, label = { Text(ApmcStrings.tr(lang, "fixedCommissionLabel")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    if (err != null) Text(err!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSave(
                            CommodityDraft(editing?.id, name, code, unit, commType, pct, fixed, MoneyUtil.todayISO(), ApmcStrings.tr(lang, "updatedViaApp")),
                            editing
                        ) { ok, msg -> if (ok) showForm = false else err = msg }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) { Text(ApmcStrings.tr(lang, "save")) }
            },
            dismissButton = { TextButton(onClick = { showForm = false }) { Text(ApmcStrings.tr(lang, "cancel")) } }
        )
    }
}

@Composable
fun ArrivalsSection(
    arrivals: List<Arrival>,
    farmers: List<Farmer>,
    commodities: List<Commodity>,
    lang: AppLanguage,
    onBack: () -> Unit,
    onRecordArrival: (ArrivalDraft, (Boolean, String?) -> Unit) -> Unit,
    onCloseArrival: (Arrival) -> Unit
) {
    val palette = LocalBrandPalette.current
    var showForm by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        ApmcSubHeader(
            title = ApmcStrings.tr(lang, "arrivals"),
            subtitle = ApmcStrings.tr(lang, "lotsWithStock").replace("{n}", arrivals.count { it.remainingWeightGrams > 0 }.toString()),
            onBack = onBack,
            lang = lang,
            trailing = {
                Button(
                    onClick = { showForm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    modifier = Modifier.testTag("apmc_new_arrival_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(ApmcStrings.tr(lang, "newArrival"))
                }
            }
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (arrivals.isEmpty()) item { ApmcEmptyBox(ApmcStrings.tr(lang, "noRecordsYet")) }
            items(arrivals, key = { it.id }) { a ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${a.arrivalCode} · ${a.commodityName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                Text("${a.farmerName} · ${MoneyUtil.formatDateDDMMYYYY(a.date)} · ${a.bagCount} ${ApmcStrings.tr(lang, "bagsShort")}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            ApmcStatusPill(a.status, positive = a.status == "open" || a.status == "sold", warn = a.status == "partial")
                        }
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("${ApmcStrings.tr(lang, "netLabel")}: ${ApmcMath.formatWeight(a.netWeightGrams, a.unitEnum)}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            Text("${ApmcStrings.tr(lang, "soldLabel")}: ${ApmcMath.formatWeight(a.soldWeightGrams, a.unitEnum)}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            Text(
                                "${ApmcStrings.tr(lang, "leftLabel")}: ${ApmcMath.formatWeight(a.remainingWeightGrams, a.unitEnum)}",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold),
                                color = if (a.remainingWeightGrams > 0) palette.forestPrimary else palette.muted
                            )
                        }
                        if (a.status != "closed" && a.remainingWeightGrams == 0L) {
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { onCloseArrival(a) }) { Text(ApmcStrings.tr(lang, "closeLot")) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showForm) {
        val activeFarmers = farmers.filter { it.isActive }
        val activeComms = commodities.filter { it.isActive }
        var farmer by remember { mutableStateOf(activeFarmers.firstOrNull()) }
        var comm by remember { mutableStateOf(activeComms.firstOrNull()) }
        var unit by remember { mutableStateOf(comm?.unitEnum ?: WeightUnit.KG) }
        var bags by remember { mutableStateOf("0") }
        var gross by remember { mutableStateOf("") }
        var ded by remember { mutableStateOf("0") }
        var vehicle by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showForm = false },
            title = { Text(ApmcStrings.tr(lang, "newArrival")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (activeFarmers.isEmpty() || activeComms.isEmpty()) {
                        Text(ApmcStrings.tr(lang, "needFarmerCommodity"), color = palette.danger)
                    } else {
                        ApmcDropdown(ApmcStrings.tr(lang, "farmerReq"), activeFarmers, farmer, { "${it.fullName} (${it.village})" }, { farmer = it })
                        ApmcDropdown(ApmcStrings.tr(lang, "commodityReq"), activeComms, comm, { it.name }, { comm = it; unit = it.unitEnum })
                        ApmcDropdown(ApmcStrings.tr(lang, "unitLabel"), WeightUnit.entries, unit, { it.shortLabel }, { unit = it })
                        OutlinedTextField(bags, { bags = it }, label = { Text(ApmcStrings.tr(lang, "bagCount")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(gross, { gross = it }, label = { Text(ApmcStrings.tr(lang, "grossWeightLabel").replace("{u}", unit.shortLabel)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(ded, { ded = it }, label = { Text(ApmcStrings.tr(lang, "deductionWeightLabel").replace("{u}", unit.shortLabel)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(vehicle, { vehicle = it }, label = { Text(ApmcStrings.tr(lang, "vehicleNumber")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    if (err != null) Text(err!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    enabled = activeFarmers.isNotEmpty() && activeComms.isNotEmpty(),
                    onClick = {
                        onRecordArrival(
                            ArrivalDraft(
                                farmerId = farmer?.id ?: "",
                                commodityId = comm?.id ?: "",
                                date = MoneyUtil.todayISO(),
                                unit = unit,
                                bagCount = bags,
                                grossWeight = gross,
                                deductionWeight = ded,
                                vehicleNumber = vehicle
                            )
                        ) { ok, msg -> if (ok) showForm = false else err = msg }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) { Text(ApmcStrings.tr(lang, "saveArrival")) }
            },
            dismissButton = { TextButton(onClick = { showForm = false }) { Text(ApmcStrings.tr(lang, "cancel")) } }
        )
    }
}

@Composable
fun SalesSection(
    sales: List<ApmcSale>,
    arrivals: List<Arrival>,
    buyers: List<Buyer>,
    commodities: List<Commodity>,
    lang: AppLanguage,
    onBack: () -> Unit,
    onRecordSale: (SaleDraft, (Boolean, String?) -> Unit) -> Unit,
    onReverseSale: (ApmcSale, String) -> Unit
) {
    val palette = LocalBrandPalette.current
    var showForm by remember { mutableStateOf(false) }
    var reversingSale by remember { mutableStateOf<ApmcSale?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        ApmcSubHeader(
            title = ApmcStrings.tr(lang, "sales"),
            subtitle = ApmcStrings.tr(lang, "activeSalesCount").replace("{n}", sales.count { !it.isReversed }.toString()),
            onBack = onBack,
            lang = lang,
            trailing = {
                Button(
                    onClick = { showForm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    modifier = Modifier.testTag("apmc_new_sale_btn")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(ApmcStrings.tr(lang, "newSale"))
                }
            }
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (sales.isEmpty()) item { ApmcEmptyBox(ApmcStrings.tr(lang, "noRecordsYet")) }
            items(sales, key = { it.id }) { s ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${s.saleCode} · ${s.commodityName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                Text("${s.farmerName} · ${ApmcStrings.tr(lang, "lotShort")} ${s.arrivalCode} · ${MoneyUtil.formatDateDDMMYYYY(s.date)}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            ApmcStatusPill(s.status, positive = !s.isReversed)
                        }
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("${ApmcStrings.tr(lang, "grossLabel")}: ${MoneyUtil.formatINR(s.grossSalePaise)}", style = MaterialTheme.typography.bodySmall, color = palette.ink)
                            Text("${ApmcStrings.tr(lang, "commShort")}: ${MoneyUtil.formatINR(s.commissionPaise)}", style = MaterialTheme.typography.bodySmall, color = palette.goldText)
                            Text("${ApmcStrings.tr(lang, "netLabel")}: ${MoneyUtil.formatINR(s.netFarmerPayablePaise)}", style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold), color = palette.forestPrimary)
                        }
                        if (!s.isReversed) {
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { reversingSale = s }) {
                                    Icon(Icons.Rounded.Undo, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(ApmcStrings.tr(lang, "reverse"), color = palette.danger)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    reversingSale?.let { s ->
        ApmcReasonDialog(
            title = ApmcStrings.tr(lang, "reverseSaleTitle").replace("{code}", s.saleCode),
            confirmLabel = ApmcStrings.tr(lang, "reverseSaleConfirm"),
            lang = lang,
            onDismiss = { reversingSale = null },
            onConfirm = { reason ->
                onReverseSale(s, reason)
                reversingSale = null
            }
        )
    }

    if (showForm) {
        val openLots = arrivals.filter { it.status != "closed" && it.remainingWeightGrams > 0L }
        val activeBuyers = buyers.filter { it.isActive }
        var lot by remember { mutableStateOf(openLots.firstOrNull()) }
        var rows by remember { mutableStateOf(listOf(SaleAllocationDraft(buyerId = activeBuyers.firstOrNull()?.id ?: "", dueDate = ApmcMath.addDaysToISO(MoneyUtil.todayISO(), 7)))) }
        var otherDed by remember { mutableStateOf("0") }
        var err by remember { mutableStateOf<String?>(null) }

        val unit = lot?.unitEnum ?: WeightUnit.KG
        val previewGross = rows.sumOf { r ->
            val q = ApmcMath.parseWeightToGrams(r.quantity, unit) ?: 0L
            val rt = MoneyUtil.parseRupeesToPaise(r.rate) ?: 0L
            ApmcMath.computeLineGrossPaise(q, rt, unit)
        }
        val previewQty = rows.sumOf { ApmcMath.parseWeightToGrams(it.quantity, unit) ?: 0L }
        val commRule = lot?.let { l -> commodities.firstOrNull { it.id == l.commodityId } }?.let { ApmcMath.resolveCommissionRuleForDate(it, MoneyUtil.todayISO()) }
        val previewComm = if (commRule != null) ApmcMath.computeCommissionPaise(previewGross, previewQty, unit, commRule.commissionType, commRule.rateBps, commRule.fixedPaise) else 0L

        AlertDialog(
            onDismissRequest = { showForm = false },
            title = { Text(ApmcStrings.tr(lang, "newSale")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (openLots.isEmpty() || activeBuyers.isEmpty()) {
                        Text(ApmcStrings.tr(lang, "needLotBuyer"), color = palette.danger)
                    } else {
                        ApmcDropdown(ApmcStrings.tr(lang, "arrivalLotReq"), openLots, lot, { "${it.arrivalCode} · ${it.commodityName} (${ApmcMath.formatWeight(it.remainingWeightGrams, it.unitEnum)} ${ApmcStrings.tr(lang, "leftLabel")})" }, { lot = it })
                        rows.forEachIndexed { idx, row ->
                            val selectedBuyer = activeBuyers.firstOrNull { it.id == row.buyerId }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(ApmcStrings.tr(lang, "buyerNumber").replace("{n}", (idx + 1).toString()), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                if (rows.size > 1) {
                                    IconButton(onClick = { rows = rows.toMutableList().also { it.removeAt(idx) } }) {
                                        Icon(Icons.Rounded.Close, contentDescription = ApmcStrings.tr(lang, "removeBuyerRow"))
                                    }
                                }
                            }
                            ApmcDropdown(ApmcStrings.tr(lang, "buyerReq"), activeBuyers, selectedBuyer, { "${it.businessName} (${it.village})" }, { b ->
                                rows = rows.toMutableList().also { it[idx] = row.copy(buyerId = b.id) }
                            })
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    row.quantity,
                                    { q -> rows = rows.toMutableList().also { it[idx] = row.copy(quantity = q) } },
                                    label = { Text(ApmcStrings.tr(lang, "qtyLabel").replace("{u}", unit.shortLabel)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    row.rate,
                                    { rt -> rows = rows.toMutableList().also { it[idx] = row.copy(rate = rt) } },
                                    label = { Text(ApmcStrings.tr(lang, "ratePerUnitLabel").replace("{u}", unit.shortLabel)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        TextButton(onClick = {
                            rows = rows + SaleAllocationDraft(buyerId = activeBuyers.firstOrNull()?.id ?: "", dueDate = ApmcMath.addDaysToISO(MoneyUtil.todayISO(), 7))
                        }) { Text(ApmcStrings.tr(lang, "addBuyerAllocation")) }
                        OutlinedTextField(otherDed, { otherDed = it }, label = { Text(ApmcStrings.tr(lang, "otherDeductionsLabel")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        HorizontalDivider()
                        Text("${ApmcStrings.tr(lang, "grossLabel")}: ${MoneyUtil.formatINR(previewGross)} · ${ApmcStrings.tr(lang, "estCommLabel")}: ${MoneyUtil.formatINR(previewComm)}", style = MaterialTheme.typography.labelLarge, color = palette.forestPrimary)
                    }
                    if (err != null) Text(err!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    enabled = openLots.isNotEmpty() && activeBuyers.isNotEmpty(),
                    onClick = {
                        onRecordSale(
                            SaleDraft(
                                arrivalId = lot?.id ?: "",
                                date = MoneyUtil.todayISO(),
                                unit = unit,
                                allocations = rows,
                                otherDeductions = otherDed,
                                idempotencyKey = MoneyUtil.generateSafeId("sale")
                            )
                        ) { ok, msg -> if (ok) showForm = false else err = msg }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) { Text(ApmcStrings.tr(lang, "postSale")) }
            },
            dismissButton = { TextButton(onClick = { showForm = false }) { Text(ApmcStrings.tr(lang, "cancel")) } }
        )
    }
}
