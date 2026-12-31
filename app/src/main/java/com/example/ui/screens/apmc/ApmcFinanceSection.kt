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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.i18n.ApmcStrings
import com.example.data.model.AccountingEntry
import com.example.data.model.ApmcPaymentMethod
import com.example.data.model.ApmcReconciliationReport
import com.example.data.model.AppLanguage
import com.example.data.model.Buyer
import com.example.data.model.BuyerPayment
import com.example.data.model.CashBankAccount
import com.example.data.model.CashBankAccountDraft
import com.example.data.model.CashBankAccountType
import com.example.data.model.ExpenseKind
import com.example.data.model.ExpenseRecord
import com.example.data.model.Farmer
import com.example.data.model.FarmerPayment
import com.example.data.util.ApmcMath
import com.example.data.util.MoneyUtil
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LocalBrandPalette

@Composable
fun FarmerPaymentsSection(
    payments: List<FarmerPayment>,
    farmers: List<Farmer>,
    accounts: List<CashBankAccount>,
    lang: AppLanguage,
    onBack: () -> Unit,
    onPay: (String, String, Long, String, ApmcPaymentMethod, Boolean, String, (Boolean, String?) -> Unit) -> Unit,
    onReverse: (FarmerPayment, String) -> Unit
) {
    val palette = LocalBrandPalette.current
    var showForm by remember { mutableStateOf(false) }
    var reversing by remember { mutableStateOf<FarmerPayment?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        ApmcSubHeader(
            title = ApmcStrings.tr(lang, "farmerPayments"),
            subtitle = ApmcStrings.tr(lang, "activePayoutsCount").replace("{n}", payments.count { !it.isReversed }.toString()),
            onBack = onBack,
            lang = lang,
            trailing = {
                Button(
                    onClick = { showForm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(ApmcStrings.tr(lang, "payFarmer"))
                }
            }
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (payments.isEmpty()) item { ApmcEmptyBox(ApmcStrings.tr(lang, "noRecordsYet")) }
            items(payments, key = { it.id }) { p ->
                Surface(shape = RoundedCornerShape(14.dp), color = palette.surface, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${p.paymentCode} · ${p.farmerName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                Text("${MoneyUtil.formatDateDDMMYYYY(p.date)} · ${p.accountName} · ${p.paymentMethod}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            Text(MoneyUtil.formatINR(p.amountPaise), style = MaterialTheme.typography.titleSmall.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold), color = palette.danger)
                        }
                        if (!p.isReversed) {
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { reversing = p }) {
                                    Icon(Icons.Rounded.Undo, contentDescription = null)
                                    Text(ApmcStrings.tr(lang, "reverse"), color = palette.danger)
                                }
                            }
                        } else {
                            ApmcStatusPill(ApmcStrings.tr(lang, "reversed"), positive = false)
                        }
                    }
                }
            }
        }
    }

    reversing?.let { p ->
        ApmcReasonDialog(ApmcStrings.tr(lang, "reverseCodeTitle").replace("{code}", p.paymentCode), ApmcStrings.tr(lang, "reverse"), lang = lang, onDismiss = { reversing = null }) { reason -> onReverse(p, reason); reversing = null }
    }

    if (showForm) {
        val activeFarmers = farmers.filter { it.isActive }
        val activeAccs = accounts.filter { it.isActive }
        var farmer by remember { mutableStateOf(activeFarmers.firstOrNull()) }
        var acc by remember { mutableStateOf(activeAccs.firstOrNull()) }
        var method by remember { mutableStateOf(ApmcPaymentMethod.CASH) }
        var amount by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showForm = false },
            title = { Text(ApmcStrings.tr(lang, "payFarmer")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (activeFarmers.isEmpty() || activeAccs.isEmpty()) {
                        Text(ApmcStrings.tr(lang, "needFarmerAccount"), color = palette.danger)
                    } else {
                        ApmcDropdown(ApmcStrings.tr(lang, "farmerReq"), activeFarmers, farmer, { "${it.fullName} (${ApmcStrings.tr(lang, "dueShort")} ${MoneyUtil.formatINR(it.outstandingPayablePaise)})" }, { farmer = it })
                        ApmcDropdown(ApmcStrings.tr(lang, "paidFromAccountReq"), activeAccs, acc, { "${it.name} (${MoneyUtil.formatINR(it.currentBalancePaise)})" }, { acc = it })
                        ApmcDropdown(ApmcStrings.tr(lang, "paymentMethod"), ApmcPaymentMethod.entries, method, { it.value }, { method = it })
                        OutlinedTextField(amount, { amount = it }, label = { Text(ApmcStrings.tr(lang, "amountInrReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(notes, { notes = it }, label = { Text(ApmcStrings.tr(lang, "notes")) }, modifier = Modifier.fillMaxWidth())
                    }
                    if (err != null) Text(err!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    enabled = activeFarmers.isNotEmpty() && activeAccs.isNotEmpty(),
                    onClick = {
                        val paise = MoneyUtil.parseRupeesToPaise(amount)
                        if (paise == null || paise <= 0L) {
                            err = ApmcStrings.tr(lang, "invalidPositiveAmount")
                        } else {
                            onPay(farmer!!.id, acc!!.id, paise, MoneyUtil.todayISO(), method, false, notes) { ok, msg ->
                                if (ok) showForm = false else err = msg
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) { Text(ApmcStrings.tr(lang, "recordPayout")) }
            },
            dismissButton = { TextButton(onClick = { showForm = false }) { Text(ApmcStrings.tr(lang, "cancel")) } }
        )
    }
}

@Composable
fun BuyerCollectionsSection(
    payments: List<BuyerPayment>,
    buyers: List<Buyer>,
    accounts: List<CashBankAccount>,
    lang: AppLanguage,
    onBack: () -> Unit,
    onCollect: (String, String, Long, String, ApmcPaymentMethod, String, (Boolean, String?) -> Unit) -> Unit,
    onReverse: (BuyerPayment, String) -> Unit
) {
    val palette = LocalBrandPalette.current
    var showForm by remember { mutableStateOf(false) }
    var reversing by remember { mutableStateOf<BuyerPayment?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        ApmcSubHeader(
            title = ApmcStrings.tr(lang, "buyerCollections"),
            subtitle = ApmcStrings.tr(lang, "buyerCollectionsSubtitle"),
            onBack = onBack,
            lang = lang,
            trailing = {
                Button(
                    onClick = { showForm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(ApmcStrings.tr(lang, "collectBuyer"))
                }
            }
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (payments.isEmpty()) item { ApmcEmptyBox(ApmcStrings.tr(lang, "noRecordsYet")) }
            items(payments, key = { it.id }) { p ->
                Surface(shape = RoundedCornerShape(14.dp), color = palette.surface, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${p.paymentCode} · ${p.buyerBusinessName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                Text("${MoneyUtil.formatDateDDMMYYYY(p.date)} · ${p.accountName} · ${p.paymentMethod}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            Text(MoneyUtil.formatINR(p.amountPaise), style = MaterialTheme.typography.titleSmall.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold), color = palette.credit)
                        }
                        if (!p.isReversed) {
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { reversing = p }) {
                                    Icon(Icons.Rounded.Undo, contentDescription = null)
                                    Text(ApmcStrings.tr(lang, "reverse"), color = palette.danger)
                                }
                            }
                        } else {
                            ApmcStatusPill(ApmcStrings.tr(lang, "reversed"), positive = false)
                        }
                    }
                }
            }
        }
    }

    reversing?.let { p ->
        ApmcReasonDialog(ApmcStrings.tr(lang, "reverseCodeTitle").replace("{code}", p.paymentCode), ApmcStrings.tr(lang, "reverse"), lang = lang, onDismiss = { reversing = null }) { reason -> onReverse(p, reason); reversing = null }
    }

    if (showForm) {
        val activeBuyers = buyers.filter { it.isActive }
        val activeAccs = accounts.filter { it.isActive }
        var buyer by remember { mutableStateOf(activeBuyers.firstOrNull()) }
        var acc by remember { mutableStateOf(activeAccs.firstOrNull()) }
        var method by remember { mutableStateOf(ApmcPaymentMethod.CASH) }
        var amount by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showForm = false },
            title = { Text(ApmcStrings.tr(lang, "collectBuyer")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (activeBuyers.isEmpty() || activeAccs.isEmpty()) {
                        Text(ApmcStrings.tr(lang, "needBuyerAccount"), color = palette.danger)
                    } else {
                        ApmcDropdown(ApmcStrings.tr(lang, "buyerReq"), activeBuyers, buyer, { "${it.businessName} (${ApmcStrings.tr(lang, "dueShort")} ${MoneyUtil.formatINR(it.outstandingReceivablePaise)})" }, { buyer = it })
                        ApmcDropdown(ApmcStrings.tr(lang, "receivedIntoAccountReq"), activeAccs, acc, { it.name }, { acc = it })
                        ApmcDropdown(ApmcStrings.tr(lang, "paymentMethod"), ApmcPaymentMethod.entries, method, { it.value }, { method = it })
                        OutlinedTextField(amount, { amount = it }, label = { Text(ApmcStrings.tr(lang, "amountInrReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(notes, { notes = it }, label = { Text(ApmcStrings.tr(lang, "notes")) }, modifier = Modifier.fillMaxWidth())
                    }
                    if (err != null) Text(err!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    enabled = activeBuyers.isNotEmpty() && activeAccs.isNotEmpty(),
                    onClick = {
                        val paise = MoneyUtil.parseRupeesToPaise(amount)
                        if (paise == null || paise <= 0L) {
                            err = ApmcStrings.tr(lang, "invalidPositiveAmount")
                        } else {
                            onCollect(buyer!!.id, acc!!.id, paise, MoneyUtil.todayISO(), method, notes) { ok, msg ->
                                if (ok) showForm = false else err = msg
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) { Text(ApmcStrings.tr(lang, "recordCollection")) }
            },
            dismissButton = { TextButton(onClick = { showForm = false }) { Text(ApmcStrings.tr(lang, "cancel")) } }
        )
    }
}

@Composable
fun ExpensesAccountsSection(
    accounts: List<CashBankAccount>,
    expenses: List<ExpenseRecord>,
    lang: AppLanguage,
    onBack: () -> Unit,
    onSaveAccount: (CashBankAccountDraft, (Boolean, String?) -> Unit) -> Unit,
    onRecordExpense: (ExpenseKind, String, String, Long, String, ApmcPaymentMethod, String, (Boolean, String?) -> Unit) -> Unit,
    onReverseExpense: (ExpenseRecord, String) -> Unit
) {
    val palette = LocalBrandPalette.current
    var showAccForm by remember { mutableStateOf(false) }
    var showExpForm by remember { mutableStateOf(false) }
    var reversing by remember { mutableStateOf<ExpenseRecord?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        ApmcSubHeader(
            title = ApmcStrings.tr(lang, "expensesAccounts"),
            subtitle = ApmcStrings.tr(lang, "accountsEntriesSubtitle")
                .replace("{a}", accounts.size.toString())
                .replace("{e}", expenses.count { !it.isReversed }.toString()),
            onBack = onBack,
            lang = lang
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { showAccForm = true }, colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300), modifier = Modifier.weight(1f)) {
                        Text(ApmcStrings.tr(lang, "addAccount"))
                    }
                    Button(onClick = { showExpForm = true }, colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300), modifier = Modifier.weight(1f)) {
                        Text(ApmcStrings.tr(lang, "expenseIncomeShort"))
                    }
                }
            }
            item { Text(ApmcStrings.tr(lang, "cashBankUpiTitle"), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink) }
            if (accounts.isEmpty()) item { ApmcEmptyBox(ApmcStrings.tr(lang, "noAccountsYet")) }
            items(accounts, key = { it.id }) { a ->
                Surface(shape = RoundedCornerShape(14.dp), color = palette.surface, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(a.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                            Text("${a.accountCode} · ${a.accountType.uppercase()}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                        }
                        Text(MoneyUtil.formatINR(a.currentBalancePaise), style = MaterialTheme.typography.titleSmall.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold), color = palette.forestPrimary)
                    }
                }
            }
            item { Spacer(Modifier.height(6.dp)); Text(ApmcStrings.tr(lang, "expensesOtherIncomeTitle"), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink) }
            if (expenses.isEmpty()) item { ApmcEmptyBox(ApmcStrings.tr(lang, "noRecordsYet")) }
            items(expenses, key = { it.id }) { e ->
                Surface(shape = RoundedCornerShape(14.dp), color = palette.surface, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${e.expenseCode} · ${e.category}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                Text("${e.description} · ${e.accountName}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            Text(
                                "${if (e.kindEnum == ExpenseKind.EXPENSE) "-" else "+"}${MoneyUtil.formatINR(e.amountPaise)}",
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold),
                                color = if (e.kindEnum == ExpenseKind.EXPENSE) palette.danger else palette.credit
                            )
                        }
                        if (!e.isReversed) {
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { reversing = e }) { Text(ApmcStrings.tr(lang, "reverse"), color = palette.danger) }
                            }
                        } else ApmcStatusPill(ApmcStrings.tr(lang, "reversed"), positive = false)
                    }
                }
            }
        }
    }

    reversing?.let { e ->
        ApmcReasonDialog(ApmcStrings.tr(lang, "reverseCodeTitle").replace("{code}", e.expenseCode), ApmcStrings.tr(lang, "reverse"), lang = lang, onDismiss = { reversing = null }) { r -> onReverseExpense(e, r); reversing = null }
    }

    if (showAccForm) {
        var name by remember { mutableStateOf("") }
        var type by remember { mutableStateOf(CashBankAccountType.CASH) }
        var openBal by remember { mutableStateOf("0") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showAccForm = false },
            title = { Text(ApmcStrings.tr(lang, "addAccount")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(ApmcStrings.tr(lang, "accountNameReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    ApmcDropdown(ApmcStrings.tr(lang, "typeLabel"), CashBankAccountType.entries, type, { it.value.uppercase() }, { type = it })
                    OutlinedTextField(openBal, { openBal = it }, label = { Text(ApmcStrings.tr(lang, "openingBalanceLabel")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (err != null) Text(err!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    onClick = { onSaveAccount(CashBankAccountDraft(name = name, accountType = type, openingBalance = openBal)) { ok, msg -> if (ok) showAccForm = false else err = msg } },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) { Text(ApmcStrings.tr(lang, "save")) }
            },
            dismissButton = { TextButton(onClick = { showAccForm = false }) { Text(ApmcStrings.tr(lang, "cancel")) } }
        )
    }

    if (showExpForm) {
        val activeAccs = accounts.filter { it.isActive }
        var kind by remember { mutableStateOf(ExpenseKind.EXPENSE) }
        var category by remember { mutableStateOf(ApmcStrings.tr(lang, "defaultExpenseCategory")) }
        var acc by remember { mutableStateOf(activeAccs.firstOrNull()) }
        var amount by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showExpForm = false },
            title = { Text(ApmcStrings.tr(lang, "addExpense")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activeAccs.isEmpty()) Text(ApmcStrings.tr(lang, "needAccountFirst"), color = palette.danger)
                    else {
                        ApmcDropdown(ApmcStrings.tr(lang, "kindLabel"), ExpenseKind.entries, kind, { it.value }, { kind = it })
                        ApmcDropdown(ApmcStrings.tr(lang, "accountReq"), activeAccs, acc, { it.name }, { acc = it })
                        OutlinedTextField(category, { category = it }, label = { Text(ApmcStrings.tr(lang, "categoryReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(amount, { amount = it }, label = { Text(ApmcStrings.tr(lang, "amountInrReq")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(desc, { desc = it }, label = { Text(ApmcStrings.tr(lang, "descriptionReq")) }, modifier = Modifier.fillMaxWidth())
                    }
                    if (err != null) Text(err!!, color = palette.danger, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    enabled = activeAccs.isNotEmpty(),
                    onClick = {
                        val paise = MoneyUtil.parseRupeesToPaise(amount)
                        if (paise == null || paise <= 0L) err = ApmcStrings.tr(lang, "invalidPositiveAmount")
                        else onRecordExpense(kind, category, acc!!.id, paise, MoneyUtil.todayISO(), ApmcPaymentMethod.CASH, desc) { ok, msg ->
                            if (ok) showExpForm = false else err = msg
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) { Text(ApmcStrings.tr(lang, "save")) }
            },
            dismissButton = { TextButton(onClick = { showExpForm = false }) { Text(ApmcStrings.tr(lang, "cancel")) } }
        )
    }
}

@Composable
fun AccountingReportsSection(
    entries: List<AccountingEntry>,
    accounts: List<CashBankAccount>,
    lastRecon: ApmcReconciliationReport?,
    lang: AppLanguage,
    onBack: () -> Unit,
    onRunReconciliation: () -> Unit
) {
    val palette = LocalBrandPalette.current
    val trial = remember(entries, accounts) { ApmcMath.computeTrialBalance(entries, accounts) }
    val pnl = remember(entries) { ApmcMath.computeProfitAndLoss(entries) }

    Column(modifier = Modifier.fillMaxSize()) {
        ApmcSubHeader(
            title = ApmcStrings.tr(lang, "accountingReports"),
            subtitle = ApmcStrings.tr(lang, "postedJournalCount").replace("{n}", entries.size.toString()),
            onBack = onBack,
            lang = lang,
            trailing = {
                Button(
                    onClick = onRunReconciliation,
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300)
                ) { Text(ApmcStrings.tr(lang, "reconcile")) }
            }
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            lastRecon?.let { rep ->
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (rep.issues.isEmpty() && rep.balancedJournals) palette.creditBg else palette.dangerBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    if (rep.issues.isEmpty() && rep.balancedJournals) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = if (rep.issues.isEmpty() && rep.balancedJournals) palette.credit else palette.danger
                                )
                                Text(
                                    if (rep.issues.isEmpty() && rep.balancedJournals) ApmcStrings.tr(lang, "allLedgersReconciled") else ApmcStrings.tr(lang, "issuesFound").replace("{n}", rep.issues.size.toString()),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (rep.issues.isEmpty() && rep.balancedJournals) palette.credit else palette.danger
                                )
                            }
                            Text("Dr: ${MoneyUtil.formatINR(rep.totalDebitsPaise)} | Cr: ${MoneyUtil.formatINR(rep.totalCreditsPaise)}", style = MaterialTheme.typography.bodySmall, color = palette.ink)
                            rep.issues.take(5).forEach { issue ->
                                Text("• [${issue.severity.uppercase()}] ${issue.entity} ${issue.refId}: ${issue.message}", style = MaterialTheme.typography.bodySmall, color = palette.danger)
                            }
                        }
                    }
                }
            }
            item {
                Surface(shape = RoundedCornerShape(14.dp), color = palette.surface, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(ApmcStrings.tr(lang, "profitAndLoss"), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(ApmcStrings.tr(lang, "commissionIncome"), color = palette.muted); Text(MoneyUtil.formatINR(pnl.commissionIncomePaise), fontFamily = IbmPlexMonoFamily, color = palette.credit) }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(ApmcStrings.tr(lang, "otherIncome"), color = palette.muted); Text(MoneyUtil.formatINR(pnl.otherIncomePaise), fontFamily = IbmPlexMonoFamily, color = palette.credit) }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(ApmcStrings.tr(lang, "businessExpenses"), color = palette.muted); Text(MoneyUtil.formatINR(pnl.expensesPaise), fontFamily = IbmPlexMonoFamily, color = palette.danger) }
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(ApmcStrings.tr(lang, "netProfit"), fontWeight = FontWeight.Bold, color = palette.ink); Text(MoneyUtil.formatINR(pnl.netProfitPaise), fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold, color = palette.forestPrimary) }
                    }
                }
            }
            item {
                Surface(shape = RoundedCornerShape(14.dp), color = palette.surface, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(ApmcStrings.tr(lang, "trialBalance"), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                        trial.filter { it.debitPaise != 0L || it.creditPaise != 0L }.forEach { r ->
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Text(r.label, style = MaterialTheme.typography.bodySmall, color = palette.ink, modifier = Modifier.weight(1f))
                                Text("Dr ${MoneyUtil.formatINR(r.debitPaise, hideZeroDecimals = true)}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFamily), color = palette.muted)
                                Spacer(Modifier.width(8.dp))
                                Text("Cr ${MoneyUtil.formatINR(r.creditPaise, hideZeroDecimals = true)}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFamily), color = palette.forestPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}
