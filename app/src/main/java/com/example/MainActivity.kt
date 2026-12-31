package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.firebase.AuthManager
import com.example.data.firebase.SignInResult
import com.example.data.i18n.ApmcStrings
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.AppTheme
import com.example.data.model.BusinessProfile
import com.example.data.model.DataUiState
import com.example.data.model.LedgerTransaction
import com.example.data.model.NavTab
import com.example.data.model.PdfPreviewRequest
import com.example.data.model.ToastType
import com.example.data.model.TransactionType
import com.example.data.model.Worker
import com.example.data.repository.AiAccountantRepository
import com.example.data.repository.AiChatRepository
import com.example.data.repository.ApmcRepository
import com.example.data.repository.LedgerRepository
import com.example.data.util.MoneyUtil
import com.example.data.util.PreferencesStore
import com.example.data.util.configureAppCheck
import com.example.ui.components.BrandLogo
import com.example.ui.components.DraggableAiButton
import com.example.ui.components.OfflineBanner
import com.example.ui.components.ToastStack
import com.example.ui.modals.PdfPreviewModal
import com.example.ui.modals.TransactionModal
import com.example.ui.modals.WorkerFormModal
import com.example.ui.screens.AiAssistantScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DriveBackupScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SignedOutScreen
import com.example.ui.screens.TransactionsScreen
import com.example.ui.screens.WorkerLedgerScreen
import com.example.ui.screens.WorkersScreen
import com.example.ui.screens.apmc.ApmcHubScreen
import com.example.ui.theme.BharatTradersTheme
import com.example.ui.theme.Forest700
import com.example.ui.theme.Forest800
import com.example.ui.theme.Forest900
import com.example.ui.theme.Forest950
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette
import com.example.viewmodel.AiAccountantViewModel
import com.example.viewmodel.ApmcViewModel
import com.example.viewmodel.LedgerViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mandatory App Check initialization BEFORE setContent, ViewModels, or Firebase calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        val prefs = PreferencesStore(applicationContext)

        setContent {
            val lang by prefs.languageFlow.collectAsStateWithLifecycle(initialValue = AppLanguage.EN)
            val theme by prefs.themeFlow.collectAsStateWithLifecycle(initialValue = AppTheme.LIGHT)
            val aiButtonYFraction by prefs.aiButtonYFractionFlow.collectAsStateWithLifecycle(initialValue = 0.72f)
            val aiAutoSpeak by prefs.aiAutoSpeakFlow.collectAsStateWithLifecycle(initialValue = true)
            val scope = rememberCoroutineScope()
            val context = LocalContext.current

            var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }
            var checkingAuth by remember { mutableStateOf(Firebase.auth.currentUser == null) }
            var isSigningIn by remember { mutableStateOf(false) }
            var authNotice by remember { mutableStateOf<String?>(null) }

            DisposableEffect(Unit) {
                val listener = FirebaseAuth.AuthStateListener { auth ->
                    currentUser = auth.currentUser
                }
                Firebase.auth.addAuthStateListener(listener)
                onDispose { Firebase.auth.removeAuthStateListener(listener) }
            }

            LaunchedEffect(Unit) {
                if (Firebase.auth.currentUser == null) {
                    AuthManager.attemptAutoSignIn(context)
                }
                currentUser = Firebase.auth.currentUser
                checkingAuth = false
            }

            BharatTradersTheme(darkTheme = theme == AppTheme.DARK, lang = lang) {
                when {
                    checkingAuth -> {
                        BrandedSplash()
                    }

                    currentUser == null -> {
                        SignedOutScreen(
                            lang = lang,
                            isDark = theme == AppTheme.DARK,
                            isSigningIn = isSigningIn,
                            notice = authNotice,
                            onSignIn = {
                                if (isSigningIn) return@SignedOutScreen
                                isSigningIn = true
                                authNotice = null
                                scope.launch {
                                    when (val res = AuthManager.signInWithGoogle(context)) {
                                        is SignInResult.Success -> authNotice = null
                                        is SignInResult.Cancelled -> authNotice = null
                                        is SignInResult.Error -> authNotice = res.message
                                    }
                                    isSigningIn = false
                                }
                            },
                            onToggleTheme = {
                                val next = if (theme == AppTheme.DARK) AppTheme.LIGHT else AppTheme.DARK
                                scope.launch { prefs.saveTheme(next) }
                            },
                            onChangeLang = { next ->
                                scope.launch { prefs.saveLanguage(next) }
                            }
                        )
                    }

                    else -> {
                        val user = currentUser!!
                        key(user.uid) {
                            AuthenticatedAppShell(
                                user = user,
                                lang = lang,
                                theme = theme,
                                aiButtonYFraction = aiButtonYFraction,
                                aiAutoSpeak = aiAutoSpeak,
                                onToggleAutoSpeak = { enabled -> scope.launch { prefs.saveAiAutoSpeak(enabled) } },
                                onChangeLang = { next -> scope.launch { prefs.saveLanguage(next) } },
                                onChangeTheme = { next -> scope.launch { prefs.saveTheme(next) } },
                                onSaveAiBtnY = { frac -> scope.launch { prefs.saveAiButtonYFraction(frac) } },
                                onSignOut = {
                                    scope.launch {
                                        AuthManager.signOut(context)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrandedSplash() {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Forest900)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            BrandLogo(inverted = true)
            CircularProgressIndicator(
                color = Gold400,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

private data class NavEntry(
    val tab: NavTab,
    val labelKey: String,
    val icon: ImageVector,
    val testTag: String
)

@Composable
private fun AuthenticatedAppShell(
    user: FirebaseUser,
    lang: AppLanguage,
    theme: AppTheme,
    aiButtonYFraction: Float,
    aiAutoSpeak: Boolean,
    onToggleAutoSpeak: (Boolean) -> Unit,
    onChangeLang: (AppLanguage) -> Unit,
    onChangeTheme: (AppTheme) -> Unit,
    onSaveAiBtnY: (Float) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val palette = LocalBrandPalette.current

    val ledgerVm: LedgerViewModel = viewModel(
        key = "ledger_${user.uid}",
        factory = viewModelFactory {
            initializer {
                LedgerViewModel(
                    uid = user.uid,
                    userEmail = user.email ?: "",
                    userDisplayName = user.displayName ?: "",
                    repository = LedgerRepository(appContext),
                    appContext = appContext,
                    initialLang = lang,
                    initialTheme = theme
                )
            }
        }
    )

    val apmcVm: ApmcViewModel = viewModel(
        key = "apmc_${user.uid}",
        factory = viewModelFactory {
            initializer {
                ApmcViewModel(
                    uid = user.uid,
                    repo = ApmcRepository(appContext),
                    appContext = appContext
                )
            }
        }
    )

    val chatRepo = remember(appContext) { AiChatRepository(appContext) }

    val aiVm: AiAccountantViewModel = viewModel(
        key = "ai_${user.uid}",
        factory = viewModelFactory {
            initializer {
                AiAccountantViewModel(
                    aiRepo = AiAccountantRepository(),
                    ledgerVm = ledgerVm,
                    appContext = appContext,
                    onChangeLang = onChangeLang,
                    onChangeTheme = onChangeTheme,
                    apmcVm = apmcVm,
                    chatRepo = chatRepo
                )
            }
        }
    )

    val isOnline by ledgerVm.isOnline.collectAsStateWithLifecycle()
    val profileState by ledgerVm.profileState.collectAsStateWithLifecycle()
    val workersState by ledgerVm.workersState.collectAsStateWithLifecycle()
    val txState by ledgerVm.transactionsState.collectAsStateWithLifecycle()
    val auditLogs by ledgerVm.auditLogs.collectAsStateWithLifecycle()
    val backupHistory by ledgerVm.backupHistory.collectAsStateWithLifecycle()
    val queuedOperations by ledgerVm.queuedOperations.collectAsStateWithLifecycle()
    val unsyncedCount by ledgerVm.unsyncedCount.collectAsStateWithLifecycle()
    val isFlushingQueue by ledgerVm.isFlushingQueue.collectAsStateWithLifecycle()
    val toasts by ledgerVm.toasts.collectAsStateWithLifecycle()
    val integrityReport by ledgerVm.lastIntegrityReport.collectAsStateWithLifecycle()

    val aiMessages by aiVm.messages.collectAsStateWithLifecycle()
    val aiThinking by aiVm.isThinking.collectAsStateWithLifecycle()
    val aiBusyActionId by aiVm.busyActionId.collectAsStateWithLifecycle()
    val aiConversations by aiVm.conversations.collectAsStateWithLifecycle()
    val aiActiveConvId by aiVm.activeConversationId.collectAsStateWithLifecycle()
    val aiActiveWorkflow by aiVm.activeWorkflow.collectAsStateWithLifecycle()

    val profile = (profileState as? DataUiState.Success)?.data ?: BusinessProfile(
        ownerId = user.uid,
        ownerEmail = user.email ?: "",
        ownerName = user.displayName ?: "Owner",
        businessName = "BHARAT TRADERS"
    )
    val workers = (workersState as? DataUiState.Success)?.data ?: emptyList()
    val transactions = (txState as? DataUiState.Success)?.data ?: emptyList()

    var currentTab by remember { mutableStateOf(NavTab.DASHBOARD) }
    var showAiOverlay by remember { mutableStateOf(false) }
    var selectedWorkerId by remember { mutableStateOf<String?>(null) }

    // Modal state
    var showWorkerModal by remember { mutableStateOf(false) }
    var editingWorker by remember { mutableStateOf<Worker?>(null) }

    var showTxModal by remember { mutableStateOf(false) }
    var editingTx by remember { mutableStateOf<LedgerTransaction?>(null) }
    var txInitialWorkerId by remember { mutableStateOf<String?>(null) }
    var txInitialType by remember { mutableStateOf(TransactionType.CREDIT) }

    var pdfPreviewRequest by remember { mutableStateOf<PdfPreviewRequest?>(null) }

    // Surface Firestore errors neatly
    val activeSyncError = (workersState as? DataUiState.Error)?.message
        ?: (txState as? DataUiState.Error)?.message
        ?: (profileState as? DataUiState.Error)?.message

    BackHandler(enabled = showAiOverlay || currentTab != NavTab.DASHBOARD) {
        if (showAiOverlay) {
            showAiOverlay = false
        } else {
            currentTab = when (currentTab) {
                NavTab.WORKER_LEDGER -> NavTab.WORKERS
                else -> NavTab.DASHBOARD
            }
        }
    }

    val bottomItems = remember {
        listOf(
            NavEntry(NavTab.DASHBOARD, "dashboard", Icons.Rounded.Dashboard, "nav_home"),
            NavEntry(NavTab.WORKERS, "workers", Icons.Rounded.Groups, "nav_workers"),
            NavEntry(NavTab.TRANSACTIONS, "transactions", Icons.AutoMirrored.Rounded.ReceiptLong, "nav_ledger"),
            NavEntry(NavTab.REPORTS, "reports", Icons.Rounded.Assessment, "nav_reports"),
            NavEntry(NavTab.SETTINGS, "settings", Icons.Rounded.Settings, "nav_settings")
        )
    }

    val sideItems = remember {
        listOf(
            NavEntry(NavTab.DASHBOARD, "dashboard", Icons.Rounded.Dashboard, "rail_home"),
            NavEntry(NavTab.WORKERS, "workers", Icons.Rounded.Groups, "rail_workers"),
            NavEntry(NavTab.TRANSACTIONS, "transactions", Icons.AutoMirrored.Rounded.ReceiptLong, "rail_ledger"),
            NavEntry(NavTab.APMC, "apmcHub", Icons.Rounded.Storefront, "rail_apmc"),
            NavEntry(NavTab.REPORTS, "reports", Icons.Rounded.Assessment, "rail_reports"),
            NavEntry(NavTab.BACKUP, "driveBackup", Icons.Rounded.CloudUpload, "rail_backup"),
            NavEntry(NavTab.AI, "aiAssistant", Icons.Rounded.AutoAwesome, "rail_ai"),
            NavEntry(NavTab.SETTINGS, "settings", Icons.Rounded.Settings, "rail_settings")
        )
    }

    fun openWorkerLedger(workerId: String) {
        selectedWorkerId = workerId
        currentTab = NavTab.WORKER_LEDGER
    }

    fun openAddWorker() {
        editingWorker = null
        showWorkerModal = true
    }

    fun openEditWorker(w: Worker) {
        editingWorker = w
        showWorkerModal = true
    }

    fun openAddTx(workerId: String? = null, type: TransactionType = TransactionType.CREDIT) {
        editingTx = null
        txInitialWorkerId = workerId
        txInitialType = type
        showTxModal = true
    }

    fun openEditTx(tx: LedgerTransaction) {
        editingTx = tx
        txInitialWorkerId = tx.workerId
        txInitialType = tx.txType
        showTxModal = true
    }

    fun openPdfForWorker(worker: Worker) {
        val (s, e, lbl) = MoneyUtil.getMonthRange(0)
        pdfPreviewRequest = PdfPreviewRequest(worker, s, e, lbl)
    }

    fun cycleLanguage() {
        val next = when (lang) {
            AppLanguage.EN -> AppLanguage.GU
            AppLanguage.GU -> AppLanguage.HI
            AppLanguage.HI -> AppLanguage.EN
        }
        onChangeLang(next)
        ledgerVm.updateProfile(mapOf("language" to next.code), quiet = true)
    }

    fun toggleTheme() {
        val next = if (theme == AppTheme.DARK) AppTheme.LIGHT else AppTheme.DARK
        onChangeTheme(next)
        ledgerVm.updateProfile(mapOf("theme" to next.value), quiet = true)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(palette.canvas)) {
        val isWide = maxWidth >= 840.dp
        val containerHeightPx = with(LocalDensity.current) { maxHeight.toPx() }
        var dragFraction by remember(aiButtonYFraction) { mutableFloatStateOf(aiButtonYFraction) }

        Row(modifier = Modifier.fillMaxSize()) {
            if (isWide) {
                // Heritage forest-green sidebar for tablets / desktop windows
                Column(
                    modifier = Modifier
                        .width(244.dp)
                        .fillMaxHeight()
                        .background(Forest900)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(vertical = 16.dp, horizontal = 12.dp)
                ) {
                    Box(modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                        BrandLogo(inverted = true, compact = true, businessName = profile.businessName)
                    }
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = Forest700.copy(alpha = 0.6f))
                    Spacer(Modifier.height(12.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                        sideItems.forEach { entry ->
                            val selected = if (entry.tab == NavTab.AI) {
                                showAiOverlay
                            } else {
                                !showAiOverlay && (currentTab == entry.tab ||
                                    (entry.tab == NavTab.WORKERS && currentTab == NavTab.WORKER_LEDGER))
                            }
                            Surface(
                                onClick = {
                                    if (entry.tab == NavTab.AI) {
                                        showAiOverlay = true
                                    } else {
                                        showAiOverlay = false
                                        currentTab = entry.tab
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) Forest700 else Color.Transparent,
                                border = if (selected) BorderStroke(1.dp, Gold400.copy(alpha = 0.45f)) else null,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag(entry.testTag)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Icon(
                                        entry.icon,
                                        contentDescription = null,
                                        tint = if (selected) Gold300 else LightCanvas.copy(alpha = 0.78f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = if (entry.tab == NavTab.APMC) ApmcStrings.tr(lang, "apmcHub") else tr(lang, entry.labelKey),
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (selected) LightCanvas else LightCanvas.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = Forest700.copy(alpha = 0.6f))
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.displayName?.ifBlank { "Owner" } ?: "Owner",
                                style = MaterialTheme.typography.labelLarge,
                                color = LightCanvas,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = user.email ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = LightCanvas.copy(alpha = 0.65f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onSignOut) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = tr(lang, "logout"), tint = Gold300)
                        }
                    }
                }
            }

            Scaffold(
                containerColor = palette.canvas,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (palette.isDark) Forest950 else palette.surface)
                            .windowInsetsPadding(WindowInsets.statusBars)
                    ) {
                        if (!isWide) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
                            ) {
                                BrandLogo(
                                    inverted = palette.isDark,
                                    compact = true,
                                    businessName = profile.businessName,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        onClick = { cycleLanguage() },
                                        shape = RoundedCornerShape(10.dp),
                                        color = palette.surfaceElevated,
                                        border = BorderStroke(1.dp, palette.border),
                                        modifier = Modifier.testTag("top_lang_toggle")
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = lang.shortLabel,
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = palette.forestPrimary
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { toggleTheme() },
                                        modifier = Modifier.testTag("top_theme_toggle")
                                    ) {
                                        Icon(
                                            imageVector = if (theme == AppTheme.DARK) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                            contentDescription = tr(lang, "theme"),
                                            tint = if (theme == AppTheme.DARK) Gold300 else palette.ink
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = palette.border)
                        }
                        if (!isOnline) {
                            OfflineBanner(lang = lang)
                        }
                        if (unsyncedCount > 0) {
                            Surface(
                                onClick = { currentTab = NavTab.TRANSACTIONS },
                                color = palette.goldSoft,
                                modifier = Modifier.fillMaxWidth().testTag("pending_sync_top_banner")
                            ) {
                                Text(
                                    text = "$unsyncedCount offline transaction(s) Pending Sync — tap to review (not yet server-confirmed).",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.goldText,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                )
                            }
                        }
                        if (activeSyncError != null) {
                            Surface(color = palette.dangerBg, modifier = Modifier.fillMaxWidth().testTag("sync_error_banner")) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = activeSyncError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.danger,
                                        modifier = Modifier.weight(1f)
                                    )
                                    androidx.compose.material3.TextButton(
                                        onClick = { ledgerVm.retrySync() },
                                        modifier = Modifier.testTag("sync_error_retry_btn")
                                    ) {
                                        Text(
                                            text = "Retry",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = palette.danger
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                bottomBar = {
                    if (!isWide) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface)
                        ) {
                            HorizontalDivider(color = palette.border)
                            NavigationBar(
                                containerColor = palette.surface,
                                windowInsets = WindowInsets.navigationBars,
                                tonalElevation = 0.dp
                            ) {
                                bottomItems.forEach { entry ->
                                    val selected = currentTab == entry.tab ||
                                        (entry.tab == NavTab.WORKERS && currentTab == NavTab.WORKER_LEDGER)
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { currentTab = entry.tab },
                                        icon = { Icon(entry.icon, contentDescription = null) },
                                        label = {
                                            Text(
                                                text = tr(lang, entry.labelKey),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = Gold300,
                                            selectedTextColor = palette.forestPrimary,
                                            indicatorColor = Forest800,
                                            unselectedIconColor = palette.muted,
                                            unselectedTextColor = palette.muted
                                        ),
                                        modifier = Modifier.testTag(entry.testTag)
                                    )
                                }
                            }
                        }
                    }
                },
                floatingActionButton = {
                    if (currentTab !in listOf(NavTab.AI, NavTab.BACKUP, NavTab.SETTINGS, NavTab.APMC)) {
                        FloatingActionButton(
                            onClick = {
                                val targetWorker = if (currentTab == NavTab.WORKER_LEDGER) selectedWorkerId else null
                                openAddTx(targetWorker, TransactionType.CREDIT)
                            },
                            containerColor = Forest800,
                            contentColor = Gold300,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.testTag("quick_add_tx_fab")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = tr(lang, "newTransaction"))
                        }
                    }
                },
                modifier = Modifier.weight(1f).fillMaxHeight()
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .imePadding()
                ) {
                    when (currentTab) {
                        NavTab.DASHBOARD -> DashboardScreen(
                            profile = profile,
                            workers = workers,
                            transactions = transactions,
                            lang = lang,
                            onNavigate = { target ->
                                if (target == NavTab.AI) showAiOverlay = true else currentTab = target
                            },
                            onOpenAddWorker = ::openAddWorker,
                            onOpenAddTx = { type -> openAddTx(null, type) },
                            onSelectWorker = ::openWorkerLedger
                        )

                        NavTab.WORKERS -> WorkersScreen(
                            workers = workers,
                            lang = lang,
                            onAddWorker = ::openAddWorker,
                            onSelectWorker = ::openWorkerLedger
                        )

                        NavTab.WORKER_LEDGER -> {
                            val worker = workers.firstOrNull { it.id == selectedWorkerId }
                            if (worker != null) {
                                WorkerLedgerScreen(
                                    worker = worker,
                                    allTransactions = transactions,
                                    lang = lang,
                                    onBack = { currentTab = NavTab.WORKERS },
                                    onEditWorker = ::openEditWorker,
                                    onToggleStatus = { ledgerVm.toggleWorkerStatus(it) },
                                    onDeleteWorker = { w ->
                                        ledgerVm.deleteWorkerIfEmpty(w) { currentTab = NavTab.WORKERS }
                                    },
                                    onAddTx = { wId, type -> openAddTx(wId, type) },
                                    onEditTx = ::openEditTx,
                                    onReverseTx = { tx, reason -> ledgerVm.reverseTransaction(tx, reason) },
                                    onOpenPdf = ::openPdfForWorker
                                )
                            } else {
                                WorkersScreen(
                                    workers = workers,
                                    lang = lang,
                                    onAddWorker = ::openAddWorker,
                                    onSelectWorker = ::openWorkerLedger
                                )
                            }
                        }

                        NavTab.TRANSACTIONS -> TransactionsScreen(
                            transactions = transactions,
                            lang = lang,
                            onAddTx = { type -> openAddTx(null, type) },
                            onEditTx = ::openEditTx,
                            onReverseTx = { tx, reason -> ledgerVm.reverseTransaction(tx, reason) },
                            onSelectWorker = ::openWorkerLedger,
                            queuedOperations = queuedOperations,
                            isFlushingQueue = isFlushingQueue,
                            onFlushQueue = { ledgerVm.flushOfflineQueueNow() },
                            onRetryQueued = { ledgerVm.retryQueuedOp(it) },
                            onDiscardQueued = { ledgerVm.discardQueuedOp(it) },
                            onClearSyncedQueued = { ledgerVm.clearSyncedOps() }
                        )

                        NavTab.REPORTS -> ReportsScreen(
                            profile = profile,
                            workers = workers,
                            transactions = transactions,
                            lang = lang,
                            onSelectWorker = ::openWorkerLedger
                        )

                        NavTab.BACKUP -> DriveBackupScreen(
                            profile = profile,
                            workers = workers,
                            transactions = transactions,
                            auditLogs = auditLogs,
                            backupHistory = backupHistory,
                            lang = lang,
                            apmcSnapshot = apmcVm.currentBackupSnapshot(),
                            existingApmcIds = apmcVm.existingIdsByCollection(),
                            onRecordBackup = { fileName, encrypted, checksum, status, err, driveFileId, driveFolderId ->
                                ledgerVm.recordBackup(fileName, encrypted, checksum, status, err, driveFileId, driveFolderId)
                            },
                            onRestoreJson = { json, pass, done ->
                                ledgerVm.restoreFromJson(
                                    rawJson = json,
                                    passphrase = pass,
                                    apmcSnapshot = apmcVm.currentBackupSnapshot(),
                                    existingApmcIds = apmcVm.existingIdsByCollection(),
                                    onRestoreApmc = { apmcObj -> apmcVm.restoreApmcFromPayload(apmcObj) },
                                    onDone = done
                                )
                            },
                            onUpdateSchedule = { freq ->
                                ledgerVm.updateProfile(
                                    mapOf("autoBackupFrequency" to freq.value),
                                    summary = "Updated backup schedule: ${freq.value}"
                                )
                            }
                        )

                        NavTab.APMC -> ApmcHubScreen(
                            apmcVm = apmcVm,
                            profile = profile,
                            lang = lang
                        )

                        NavTab.AI -> Unit

                        NavTab.SETTINGS -> SettingsScreen(
                            profile = profile,
                            auditLogs = auditLogs,
                            integrityReport = integrityReport,
                            lang = lang,
                            theme = theme,
                            onChangeLang = { next ->
                                onChangeLang(next)
                                ledgerVm.updateProfile(mapOf("language" to next.code), quiet = true)
                            },
                            onChangeTheme = { next ->
                                onChangeTheme(next)
                                ledgerVm.updateProfile(mapOf("theme" to next.value), quiet = true)
                            },
                            onSaveProfile = { updates ->
                                ledgerVm.updateProfile(updates, summary = "Saved business profile settings")
                            },
                            onVerifyBalances = { ledgerVm.verifyAndRecalculateBalances() },
                            onOpenBackup = { currentTab = NavTab.BACKUP },
                            onLogout = onSignOut
                        )
                    }

                    // Toast feedback overlay at top
                    if (toasts.isNotEmpty()) {
                        ToastStack(
                            items = toasts,
                            onDismiss = { ledgerVm.dismissToast(it) },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 10.dp)
                        )
                    }
                }
            }
        }

        // Left-edge draggable Bharat AI button (hidden while overlay is open)
        if (!showAiOverlay) {
            val yOffsetPx = (containerHeightPx * dragFraction).roundToInt()
            DraggableAiButton(
                onDragDeltaY = { dy ->
                    if (containerHeightPx > 0f) {
                        val next = (dragFraction + dy / containerHeightPx).coerceIn(0.15f, 0.85f)
                        dragFraction = next
                        onSaveAiBtnY(next)
                    }
                },
                onClick = { showAiOverlay = true },
                contentDescription = tr(lang, "aiAssistant"),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(x = 8, y = yOffsetPx) }
            )
        }

        // Full-screen Gemini AI Accountant overlay (sits on top of header, nav bar, rail, and FAB)
        AnimatedVisibility(
            visible = showAiOverlay,
            enter = slideInVertically(initialOffsetY = { it / 12 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 12 }) + fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            AiAssistantScreen(
                messages = aiMessages,
                isThinking = aiThinking,
                busyActionId = aiBusyActionId,
                lang = lang,
                autoSpeak = aiAutoSpeak,
                onToggleAutoSpeak = onToggleAutoSpeak,
                onSendMessage = { msg -> aiVm.sendMessage(msg, lang) },
                onClearChat = { aiVm.clearChat() },
                onConfirmAction = { msgId, action ->
                    aiVm.confirmAction(context, msgId, action, lang)
                },
                onCancelAction = { msgId, actId ->
                    aiVm.cancelAction(msgId, actId)
                },
                onSelectWorker = { workerId ->
                    showAiOverlay = false
                    openWorkerLedger(workerId)
                },
                conversations = aiConversations,
                activeConversationId = aiActiveConvId,
                activeWorkflow = aiActiveWorkflow,
                onNewConversation = { aiVm.startNewConversation() },
                onSwitchConversation = { convId -> aiVm.switchConversation(convId) },
                onConfirmUniversalOp = { msgId, op ->
                    aiVm.confirmUniversalOp(msgId, op, lang)
                },
                onCancelUniversalOp = { msgId, opId ->
                    aiVm.cancelUniversalOp(msgId, opId)
                },
                onClose = { showAiOverlay = false }
            )
        }

        // Keep toasts visible above the full-screen AI overlay as well
        if (showAiOverlay && toasts.isNotEmpty()) {
            ToastStack(
                items = toasts,
                onDismiss = { ledgerVm.dismissToast(it) },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 10.dp)
            )
        }
    }

    // --- Modals ---
    if (showWorkerModal) {
        WorkerFormModal(
            existingWorker = editingWorker,
            allWorkers = workers,
            lang = lang,
            onDismiss = { showWorkerModal = false },
            onSave = { draft, openingPaise, onDone ->
                ledgerVm.saveWorker(draft, openingPaise, editingWorker, onDone)
            }
        )
    }

    if (showTxModal) {
        TransactionModal(
            workers = workers,
            existingTx = editingTx,
            initialWorkerId = txInitialWorkerId,
            initialType = txInitialType,
            lang = lang,
            onDismiss = { showTxModal = false },
            onSave = { draft, amountPaise, onDone ->
                ledgerVm.saveTransaction(draft, amountPaise, editingTx, onDone)
            }
        )
    }

    pdfPreviewRequest?.let { req ->
        PdfPreviewModal(
            request = req,
            profile = profile,
            allTransactions = transactions,
            lang = lang,
            onNotify = { ok, msg ->
                ledgerVm.notify(if (ok) ToastType.SUCCESS else ToastType.ERROR, msg)
            },
            onDismiss = { pdfPreviewRequest = null }
        )
    }
}
