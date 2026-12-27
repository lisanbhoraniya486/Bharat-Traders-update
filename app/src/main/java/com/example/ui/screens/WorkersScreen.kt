package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.Worker
import com.example.data.util.MoneyUtil
import com.example.ui.components.BalanceText
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.WorkerBalanceBadge
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LocalBrandPalette

private enum class WorkerFilter { ALL, PENDING, SETTLED, ADVANCE, INACTIVE }
private enum class WorkerSort { BALANCE, NAME, CODE }

@Composable
fun WorkersScreen(
    workers: List<Worker>,
    lang: AppLanguage,
    onAddWorker: () -> Unit,
    onSelectWorker: (String) -> Unit
) {
    val palette = LocalBrandPalette.current
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(WorkerFilter.ALL) }
    var village by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(WorkerSort.BALANCE) }
    var sortExpanded by remember { mutableStateOf(false) }

    val villages = remember(workers) {
        workers.map { it.village.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val filtered = remember(workers, query, filter, village, sort) {
        val q = query.trim().lowercase()
        workers.filter { w ->
            val matchesQuery = q.isEmpty() ||
                w.fullName.lowercase().contains(q) ||
                w.workerCode.lowercase().contains(q) ||
                w.mobile.contains(q) ||
                w.village.lowercase().contains(q)
            val matchesVillage = village.isEmpty() || w.village.equals(village, ignoreCase = true)
            val matchesStatus = when (filter) {
                WorkerFilter.ALL -> true
                WorkerFilter.PENDING -> w.outstandingBalancePaise > 0L
                WorkerFilter.SETTLED -> w.outstandingBalancePaise == 0L
                WorkerFilter.ADVANCE -> w.outstandingBalancePaise < 0L
                WorkerFilter.INACTIVE -> !w.isActive
            }
            matchesQuery && matchesVillage && matchesStatus
        }.let { list ->
            when (sort) {
                WorkerSort.BALANCE -> list.sortedByDescending { it.outstandingBalancePaise }
                WorkerSort.NAME -> list.sortedBy { it.fullName.lowercase() }
                WorkerSort.CODE -> list.sortedBy { it.workerCode }
            }
        }
    }

    val totalPendingInView = remember(filtered) { filtered.sumOf { it.outstandingBalancePaise } }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(tr(lang, "workers"), style = MaterialTheme.typography.headlineMedium, color = palette.ink)
                    Text(
                        text = "${filtered.size} ${tr(lang, "shown")} • ${tr(lang, "pendingInView")}: ${MoneyUtil.formatINR(totalPendingInView, hideZeroDecimals = true)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }
                Button(
                    onClick = onAddWorker,
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("add_worker_button")
                ) {
                    Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(tr(lang, "addWorker"), maxLines = 1)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(tr(lang, "searchPlaceholder"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.muted) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.forestPrimary,
                        unfocusedBorderColor = palette.border,
                        focusedContainerColor = palette.surface,
                        unfocusedContainerColor = palette.surface
                    ),
                    modifier = Modifier.weight(1f).testTag("workers_search_input")
                )
                Box {
                    Surface(
                        onClick = { sortExpanded = true },
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.size(54.dp).testTag("workers_sort_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Sort, contentDescription = "Sort workers", tint = palette.forestPrimary)
                        }
                    }
                    DropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                        DropdownMenuItem(text = { Text(tr(lang, "sortHighestBalance")) }, onClick = { sort = WorkerSort.BALANCE; sortExpanded = false })
                        DropdownMenuItem(text = { Text(tr(lang, "sortNameAsc")) }, onClick = { sort = WorkerSort.NAME; sortExpanded = false })
                        DropdownMenuItem(text = { Text(tr(lang, "sortWorkerId")) }, onClick = { sort = WorkerSort.CODE; sortExpanded = false })
                    }
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val statuses = listOf(
                    WorkerFilter.ALL to tr(lang, "all"),
                    WorkerFilter.PENDING to tr(lang, "pending"),
                    WorkerFilter.SETTLED to tr(lang, "settled"),
                    WorkerFilter.ADVANCE to tr(lang, "advance"),
                    WorkerFilter.INACTIVE to tr(lang, "inactive")
                )
                items(statuses) { (st, lbl) ->
                    FilterChip(
                        selected = filter == st,
                        onClick = { filter = st },
                        label = { Text(lbl) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.forestPrimary,
                            selectedLabelColor = Gold300
                        )
                    )
                }
            }
        }

        if (villages.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = village.isEmpty(),
                            onClick = { village = "" },
                            label = { Text(tr(lang, "allVillages")) }
                        )
                    }
                    items(villages) { v ->
                        FilterChip(
                            selected = village == v,
                            onClick = { village = if (village == v) "" else v },
                            label = { Text(v) }
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.Group,
                    title = if (workers.isEmpty()) tr(lang, "noWorkersYet") else tr(lang, "noMatchingWorkers"),
                    subtitle = if (workers.isEmpty()) tr(lang, "noWorkersDesc") else tr(lang, "tryAdjustFilters"),
                    actionLabel = tr(lang, "addWorker"),
                    onAction = onAddWorker
                )
            }
        } else {
            items(filtered, key = { it.id }) { worker ->
                Surface(
                    onClick = { onSelectWorker(worker.id) },
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth().testTag("worker_card_${worker.workerCode}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(if (worker.isActive) palette.forestSoft else palette.border.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = MoneyUtil.initials(worker.fullName),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (worker.isActive) palette.forestPrimary else palette.muted
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = worker.fullName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                WorkerBalanceBadge(balancePaise = worker.outstandingBalancePaise, lang = lang)
                            }
                            Text(
                                text = "${worker.workerCode} • ${worker.village}${if (worker.mobile.isNotBlank()) " • ${worker.mobile}" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${worker.transactionCount} ${tr(lang, "transactions").lowercase()}${if (worker.lastTransactionDate.isNotBlank()) " • ${MoneyUtil.formatDateDDMMYYYY(worker.lastTransactionDate)}" else ""}",
                                fontFamily = IbmPlexMonoFamily,
                                fontSize = 11.sp,
                                color = palette.subtle
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            BalanceText(amountPaise = worker.outstandingBalancePaise, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            if (!worker.isActive) {
                                Text(tr(lang, "inactive"), style = MaterialTheme.typography.labelSmall, color = palette.danger)
                            }
                        }
                    }
                }
            }
        }
    }
}
