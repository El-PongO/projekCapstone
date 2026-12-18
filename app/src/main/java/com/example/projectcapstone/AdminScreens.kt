package com.example.projectcapstone

import androidx.compose.ui.zIndex

import android.app.DatePickerDialog
import android.widget.Toast
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

// ==========================================
// UNIFIED COLOR PALETTE (MATCHING DOWNLINE & UPLINE UI)
// ==========================================
private val AdminBgGray = Color(0xFFF3F6FB)
private val AdminPrimaryBlue = Color(0xFF1458ED)
private val AdminDarkBlue = Color(0xFF1946B8)
private val AdminGreen = Color(0xFF19A668)
private val AdminRed = Color(0xFFE95465)
private val AdminOlive = Color(0xFFF2B537)
private val AdminFieldGray = Color(0xFFD9D9D9)

private fun adminMoney(value: Double): String = formatRupiah(value)

private fun adminDate(raw: String?, sep: String = "-"): String {
    if (raw.isNullOrBlank()) return "08${sep}11${sep}2025"
    val clean = raw.take(10)
    val parts = clean.split("-")
    return if (parts.size == 3) "${parts[2]}$sep${parts[1]}$sep${parts[0]}" else clean
}

private fun adminDaysSince(rawDate: String?): Long {
    if (rawDate.isNullOrBlank()) return 2L
    return try {
        val parsed = LocalDate.parse(rawDate.take(10), DateTimeFormatter.ISO_LOCAL_DATE)
        ChronoUnit.DAYS.between(parsed, LocalDate.now(ZoneId.systemDefault())).coerceAtLeast(1L)
    } catch (_: Exception) {
        2L
    }
}

enum class AdminPage {
    HOME,
    AGENTS_HUB,
    UPLINE_LIST,
    DOWNLINE_LIST,
    USER_DETAILS,
    MASTER_ITEM,
    DEALS_REPORTS,
    MASTER_PROJECT,
    MASTER_PAYMENTS,
    BROADCAST,
    EXPORT_REPORTS,
    DEAL_DETAILS,
    PROFILE
}

@Composable
fun AdminAppScreen(
    session: LoginSession,
    onLogout: () -> Unit,
    onExpired: () -> Unit
) {
    var currentPage by rememberSaveable { mutableStateOf(AdminPage.HOME) }
    var previousPage by rememberSaveable { mutableStateOf(AdminPage.HOME) }
    var selectedAgent by remember { mutableStateOf<UserProfileDto?>(null) }
    var selectedDeal by remember { mutableStateOf(DealDetailSelection()) }
    var refreshKey by remember { mutableIntStateOf(0) }

    fun navigateTo(target: AdminPage) {
        if (target != currentPage) {
            previousPage = currentPage
            currentPage = target
        }
    }

    when (currentPage) {
        AdminPage.HOME -> {
            AdminHomeRoute(
                session = session,
                refreshKey = refreshKey,
                onNavigate = { navigateTo(it) },
                onOpenDealDetails = { sel ->
                    selectedDeal = sel
                    navigateTo(AdminPage.DEAL_DETAILS)
                },
                onExpired = onExpired
            )
        }

        AdminPage.AGENTS_HUB -> {
            AdminAgentsHubScreen(
                userName = session.user.name,
                onBack = { currentPage = AdminPage.HOME },
                onUplineClick = { navigateTo(AdminPage.UPLINE_LIST) },
                onDownlineClick = { navigateTo(AdminPage.DOWNLINE_LIST) },
                onBottomNavigate = { navigateTo(it) }
            )
        }

        AdminPage.UPLINE_LIST -> {
            AdminAgentListRoute(
                session = session,
                roleFilter = "upline",
                title = "Upline",
                onBack = { currentPage = AdminPage.AGENTS_HUB },
                onSelectAgent = { agent ->
                    selectedAgent = agent
                    navigateTo(AdminPage.USER_DETAILS)
                },
                onBottomNavigate = { navigateTo(it) },
                onExpired = onExpired
            )
        }

        AdminPage.DOWNLINE_LIST -> {
            AdminAgentListRoute(
                session = session,
                roleFilter = "downline",
                title = "Downline",
                onBack = { currentPage = AdminPage.AGENTS_HUB },
                onSelectAgent = { agent ->
                    selectedAgent = agent
                    navigateTo(AdminPage.USER_DETAILS)
                },
                onBottomNavigate = { navigateTo(it) },
                onExpired = onExpired
            )
        }

        AdminPage.USER_DETAILS -> {
            selectedAgent?.let { agent -> AdminMasterUserDetailsScreen(
                session = session,
                agent = agent,
                onAgentUpdated = { updated ->
                    selectedAgent = updated
                    refreshKey++
                },
                onBack = {
                    currentPage = if (selectedAgent?.role?.lowercase() == "downline") {
                        AdminPage.DOWNLINE_LIST
                    } else {
                        AdminPage.UPLINE_LIST
                    }
                },
                onBottomNavigate = { navigateTo(it) },
                onExpired = onExpired
            ) }
        }

        AdminPage.MASTER_ITEM -> {
            AdminMasterItemRoute(
                session = session,
                onBack = { currentPage = AdminPage.HOME },
                onBottomNavigate = { navigateTo(it) },
                onExpired = onExpired
            )
        }

        AdminPage.DEALS_REPORTS -> {
            AdminDealsReportsRoute(
                session = session,
                onBack = { currentPage = AdminPage.HOME },
                onOpenDealDetails = { sel ->
                    selectedDeal = sel
                    navigateTo(AdminPage.DEAL_DETAILS)
                },
                onBottomNavigate = { navigateTo(it) },
                onExpired = onExpired
            )
        }

        AdminPage.MASTER_PROJECT -> {
            AdminMasterProjectRoute(
                session = session,
                onBack = { currentPage = AdminPage.HOME },
                onOpenDealDetails = { sel ->
                    selectedDeal = sel
                    navigateTo(AdminPage.DEAL_DETAILS)
                },
                onBottomNavigate = { navigateTo(it) },
                onExpired = onExpired
            )
        }

        AdminPage.MASTER_PAYMENTS -> {
            AdminMasterPaymentsRoute(
                session = session,
                onBack = { currentPage = AdminPage.HOME },
                onOpenDealDetails = { sel ->
                    selectedDeal = sel
                    navigateTo(AdminPage.DEAL_DETAILS)
                },
                onBottomNavigate = { navigateTo(it) },
                onExpired = onExpired
            )
        }

        AdminPage.BROADCAST -> {
            AdminBroadcastRoute(
                session = session,
                onBack = { currentPage = AdminPage.HOME },
                onBottomNavigate = { navigateTo(it) },
                onExpired = onExpired
            )
        }

        AdminPage.EXPORT_REPORTS -> {
            AdminExportReportsRoute(
                session = session,
                onBack = { currentPage = AdminPage.HOME },
                onBottomNavigate = { navigateTo(it) },
                onExpired = onExpired
            )
        }

        AdminPage.DEAL_DETAILS -> {
            CompositionLocalProvider(LocalIntegraAdminNav provides { target: AdminPage -> navigateTo(target) }) {
                GlobalDealsDetailsRoute(
                session = session,
                selection = selectedDeal,
                centerBarLabel = "Broadcast",
                onBack = { currentPage = previousPage },
                onHome = { currentPage = AdminPage.HOME },
                onCenterAction = { navigateTo(AdminPage.BROADCAST) },
                onProfile = { navigateTo(AdminPage.PROFILE) },
                onExpired = onExpired
                )
            }
        }

        AdminPage.PROFILE -> {
            CompositionLocalProvider(LocalIntegraAdminNav provides { target: AdminPage -> navigateTo(target) }) {
                GlobalProfileRoute(
                session = session,
                centerBarLabel = "Broadcast",
                onBack = { currentPage = AdminPage.HOME },
                onHome = { currentPage = AdminPage.HOME },
                onCenterAction = { navigateTo(AdminPage.BROADCAST) },
                onLogout = onLogout,
                onExpired = onExpired
                )
            }
        }
    }
}

// ==========================================
// SHARED ADMIN HEADER & BOTTOM BAR (UNIFIED UI STYLE)
// ==========================================

@Composable
private fun AdminSubHeader(
    title: String,
    onBack: () -> Unit,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(68.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier.size(42.dp).clickable { onBack() },
            shape = RoundedCornerShape(14.dp),
            color = AdminPrimaryBlue,
            shadowElevation = 2.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF18233D))
            Text("Integra Agency • Admin Workspace", fontSize = 11.sp, color = Color(0xFF71809B))
        }
        trailingContent?.invoke()
    }
}

@Composable
fun AdminBottomBar(
    currentPage: AdminPage = AdminPage.HOME,
    onNavigate: (AdminPage) -> Unit = {}
) {
    AppBottomBar(
        items = listOf(
            AppBottomNavItem("Home", Icons.Outlined.Home, currentPage == AdminPage.HOME) { onNavigate(AdminPage.HOME) },
            AppBottomNavItem(
                "Agents",
                Icons.Outlined.Groups,
                currentPage in listOf(AdminPage.AGENTS_HUB, AdminPage.UPLINE_LIST, AdminPage.DOWNLINE_LIST, AdminPage.USER_DETAILS)
            ) { onNavigate(AdminPage.AGENTS_HUB) },
            AppBottomNavItem("Projects", Icons.Outlined.Folder, currentPage == AdminPage.MASTER_PROJECT) { onNavigate(AdminPage.MASTER_PROJECT) },
            AppBottomNavItem("Profile", Icons.Outlined.Person, currentPage == AdminPage.PROFILE) { onNavigate(AdminPage.PROFILE) }
        ),
        centerAction = AppBottomNavItem("Broadcast", Icons.Default.Campaign, currentPage == AdminPage.BROADCAST) {
            onNavigate(AdminPage.BROADCAST)
        },
        selectedColor = AdminPrimaryBlue
    )
}

// ==========================================
// 1. HOMEPAGE ADMIN (COLORED UI MATCHING DOWNLINE & UPLINE)
// ==========================================

@Composable
private fun AdminHomeRoute(
    session: LoginSession,
    refreshKey: Int,
    onNavigate: (AdminPage) -> Unit,
    onOpenDealDetails: (DealDetailSelection) -> Unit,
    onExpired: () -> Unit
) {
    var overview by remember { mutableStateOf(AdminOverviewResponse()) }
    var notifications by remember { mutableStateOf<List<NotificationDto>>(emptyList()) }
    var recentProjects by remember { mutableStateOf<List<ProjectDto>>(emptyList()) }

    LaunchedEffect(session.token, refreshKey) {
        ApiService.adminHome(session.token) { result ->
            result.onSuccess { payload ->
                overview = payload.overview
                notifications = payload.notifications
                recentProjects = payload.recentProjects
            }
            result.onFailure { err ->
                if (err is ApiError && err.unauthorized) onExpired()
            }
        }
    }

    AdminHomeScreenContent(
        userName = session.user.name,
        overview = overview,
        notifications = notifications,
        recentProjects = recentProjects,
        onNavigate = onNavigate,
        onOpenDealDetails = onOpenDealDetails
    )
}

@Composable
fun AdminHomeScreenContent(
    userName: String = "Admin",
    overview: AdminOverviewResponse = AdminOverviewResponse(),
    notifications: List<NotificationDto> = emptyList(),
    recentProjects: List<ProjectDto> = emptyList(),
    onNavigate: (AdminPage) -> Unit = {},
    onOpenDealDetails: (DealDetailSelection) -> Unit = {}
) {
    IntegraModernAdminHomeScreen(
        userName = userName,
        overview = overview,
        notifications = notifications,
        recentProjects = recentProjects,
        onNavigate = onNavigate,
        onOpenDealDetails = onOpenDealDetails
    )
}

@Composable
private fun AdminMenuCircleItem(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(66.dp)
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(AdminPrimaryBlue),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = Color.Black,
            fontSize = 9.5.sp,
            lineHeight = 11.sp,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Medium
        )
    }
}

// ==========================================
// 2. AGENTS HUB SCREEN (UPLINE & DOWNLINE CARDS)
// ==========================================

@Composable
fun AdminAgentsHubScreen(
    userName: String = "Admin",
    onBack: () -> Unit = {},
    onUplineClick: () -> Unit = {},
    onDownlineClick: () -> Unit = {},
    onBottomNavigate: (AdminPage) -> Unit = {}
) {
    IntegraModernAdminAgentsHubScreen(
        userName = userName,
        onBack = onBack,
        onUplineClick = onUplineClick,
        onDownlineClick = onDownlineClick,
        onBottomNavigate = onBottomNavigate
    )
}

// ==========================================
// 3. ADMIN UPLINE PAGE & DOWNLINE PAGE
// ==========================================

@Composable
private fun AdminAgentListRoute(
    session: LoginSession,
    roleFilter: String,
    title: String,
    onBack: () -> Unit,
    onSelectAgent: (UserProfileDto) -> Unit,
    onBottomNavigate: (AdminPage) -> Unit,
    onExpired: () -> Unit
) {
    val context = LocalContext.current
    var agents by remember { mutableStateOf<List<UserProfileDto>>(emptyList()) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(session.token, roleFilter, refreshTrigger) {
        ApiService.adminAgents(session.token, roleFilter) { result ->
            result.onSuccess { list ->
                agents = list
            }
            result.onFailure { err ->
                if (err is ApiError && err.unauthorized) onExpired()
                else Toast.makeText(context, err.message ?: "Failed to load agents", Toast.LENGTH_LONG).show()
            }
        }
    }

    AdminAgentListScreenContent(
        userName = session.user.name,
        title = title,
        agents = agents,
        onBack = onBack,
        onAddClick = { showCreateDialog = true },
        onSelectAgent = onSelectAgent,
        onBottomNavigate = onBottomNavigate
    )

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        var agentType by remember { mutableStateOf("external") }
        var rate by remember { mutableStateOf(if (roleFilter == "downline") "10" else "5") }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Add $title Agent", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = "Generated automatically",
                        onValueChange = {},
                        label = { Text("Agent Code") },
                        enabled = false,
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Full Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { if (it.length <= 13 && it.all { c -> c.isDigit() }) phone = it },
                        label = { Text("Phone Number (Max 13 digits)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = agentType == "external",
                            onClick = { agentType = "external" },
                            label = { Text("External") }
                        )
                        FilterChip(
                            selected = agentType == "internal",
                            onClick = {
                                agentType = "internal"
                                rate = "0"
                            },
                            label = { Text("Internal (0%)") }
                        )
                    }
                    OutlinedTextField(
                        value = rate,
                        onValueChange = { rate = it },
                        label = { Text("Commission Rate (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(shape = AppActionShape,
                    onClick = {
                        if (name.isNotBlank() && email.isNotBlank()) {
                            ApiService.adminCreateAgent(
                                token = session.token,
                                name = name,
                                email = email,
                                password = "password123",
                                phoneNumber = phone,
                                role = roleFilter,
                                agentType = agentType,
                                ratePercent = rate.toDoubleOrNull() ?: 5.0,
                                uplineId = null
                            ) { res ->
                                res.onSuccess {
                                    showCreateDialog = false
                                    refreshTrigger++
                                    Toast.makeText(context, "$title agent created!", Toast.LENGTH_SHORT).show()
                                }
                                res.onFailure { e ->
                                    Toast.makeText(context, e.message ?: "Failed to create agent", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun AdminAgentListScreenContent(
    userName: String = "Admin",
    title: String,
    agents: List<UserProfileDto>,
    onBack: () -> Unit = {},
    onAddClick: () -> Unit = {},
    onSelectAgent: (UserProfileDto) -> Unit = {},
    onBottomNavigate: (AdminPage) -> Unit = {}
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filtered = remember(agents, searchQuery) {
        if (searchQuery.isBlank()) agents
        else agents.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                    it.agentCode.contains(searchQuery, ignoreCase = true) ||
                    it.email.contains(searchQuery, ignoreCase = true)
        }
    }

    IntegraModernAdminAgentListScreen(
        userName = userName,
        title = title,
        agents = filtered,
        searchQuery = searchQuery,
        onSearchChange = { searchQuery = it },
        onBack = onBack,
        onAddClick = onAddClick,
        onSelectAgent = onSelectAgent,
        onBottomNavigate = onBottomNavigate
    )
}

// ==========================================
// 4. ADMIN MASTER USER DETAILS
// ==========================================

@Composable
fun AdminMasterUserDetailsScreen(
    session: LoginSession? = null,
    agent: UserProfileDto,
    onAgentUpdated: (UserProfileDto) -> Unit = {},
    onBack: () -> Unit = {},
    onBottomNavigate: (AdminPage) -> Unit = {},
    onExpired: () -> Unit = {}
) {
    val context = LocalContext.current
    var showEditRateDialog by remember { mutableStateOf(false) }
    var rateInput by remember(agent.ratePercent) { mutableStateOf(agent.ratePercent.toString()) }
    var typeInput by remember(agent.agentType) { mutableStateOf(agent.agentType ?: "external") }
    var nameInput by remember(agent.id) { mutableStateOf(agent.name) }
    var emailInput by remember(agent.id) { mutableStateOf(agent.email) }
    var phoneInput by remember(agent.id) { mutableStateOf(agent.phoneNumber.orEmpty()) }
    var activeInput by remember(agent.id) { mutableStateOf(agent.isActive) }
    var reasonInput by remember(agent.id) { mutableStateOf(agent.deactivationReason.orEmpty()) }
    var allAgents by remember(agent.id) { mutableStateOf<List<UserProfileDto>>(emptyList()) }
    var assignmentsLoading by remember(agent.id) { mutableStateOf(true) }
    var assignmentsError by remember(agent.id) { mutableStateOf<String?>(null) }
    var assignmentRefresh by remember(agent.id) { mutableIntStateOf(0) }
    var showAssignDialog by remember(agent.id) { mutableStateOf(false) }
    var selectedDownlineIds by remember(agent.id) { mutableStateOf<Set<Long>>(emptySet()) }
    var assignmentsSaving by remember(agent.id) { mutableStateOf(false) }

    LaunchedEffect(session?.token, agent.id, assignmentRefresh) {
        assignmentsLoading = true
        assignmentsError = null
        if (session == null) {
            assignmentsLoading = false
            assignmentsError = "Sign in to load assignments."
        } else {
            ApiService.adminAgents(session.token, null) { result ->
                assignmentsLoading = false
                result.onSuccess { allAgents = it }
                result.onFailure {
                    if (it is ApiError && it.unauthorized) onExpired()
                    else assignmentsError = it.message ?: "Failed to load assignments."
                }
            }
        }
    }

    val isDownline = agent.role.equals("downline", ignoreCase = true)
    val currentAgent = allAgents.firstOrNull { it.id == agent.id }
    val assignedAgents = if (isDownline) {
        allAgents.filter { it.role.equals("upline", ignoreCase = true) && it.id == currentAgent?.uplineId }
    } else {
        allAgents.filter { it.role.equals("downline", ignoreCase = true) && it.uplineId == agent.id }
    }

    IntegraModernAdminUserDetailsScreen(
        userName = session?.user?.name ?: "Admin",
        agent = agent,
        assignedAgents = assignedAgents,
        assignmentsLoading = assignmentsLoading,
        assignmentsError = assignmentsError,
        onBack = onBack,
        onBottomNavigate = onBottomNavigate,
        onEditRateClick = { showEditRateDialog = true },
        onAssignClick = {
            selectedDownlineIds = assignedAgents.map { it.id }.toSet()
            showAssignDialog = true
        },
        onRetryAssignments = { assignmentRefresh++ }
    )

    if (showAssignDialog) {
        val downlines = allAgents.filter { it.role.equals("downline", ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { if (!assignmentsSaving) showAssignDialog = false },
            title = { Text("Select Downlines", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (downlines.isEmpty()) {
                        Text("No downlines available.")
                    }
                    downlines.forEach { downline ->
                        val currentUpline = allAgents.firstOrNull { it.id == downline.uplineId }
                        val status = when {
                            !downline.isActive -> "Inactive"
                            downline.uplineId == agent.id -> "Assigned here"
                            downline.uplineId != null -> "Assigned to ${currentUpline?.name ?: "another upline"}"
                            else -> "Available"
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !assignmentsSaving) {
                                selectedDownlineIds = if (downline.id in selectedDownlineIds) selectedDownlineIds - downline.id else selectedDownlineIds + downline.id
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE3E9F3)),
                            color = Color.White
                        ) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(AdminPrimaryBlue.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Person, contentDescription = null, tint = AdminPrimaryBlue)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(downline.name, fontWeight = FontWeight.Bold)
                                    Text(downline.agentCode, color = Color.Gray, fontSize = 12.sp)
                                    Text(status, color = if (downline.uplineId == null && downline.isActive) AdminGreen else Color.Gray, fontSize = 12.sp)
                                }
                                Checkbox(
                                    checked = downline.id in selectedDownlineIds,
                                    onCheckedChange = null,
                                    enabled = !assignmentsSaving
                                )
                            }
                        }
                    }
                    Text("Selecting a downline assigned elsewhere will move them to this upline.", color = Color.Gray, fontSize = 12.sp)
                }
            },
            confirmButton = {
                Button(shape = AppActionShape,
                    enabled = !assignmentsSaving && session != null,
                    onClick = {
                        if (session != null) {
                            assignmentsSaving = true
                            ApiService.adminAssignDownlines(session.token, agent.id, selectedDownlineIds.toList()) { result ->
                                assignmentsSaving = false
                                result.onSuccess {
                                    showAssignDialog = false
                                    assignmentRefresh++
                                    Toast.makeText(context, "Assignments updated", Toast.LENGTH_SHORT).show()
                                }
                                result.onFailure {
                                    if (it is ApiError && it.unauthorized) onExpired()
                                    else Toast.makeText(context, it.message ?: "Failed to update assignments", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text(if (assignmentsSaving) "Saving..." else "Confirm") }
            },
            dismissButton = {
                TextButton(enabled = !assignmentsSaving, onClick = { showAssignDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showEditRateDialog) {
        AlertDialog(
            onDismissRequest = { showEditRateDialog = false },
            title = { Text("Update Agent - ${agent.name}", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Full Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text("Email") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { if (it.length <= 13 && it.all { c -> c.isDigit() }) phoneInput = it },
                        label = { Text("Phone Number (Max 13 digits)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = typeInput == "external",
                            onClick = { typeInput = "external" },
                            label = { Text("External") }
                        )
                        FilterChip(
                            selected = typeInput == "internal",
                            onClick = {
                                typeInput = "internal"
                                rateInput = "0"
                            },
                            label = { Text("Internal (0%)") }
                        )
                    }
                    OutlinedTextField(
                        value = rateInput,
                        onValueChange = { rateInput = it },
                        label = { Text("Commission Rate (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    FilterChip(
                        selected = activeInput,
                        onClick = { activeInput = !activeInput },
                        label = { Text(if (activeInput) "Active" else "Deactivated") }
                    )
                    if (!activeInput) {
                        OutlinedTextField(
                            value = reasonInput,
                            onValueChange = { reasonInput = it.take(4000) },
                            label = { Text("Deactivation reason") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(shape = AppActionShape,
                    onClick = {
                        val newRate = rateInput.toDoubleOrNull()
                        if (nameInput.isBlank() || emailInput.isBlank() || newRate == null || newRate < 0) {
                            Toast.makeText(context, "Enter a valid name, email, and commission rate", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (!activeInput && reasonInput.isBlank()) {
                            Toast.makeText(context, "Enter a reason for deactivation", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (session != null && agent.id > 0) {
                            ApiService.adminUpdateAgent(
                                token = session.token,
                                agentId = agent.id,
                                name = nameInput,
                                email = emailInput,
                                phoneNumber = phoneInput,
                                ratePercent = newRate,
                                agentType = typeInput,
                                isActive = activeInput,
                                deactivationReason = if (activeInput) null else reasonInput
                            ) { res ->
                                res.onSuccess { updated ->
                                    onAgentUpdated(updated)
                                    showEditRateDialog = false
                                    Toast.makeText(context, "Agent details updated", Toast.LENGTH_SHORT).show()
                                }
                                res.onFailure { error ->
                                    Toast.makeText(context, error.message ?: "Agent update failed", Toast.LENGTH_LONG).show()
                                }
                            }
                        } else {
                            onAgentUpdated(agent.copy(
                                name = nameInput,
                                email = emailInput,
                                phoneNumber = phoneInput,
                                ratePercent = newRate,
                                agentType = typeInput,
                                isActive = activeInput
                            ))
                            showEditRateDialog = false
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditRateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

// ==========================================
// 5. ADMIN MASTER ITEM (ALL ITEMS & CATEGORIES)
// ==========================================

@Composable
private fun AdminMasterItemRoute(
    session: LoginSession,
    onBack: () -> Unit,
    onBottomNavigate: (AdminPage) -> Unit,
    onExpired: () -> Unit
) {
    val context = LocalContext.current
    var categories by remember { mutableStateOf<List<MasterCategoryDto>>(emptyList()) }
    var items by remember { mutableStateOf<List<MasterItemDto>>(emptyList()) }
    var refreshCount by remember { mutableIntStateOf(0) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var editingItem by remember { mutableStateOf<MasterItemDto?>(null) }
    var editingCategory by remember { mutableStateOf<MasterCategoryDto?>(null) }
    var deletingItem by remember { mutableStateOf<MasterItemDto?>(null) }
    var deletingCategory by remember { mutableStateOf<MasterCategoryDto?>(null) }

    LaunchedEffect(session.token, refreshCount) {
        ApiService.adminMasterItems(session.token) { result ->
            result.onSuccess { payload ->
                categories = payload.categories
                items = payload.items
            }
            result.onFailure { err ->
                if (err is ApiError && err.unauthorized) onExpired()
            }
        }
    }

    AdminMasterItemScreenContent(
        userName = session.user.name,
        selectedTab = selectedTab,
        onSelectTab = { selectedTab = it },
        items = items,
        categories = categories,
        onBack = onBack,
        onAddClick = { showCreateDialog = true },
        onEditItem = { editingItem = it },
        onDeleteItem = { deletingItem = it },
        onEditCategory = { editingCategory = it },
        onDeleteCategory = { deletingCategory = it },
        onBottomNavigate = onBottomNavigate
    )

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("ITM-${System.currentTimeMillis().toString().takeLast(3)}") }
        var price by remember { mutableStateOf("15000") }
        var desc by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = {
                Text(
                    text = if (selectedTab == 0) "Create Master Item" else "Create Category",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (selectedTab == 0) {
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it },
                            label = { Text("Item Code") },
                            singleLine = true
                        )
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(if (selectedTab == 0) "Item Name" else "Category Name") },
                        singleLine = true
                    )
                    if (selectedTab == 0) {
                        OutlinedTextField(
                            value = price,
                            onValueChange = { price = it },
                            label = { Text("Base Price (Rp)") },
                            singleLine = true
                        )
                    }
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("Description") }
                    )
                }
            },
            confirmButton = {
                Button(shape = AppActionShape,
                    onClick = {
                        if (name.isBlank()) return@Button
                        if (selectedTab == 1) {
                            ApiService.adminCreateCategory(session.token, name, desc) { res ->
                                res.onSuccess {
                                    Toast.makeText(context, "Category created!", Toast.LENGTH_SHORT).show()
                                    showCreateDialog = false
                                    refreshCount++
                                }
                                res.onFailure { e ->
                                    Toast.makeText(context, e.message ?: "Error", Toast.LENGTH_SHORT).show()
                                }
                            }
                        } else {
                            val catId = categories.firstOrNull()?.id ?: 1L
                            val p = price.toDoubleOrNull() ?: 10000.0
                            ApiService.adminCreateItem(session.token, catId, code, name, p, desc) { res ->
                                res.onSuccess {
                                    Toast.makeText(context, "Master item created!", Toast.LENGTH_SHORT).show()
                                    showCreateDialog = false
                                    refreshCount++
                                }
                                res.onFailure { e ->
                                    Toast.makeText(context, e.message ?: "Error", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    editingCategory?.let { category ->
        var name by remember(category.id) { mutableStateOf(category.categoryName) }
        var description by remember(category.id) { mutableStateOf(category.description.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingCategory = null },
            title = { Text("Edit Category", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Category Name") }, singleLine = true)
                    OutlinedTextField(description, { description = it }, label = { Text("Description") })
                }
            },
            confirmButton = {
                Button(shape = AppActionShape, onClick = {
                    if (name.isBlank()) return@Button
                    ApiService.adminUpdateCategory(session.token, category.id, name, description) { result ->
                        result.onSuccess {
                            editingCategory = null
                            refreshCount++
                            Toast.makeText(context, "Category updated", Toast.LENGTH_SHORT).show()
                        }
                        result.onFailure { error ->
                            Toast.makeText(context, error.message ?: "Category update failed", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingCategory = null }) { Text("Cancel") }
            }
        )
    }

    editingItem?.let { item ->
        var name by remember(item.id) { mutableStateOf(item.itemName) }
        var price by remember(item.id) { mutableStateOf(item.basePrice.toString()) }
        var description by remember(item.id) { mutableStateOf(item.description.orEmpty()) }
        var categoryId by remember(item.id) { mutableLongStateOf(item.categoryId) }
        var categoryMenuExpanded by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Edit Master Item", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Item Name") }, singleLine = true)
                    Box {
                        TextButton(onClick = { categoryMenuExpanded = true }) {
                            Text(categories.firstOrNull { it.id == categoryId }?.categoryName ?: "Choose category")
                        }
                        DropdownMenu(
                            expanded = categoryMenuExpanded,
                            onDismissRequest = { categoryMenuExpanded = false }
                        ) {
                            categories.forEach { category ->
                                DropdownMenuItem(
                                    text = { Text(category.categoryName) },
                                    onClick = {
                                        categoryId = category.id
                                        categoryMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = price,
                        onValueChange = { price = it },
                        label = { Text("Base Price") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    OutlinedTextField(description, { description = it }, label = { Text("Description") })
                }
            },
            confirmButton = {
                Button(shape = AppActionShape, onClick = {
                    val basePrice = price.toDoubleOrNull()
                    if (name.isBlank() || categoryId <= 0 || basePrice == null || basePrice < 0) {
                        Toast.makeText(context, "Enter a valid name, category, and price", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    ApiService.adminUpdateItem(
                        session.token, item.id, categoryId, name, basePrice, description
                    ) { result ->
                        result.onSuccess {
                            editingItem = null
                            refreshCount++
                            Toast.makeText(context, "Master item updated", Toast.LENGTH_SHORT).show()
                        }
                        result.onFailure { error ->
                            Toast.makeText(context, error.message ?: "Item update failed", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingItem = null }) { Text("Cancel") }
            }
        )
    }

    deletingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            title = { Text("Delete Master Item?") },
            text = { Text("Delete ${item.itemName}? Items referenced by project history may not be removable.") },
            confirmButton = {
                Button(shape = AppActionShape, onClick = {
                    ApiService.adminDeleteItem(session.token, item.id) { result ->
                        result.onSuccess {
                            deletingItem = null
                            refreshCount++
                            Toast.makeText(context, "Master item deleted", Toast.LENGTH_SHORT).show()
                        }
                        result.onFailure { error ->
                            Toast.makeText(context, error.message ?: "Item deletion failed", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deletingItem = null }) { Text("Cancel") }
            }
        )
    }

    deletingCategory?.let { category ->
        AlertDialog(
            onDismissRequest = { deletingCategory = null },
            title = { Text("Delete Category?") },
            text = { Text("Delete ${category.categoryName}? Categories with items may not be removable.") },
            confirmButton = {
                Button(shape = AppActionShape, onClick = {
                    ApiService.adminDeleteCategory(session.token, category.id) { result ->
                        result.onSuccess {
                            deletingCategory = null
                            refreshCount++
                            Toast.makeText(context, "Category deleted", Toast.LENGTH_SHORT).show()
                        }
                        result.onFailure { error ->
                            Toast.makeText(context, error.message ?: "Category deletion failed", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deletingCategory = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun AdminMasterItemScreenContent(
    userName: String = "Admin",
    selectedTab: Int = 0,
    onSelectTab: (Int) -> Unit = {},
    items: List<MasterItemDto> = emptyList(),
    categories: List<MasterCategoryDto> = emptyList(),
    onBack: () -> Unit = {},
    onAddClick: () -> Unit = {},
    onEditItem: (MasterItemDto) -> Unit = {},
    onDeleteItem: (MasterItemDto) -> Unit = {},
    onEditCategory: (MasterCategoryDto) -> Unit = {},
    onDeleteCategory: (MasterCategoryDto) -> Unit = {},
    onBottomNavigate: (AdminPage) -> Unit = {}
) {
    IntegraModernAdminMasterItemScreen(
        userName = userName,
        selectedTab = selectedTab,
        onSelectTab = onSelectTab,
        items = items,
        categories = categories,
        onBack = onBack,
        onAddClick = onAddClick,
        onEditItem = onEditItem,
        onDeleteItem = onDeleteItem,
        onEditCategory = onEditCategory,
        onDeleteCategory = onDeleteCategory,
        onBottomNavigate = onBottomNavigate
    )
}

// ==========================================
// 6. ADMIN DEALS REPORTS & COMMISSION APPROVAL
// ==========================================

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun AdminDealsReportsRoute(
    session: LoginSession,
    onBack: () -> Unit,
    onOpenDealDetails: (DealDetailSelection) -> Unit,
    onBottomNavigate: (AdminPage) -> Unit,
    onExpired: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var projects by remember { mutableStateOf<List<ProjectDto>>(emptyList()) }
    var approvals by remember { mutableStateOf<List<ApprovalDto>>(emptyList()) }
    var refreshCount by remember { mutableIntStateOf(0) }
    var commissionStatus by rememberSaveable { mutableStateOf<String?>(null) }
    val commissionPage = rememberCommissionPage(session.token, refresh = refreshCount, status = commissionStatus)
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Deal Approvals, 1 = Commissions
    var selectedRateApproval by remember { mutableStateOf<ApprovalDto?>(null) }
    var pendingPayout by remember { mutableStateOf<CommissionDto?>(null) }
    var commissionActionBusy by remember { mutableStateOf(false) }
    var agents by remember { mutableStateOf<List<UserProfileDto>>(emptyList()) }
    var agentsError by remember { mutableStateOf<String?>(null) }
    var agentsRefresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(session.token, agentsRefresh) {
        ApiService.adminAgents(session.token, null) { result ->
            result.onSuccess { agents = it; agentsError = null }
            result.onFailure { error ->
                if (error is ApiError && error.unauthorized) onExpired()
                else agentsError = error.message ?: "Failed to load agent names"
            }
        }
    }

    LaunchedEffect(session.token, refreshCount) {
        ApiService.adminProjects(session.token) { result ->
            result.onSuccess { payload ->
                projects = payload.projects
                approvals = payload.approvals
            }
            result.onFailure { err ->
                if (err is ApiError && err.unauthorized) onExpired()
            }
        }
    }

    selectedRateApproval?.let { approval ->
        IntegraAdminDealRateDialog(
            token = session.token,
            approvalId = approval.id,
            onDismiss = { selectedRateApproval = null },
            onUpdated = { refreshCount++ }
        )
    }

    val agentMap = remember(agents) { agents.associateBy { it.id } }

    pendingPayout?.let { comm ->
        var refNo by remember(comm.id) { mutableStateOf("") }
        var payoutNotes by remember(comm.id) { mutableStateOf("") }
        var proofUri by remember(comm.id) { mutableStateOf<Uri?>(null) }
        var proofFilename by remember(comm.id) { mutableStateOf<String?>(null) }

        val targetAgent = agentMap[comm.agentId]
        val agentName = targetAgent?.name ?: "Agent"
        val agentCode = targetAgent?.agentCode ?: "ID-${comm.agentId}"
        val agentPhone = targetAgent?.phoneNumber ?: "Not provided"

        val proofPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                proofUri = uri
                val cursor = context.contentResolver.query(uri, null, null, null, null)
                val name = cursor?.use {
                    val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (it.moveToFirst() && nameIndex >= 0) it.getString(nameIndex) else null
                } ?: "transfer_proof"
                proofFilename = name
            }
        }

        AlertDialog(
            onDismissRequest = { if (!commissionActionBusy) pendingPayout = null },
            title = { Text("Confirm commission payout") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFF1F5F9))
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Recipient Agent Details:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = AdminDarkBlue)
                            Text("• Name: $agentName ($agentCode)", fontSize = 11.sp, color = Color.Black)
                            Text("• Phone / Account: $agentPhone", fontSize = 11.sp, color = Color.Black)
                            Text("• Commission Amount: ${adminMoney(comm.totalCommissionAmount)}", fontWeight = FontWeight.Bold, color = AdminGreen, fontSize = 12.sp)
                        }
                    }

                    Text("Confirm transfer to above agent. Enter bank transfer reference and upload transfer proof file so the agent can verify.", fontSize = 11.sp)
                    OutlinedTextField(
                        value = refNo,
                        onValueChange = { refNo = it.take(100) },
                        label = { Text("Bank Transfer Ref / Receipt No.") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = payoutNotes,
                        onValueChange = { payoutNotes = it.take(500) },
                        label = { Text("Transfer Notes / Proof details") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = { proofPicker.launch(arrayOf("application/pdf", "image/png", "image/jpeg")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(proofFilename?.let { "Proof: $it" } ?: "Upload Transfer Proof (PDF/Image)")
                    }
                }
            },
            confirmButton = {
                Button(shape = AppActionShape, enabled = !commissionActionBusy, onClick = {
                    commissionActionBusy = true
                    scope.launch {
                        try {
                            var filePart: MultipartBody.Part? = null
                            val u = proofUri
                            if (u != null) {
                                try {
                                    val mime = context.contentResolver.getType(u) ?: "application/octet-stream"
                                    val ext = when (mime) {
                                        "application/pdf" -> "pdf"
                                        "image/png" -> "png"
                                        "image/jpeg" -> "jpg"
                                        else -> "jpg"
                                    }
                                    val bytes = withContext(Dispatchers.IO) {
                                        context.contentResolver.openInputStream(u)?.use { it.readBytes() }
                                    }
                                    if (bytes != null) {
                                        val reqBody = bytes.toRequestBody(mime.toMediaTypeOrNull())
                                        filePart = MultipartBody.Part.createFormData("file", "payout_proof_${System.currentTimeMillis()}.$ext", reqBody)
                                    }
                                } catch (e: Exception) {
                                    Toast.makeText(context, "File error: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }

                            ApiService.adminPayRemainingCommission(session.token, comm.id, refNo, payoutNotes, filePart) { result ->
                                commissionActionBusy = false
                                result.onSuccess {
                                    pendingPayout = null
                                    Toast.makeText(context, "Commission payout recorded with transfer proof", Toast.LENGTH_SHORT).show()
                                    refreshCount++
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "Payout failed", Toast.LENGTH_LONG).show()
                                }
                            }
                        } catch (e: Exception) {
                            commissionActionBusy = false
                            Toast.makeText(context, e.message ?: "Payout failed", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text(if (commissionActionBusy) "Processing..." else "Transferred") }
            },
            dismissButton = { TextButton(shape = AppActionShape, enabled = !commissionActionBusy, onClick = { pendingPayout = null }) { Text("Cancel") } }
        )
    }

    val pendingApprovals = approvals.filter { it.status == "pending" }
    val projectMap = remember(projects) { projects.associateBy { it.id } }

    Scaffold(
        containerColor = AdminBgGray,
        bottomBar = { AdminBottomBar(currentPage = AdminPage.DEALS_REPORTS, onNavigate = onBottomNavigate) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(AdminBgGray)
        ) {
            RoleTopBar(roleTitle = "Admin", userName = session.user.name)

            AdminSubHeader(title = "Deals Reports", onBack = onBack)

            // Top Summary Cards
            AdminStatRow {
                AdminStatCard(AdminGreen, "Pending Deal Reviews", "${pendingApprovals.size}")
                AdminStatCard(AdminDarkBlue, "Commissions on page", commissionPage.rows?.size?.toString() ?: "-")
            }

            Spacer(modifier = Modifier.height(6.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .shadow(3.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, Color(0xFFE4EBF5), RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AdminTabPill(
                        label = "Deal Approvals",
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    AdminTabPill(
                        label = "Commission Payouts",
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 }
                    )
                }
                HorizontalDivider(color = Color(0xFFE4EBF5), thickness = 1.dp)
                Spacer(modifier = Modifier.height(10.dp))

                if (selectedTab == 0) {
                    // Exclude projects that are already cancelled / no_deal
                    val nonCancelledProjects = projects.filter { p ->
                        !p.status.equals("no_deal", ignoreCase = true) &&
                                !p.status.equals("cancelled", ignoreCase = true)
                    }

                    if (nonCancelledProjects.isEmpty()) {
                        Text(
                            text = "No active or deal projects to review.",
                            color = Color.Gray,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        nonCancelledProjects.forEachIndexed { idx, proj ->
                            val pendingApp = pendingApprovals.firstOrNull { it.projectId == proj.id }
                            val accent = when (proj.status) {
                                "deal" -> AdminGreen
                                "follow_up" -> AdminPrimaryBlue
                                else -> AdminRed
                            }

                            AdminV3AccentCard(
                                accentColor = accent,
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 14.dp,
                                leftBorderWidth = 4.dp,
                                contentPadding = PaddingValues(12.dp)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = proj.clientName,
                                                color = Color.Black,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "Code: ${proj.projectCode} • Agent: ${proj.agentCode ?: "UPL-001"}",
                                                color = Color.DarkGray,
                                                fontSize = 9.5.sp
                                            )
                                            Text(
                                                text = "Status: ${proj.status.uppercase()} (${proj.stage})",
                                                color = accent,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }

                                        Column(horizontalAlignment = Alignment.End) {
                                            Text("Deal Worth", fontSize = 8.5.sp, color = Color.DarkGray)
                                            Text(
                                                text = adminMoney(proj.dealValue),
                                                color = Color.Black,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))
                                    ProjectProgressBar(proj.progressPercent, proj.progressMessage)
                                    Spacer(modifier = Modifier.height(10.dp))

                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(shape = AppActionShape, onClick = {
                                            onOpenDealDetails(DealDetailSelection(
                                                projectId = proj.id, clientName = proj.clientName,
                                                initialPrice = proj.dealValue,
                                                agentResponsible = proj.agentCode ?: "-"
                                            ))
                                        }) { Text("Details", fontSize = 11.sp) }
                                        if (pendingApp != null) {
                                            OutlinedButton(shape = AppActionShape, onClick = { selectedRateApproval = pendingApp }) {
                                                Text("Agree on rate", fontSize = 11.sp)
                                            }
                                        }
                                    }
                                    if (pendingApp != null) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Button(shape = AppActionShape,
                                                onClick = {
                                                    ApiService.adminReviewApproval(session.token, pendingApp.id, "approved") { result ->
                                                        result.onSuccess {
                                                            Toast.makeText(context, "Deal approved", Toast.LENGTH_SHORT).show()
                                                            refreshCount++
                                                        }.onFailure { error ->
                                                            Toast.makeText(context, error.message ?: "Commission rate not agreed", Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                                colors = ButtonDefaults.buttonColors(containerColor = AdminGreen)
                                            ) { Text("Approve Deal", fontSize = 11.sp) }
                                            OutlinedButton(shape = AppActionShape,
                                                onClick = {
                                                    ApiService.adminReviewApproval(session.token, pendingApp.id, "rejected", "Rejected by Admin") { result ->
                                                        result.onSuccess {
                                                            Toast.makeText(context, "Deal request rejected", Toast.LENGTH_SHORT).show()
                                                            refreshCount++
                                                        }.onFailure { error ->
                                                            Toast.makeText(context, error.message ?: "Failed to reject", Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("Reject", fontSize = 11.sp) }
                                        }
                                    }
                                }
                            }

                            if (idx < nonCancelledProjects.lastIndex) {
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                        }
                    }
                } else {
                    Text(
                        "Planned dates are informational only; Admin records payouts after transfer.",
                        color = Color.DarkGray,
                        fontSize = 11.sp
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(null to "All", "pending" to "Pending", "approved" to "Approved", "paid" to "Paid").forEach { (status, label) ->
                            FilterChip(
                                selected = commissionStatus == status,
                                onClick = { commissionStatus = status },
                                label = { Text(label) }
                            )
                        }
                    }
                    agentsError?.let { error ->
                        Text("Agent names unavailable: $error", color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                        OutlinedButton(onClick = { agentsRefresh++ }) { Text("Retry") }
                    }
                    CommissionPageControls(commissionPage, enabled = !commissionActionBusy)
                    if (commissionPage.rows?.isEmpty() == true) {
                        Text(
                            text = if (commissionPage.page == 0) "No commissions found for this filter." else "No commissions on this page.",
                            color = Color.DarkGray,
                            fontSize = 11.sp
                        )
                    }
                    commissionPage.rows?.takeIf { it.isNotEmpty() }?.let { commissions ->
                        commissions.forEach { comm ->
                            val agent = agentMap[comm.agentId]
                            AdminV3AccentCard(
                                accentColor = when (comm.payoutStatus) {
                                    "paid" -> AdminGreen
                                    "approved" -> AdminPrimaryBlue
                                    else -> AdminOlive
                                },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                                cornerRadius = 14.dp,
                                leftBorderWidth = 4.dp,
                                contentPadding = PaddingValues(12.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(projectMap[comm.projectId]?.clientName ?: "Project #${comm.projectId}", fontWeight = FontWeight.Bold)
                                    Text(
                                        if (agent == null) "Agent #${comm.agentId}" else "${agent.name} (${agent.agentCode})",
                                        color = Color.DarkGray, fontSize = 12.sp
                                    )
                                    Text(adminMoney(comm.totalCommissionAmount), fontWeight = FontWeight.Bold, color = AdminPrimaryBlue)
                                    Text("Rate: ${comm.commissionRatePercent}%", fontSize = 12.sp)
                                    Text("Status: ${comm.payoutStatus.replace('_', ' ')}", fontSize = 12.sp)
                                    Text("Planned payment: ${comm.plannedPayoutDate ?: "Not set"}", fontSize = 12.sp)
                                    when (comm.payoutStatus) {
                                        "pending" -> Button(shape = AppActionShape, enabled = !commissionActionBusy, onClick = {
                                            commissionActionBusy = true
                                            ApiService.adminApproveCommission(session.token, comm.id) { result ->
                                                commissionActionBusy = false
                                                result.onSuccess {
                                                    Toast.makeText(context, "Commission approved", Toast.LENGTH_SHORT).show()
                                                    refreshCount++
                                                }.onFailure { error ->
                                                    Toast.makeText(context, error.message ?: "Commission cannot be approved yet", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }) { Text("Approve") }
                                        "approved" -> Button(shape = AppActionShape, enabled = !commissionActionBusy, onClick = { pendingPayout = comm }) {
                                            Text("Mark Paid")
                                        }
                                        "paid" -> Text("Payment recorded", color = AdminGreen, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==========================================
// 7. ADMIN MASTER PROJECT (ACTIVE, DEALS, CANCELLED)
// ==========================================

@Composable
private fun AdminMasterProjectRoute(
    session: LoginSession,
    onBack: () -> Unit,
    onOpenDealDetails: (DealDetailSelection) -> Unit,
    onBottomNavigate: (AdminPage) -> Unit,
    onExpired: () -> Unit
) {
    var projects by remember { mutableStateOf<List<ProjectDto>>(emptyList()) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0=Active, 1=Deals, 2=Cancelled

    LaunchedEffect(session.token) {
        ApiService.adminProjects(session.token) { result ->
            result.onSuccess { payload ->
                projects = payload.projects
            }
            result.onFailure { err ->
                if (err is ApiError && err.unauthorized) onExpired()
            }
        }
    }

    val activeList = projects.filter { it.status == "follow_up" }
    val dealsList = projects.filter { it.status == "deal" }
    val cancelledList = projects.filter { it.status == "no_deal" || it.status == "cancelled" }

    val currentList = when (selectedTab) {
        0 -> activeList
        1 -> dealsList
        else -> cancelledList
    }
    val totalValue = activeList.sumOf { it.dealValue }

    Scaffold(
        containerColor = AdminBgGray,
        bottomBar = { AdminBottomBar(currentPage = AdminPage.MASTER_PROJECT, onNavigate = onBottomNavigate) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(AdminBgGray)
        ) {
            RoleTopBar(roleTitle = "Admin", userName = session.user.name)

            AdminSubHeader(title = "Master Project", onBack = onBack)

            // Top Summary Cards (Matching CRM Style)
            var showFullValue by remember { mutableStateOf(false) }
            val formattedValue = if (showFullValue || totalValue < 1_000_000.0) {
                adminMoney(totalValue)
            } else {
                val millions = totalValue / 1_000_000.0
                val str = String.format(java.util.Locale.US, "%.1f", millions)
                if (str.endsWith(".0")) "Rp ${str.dropLast(2)} M" else "Rp $str M"
            }
            
            AdminStatRow {
                AdminStatCard(
                    accentColor = AdminGreen, 
                    label = "Total Pipeline Value", 
                    value = formattedValue,
                    onClick = { showFullValue = !showFullValue }
                )
                AdminStatCard(AdminDarkBlue, "Total Projects", "${projects.size}")
            }

            Spacer(modifier = Modifier.height(6.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .shadow(3.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, Color(0xFFE4EBF5), RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AdminTabPill("Active", selectedTab == 0) { selectedTab = 0 }
                    Spacer(modifier = Modifier.width(6.dp))
                    AdminTabPill("Deals", selectedTab == 1) { selectedTab = 1 }
                    Spacer(modifier = Modifier.width(6.dp))
                    AdminTabPill("Cancelled", selectedTab == 2) { selectedTab = 2 }
                }
                HorizontalDivider(color = Color(0xFFE4EBF5), thickness = 1.dp)
                Spacer(modifier = Modifier.height(10.dp))

                val listToRender = currentList

                if (listToRender.isEmpty()) AdminV3EmptyState("No projects in this category yet.")

                listToRender.forEachIndexed { idx, p ->
                    val days = adminDaysSince(p.createdAt)
                    val accent = when (selectedTab) {
                        0 -> when {
                            idx % 3 == 0 || days > 30 -> AdminRed
                            idx % 3 == 1 || days >= 10 -> AdminOlive
                            else -> AdminGreen
                        }
                        1 -> AdminDarkBlue
                        else -> AdminRed
                    }

                    AdminV3AccentCard(
                        accentColor = accent,
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 14.dp,
                        leftBorderWidth = 4.dp,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = p.clientName,
                                        color = Color.Black,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Code: ${p.projectCode} • Stage: ${p.stage}",
                                        color = Color.Gray,
                                        fontSize = 9.5.sp
                                    )
                                    Text(
                                        text = "Since: ${adminDate(p.createdAt)}",
                                        color = Color.Gray,
                                        fontSize = 9.sp
                                    )
                                    Text(
                                        text = "Agent in Charge: ${p.agentCode ?: "DNL-001"}",
                                        color = Color.Gray,
                                        fontSize = 9.sp
                                    )
                                    if (selectedTab != 2) {
                                        Spacer(Modifier.height(4.dp))
                                        ProjectProgressBar(p.progressPercent, p.progressMessage)
                                    }
                                    if (selectedTab == 2 && !p.cancelReason.isNullOrBlank()) {
                                        Text(
                                            text = "Reason: ${p.cancelReason}",
                                            color = AdminRed,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }

                                when (selectedTab) {
                                    0 -> {
                                        val (badgeBg, badgeLabel) = when {
                                            idx % 3 == 0 || days > 30 -> Color(0xFFFF6E6E) to ">30 days"
                                            idx % 3 == 1 || days >= 10 -> Color(0xFFEAFF42) to "10 days"
                                            else -> Color(0xFF42E831) to "2 Days"
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(badgeBg)
                                                .padding(horizontal = 12.dp, vertical = 3.dp)
                                        ) {
                                            Text(badgeLabel, color = Color.Black, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    1 -> {
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text("Deals Worth", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                                            Text(
                                                text = adminMoney(p.dealValue),
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = Color.Black
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                modifier = Modifier.align(Alignment.End),
                                shape = AppActionShape,
                                onClick = {
                                        onOpenDealDetails(
                                            DealDetailSelection(
                                                projectId = p.id,
                                                clientName = p.clientName,
                                                initialPrice = p.dealValue,
                                                agentResponsible = p.agentCode ?: "DNL-001"
                                            )
                                        )
                                    }
                            ) {
                                Text("View Details")
                            }
                        }
                    }

                    if (idx < listToRender.lastIndex) {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            }
        }
    }
}

// ==========================================
// 8. ADMIN MASTER PAYMENTS (ONGOING, PAID, OVERDUE)
// ==========================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminMasterPaymentsRoute(
    session: LoginSession,
    onBack: () -> Unit,
    onOpenDealDetails: (DealDetailSelection) -> Unit,
    onBottomNavigate: (AdminPage) -> Unit,
    onExpired: () -> Unit
) {
    val context = LocalContext.current
    var invoices by remember { mutableStateOf<List<InvoiceDto>>(emptyList()) }
    var paidAmounts by remember { mutableStateOf<Map<Long, Double>>(emptyMap()) }
    var installmentPlans by remember { mutableStateOf<Map<Long, InstallmentPlanDto>>(emptyMap()) }
    var projects by remember { mutableStateOf<List<ProjectDto>>(emptyList()) }
    var refreshCount by remember { mutableIntStateOf(0) }
    var invoicePage by rememberSaveable { mutableIntStateOf(0) }
    var loadingInvoices by remember { mutableStateOf(true) }
    var invoiceLoadFailed by remember { mutableStateOf(false) }
    var savingPayment by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0=Ongoing, 1=Paid, 2=Overdue
    var showCreateInvoiceDialog by remember { mutableStateOf(false) }
    var showAgentInstallmentRequests by remember { mutableStateOf(false) }
    var pendingInvoicePayment by remember { mutableStateOf<InvoiceDto?>(null) }
    var pendingInstallmentPlan by remember { mutableStateOf<InvoiceDto?>(null) }
    var viewingInstallments by remember { mutableStateOf<InvoiceDto?>(null) }
    var receiptProjectId by remember { mutableStateOf<Long?>(null) }
    var installmentInvoice by remember { mutableStateOf<InvoiceDto?>(null) }
    var agreementPdf by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var buildingAgreement by remember { mutableStateOf(false) }
    LaunchedEffect(session.token, refreshCount, invoicePage) {
        loadingInvoices = true
        val requestedPage = invoicePage
        val requestedRefresh = refreshCount
        ApiService.adminPayments(session.token, requestedPage) { result ->
            if (invoicePage != requestedPage || refreshCount != requestedRefresh) return@adminPayments
            result.onSuccess { payload ->
                invoices = payload.invoices
                paidAmounts = payload.invoicePaidAmounts
                installmentPlans = payload.installmentPlans
                projects = payload.projects
                invoiceLoadFailed = false
            }
            result.onFailure { err ->
                invoiceLoadFailed = true
                if (err is ApiError && err.unauthorized) onExpired()
                else Toast.makeText(context, err.message ?: "Failed to load invoices", Toast.LENGTH_LONG).show()
            }
            loadingInvoices = false
        }
    }

    receiptProjectId?.let { projectId ->
        IntegraProjectInstallmentsDialog(
            token = session.token,
            projectId = projectId,
            role = session.user.role,
            onDismiss = { receiptProjectId = null }
        )
    }

    pendingInvoicePayment?.let { inv ->
        var amountInput by remember(inv.id) { mutableStateOf("") }
        val paid = paidAmounts[inv.id] ?: 0.0
        val remaining = invoiceRemaining(inv.totalAmount, paid)
        val amount = validInvoicePayment(amountInput, remaining)
        fun paymentFinished(result: Result<*>) {
            savingPayment = false
            pendingInvoicePayment = null
            loadingInvoices = true
            refreshCount++
            result.onSuccess {
                Toast.makeText(context, "Payment recorded", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                if (err is ApiError && err.unauthorized) onExpired()
                else Toast.makeText(context, err.message ?: "Failed to record payment", Toast.LENGTH_LONG).show()
            }
        }
        AlertDialog(
            onDismissRequest = { if (!savingPayment) pendingInvoicePayment = null },
            title = { Text("Record payment receipt") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Invoice: ${inv.invoiceNumber}")
                    Text("Paid: ${formatRupiah(paid)}")
                    Text("Remaining: ${formatRupiah(remaining)}")
                    Text("Record only payments already received from the client.")
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text("Amount received") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        enabled = !savingPayment,
                        isError = amountInput.isNotEmpty() && amount == null,
                        supportingText = {
                            if (amountInput.isNotEmpty() && amount == null) {
                                Text("Enter an amount above zero, up to the remaining balance, with at most 2 decimal places.")
                            }
                        }
                    )
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    Button(
                        shape = AppActionShape,
                        enabled = amount != null && !savingPayment,
                        onClick = {
                            if (amount != null) {
                                savingPayment = true
                                ApiService.adminCreatePayment(session.token, inv.id, amount.toDouble()) { paymentFinished(it) }
                            }
                        }
                    ) { Text("Record amount") }
                    TextButton(
                        shape = AppActionShape,
                        enabled = !savingPayment && remaining.signum() > 0,
                        onClick = {
                            savingPayment = true
                            ApiService.adminMarkInvoiceFullyPaid(session.token, inv.id) { paymentFinished(it) }
                        }
                    ) { Text("Record full remaining payment") }
                }
            },
            dismissButton = { TextButton(shape = AppActionShape, enabled = !savingPayment, onClick = { pendingInvoicePayment = null }) { Text("Cancel") } }
        )
    }

    pendingInstallmentPlan?.let { inv ->
        var monthsInput by remember(inv.id) { mutableStateOf("") }
        val months = monthsInput.toIntOrNull()?.takeIf { it in 2..10_000 }
        AlertDialog(
            onDismissRequest = { if (!savingPayment) pendingInstallmentPlan = null },
            title = { Text("Set monthly installments") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Invoice: ${inv.invoiceNumber}")
                    Text("Remaining: ${formatRupiah(invoiceRemaining(inv.totalAmount, paidAmounts[inv.id] ?: 0.0))}")
                    Text("The first installment is due on ${adminDate(inv.dueDate)}. Payments are applied to the earliest unpaid installments.")
                    Text("The schedule cannot be changed after creation.")
                    OutlinedTextField(
                        value = monthsInput,
                        onValueChange = { monthsInput = it },
                        label = { Text("Number of months") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        enabled = !savingPayment,
                        isError = monthsInput.isNotEmpty() && months == null,
                        supportingText = {
                            if (monthsInput.isNotEmpty() && months == null) Text("Enter a whole number from 2 to 10,000 months.")
                        }
                    )
                }
            },
            confirmButton = {
                Button(
                    shape = AppActionShape,
                    enabled = months != null && !savingPayment,
                    onClick = {
                        if (months != null) {
                            savingPayment = true
                            ApiService.adminCreateInstallmentPlan(session.token, inv.id, months) { result ->
                                savingPayment = false
                                result.onSuccess {
                                    pendingInstallmentPlan = null
                                    loadingInvoices = true
                                    refreshCount++
                                    Toast.makeText(context, "Installment schedule created", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    if (err is ApiError && err.unauthorized) onExpired()
                                    else Toast.makeText(context, err.message ?: "Failed to create schedule", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text("Create schedule") }
            },
            dismissButton = {
                TextButton(enabled = !savingPayment, onClick = { pendingInstallmentPlan = null }) { Text("Cancel") }
            }
        )
    }

    viewingInstallments?.let { inv ->
        val plan = installmentPlans[inv.id]
        if (plan != null) {
            AlertDialog(
                onDismissRequest = { viewingInstallments = null },
                title = { Text("Installment schedule (${plan.months} months)") },
                text = {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 400.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(plan.installments, key = { it.id }) { installment ->
                            Text(
                                "#${installment.installmentNumber}  ${adminDate(installment.dueDate)}\n" +
                                    "${formatRupiah(installment.paidAmount)} / ${formatRupiah(installment.amount)}  ${installment.status.uppercase()}"
                            )
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { viewingInstallments = null }) { Text("Close") } }
            )
        }
    }

    installmentInvoice?.let { inv ->
        var countInput by remember(inv.id) { mutableStateOf("3") }
        var firstDue by remember(inv.id) { mutableStateOf(LocalDate.now().plusMonths(1).toString()) }
        val count = countInput.toIntOrNull()?.takeIf { it in 2..12 }
        val paid = paidAmounts[inv.id] ?: 0.0
        val remaining = invoiceRemaining(inv.totalAmount, paid)
        AlertDialog(
            onDismissRequest = { if (!buildingAgreement) installmentInvoice = null },
            title = { Text("Installment agreement") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Invoice: ${inv.invoiceNumber}")
                    Text("Remaining balance: ${formatRupiah(remaining.toDouble())}")
                    Text("Creates a payment schedule with signature lines for the client and the agency.", fontSize = 12.sp)
                    OutlinedTextField(
                        value = countInput,
                        onValueChange = { countInput = it.filter(Char::isDigit).take(2) },
                        label = { Text("Number of installments (2-12)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = count == null
                    )
                    OutlinedButton(shape = AppActionShape, onClick = {
                        val initial = LocalDate.parse(firstDue)
                        android.app.DatePickerDialog(context, { _, y, m, d ->
                            firstDue = LocalDate.of(y, m + 1, d).toString()
                        }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
                    }) { Text("First due date: $firstDue") }
                }
            },
            confirmButton = {
                Button(
                    shape = AppActionShape,
                    enabled = count != null && remaining.signum() > 0 && !buildingAgreement,
                    onClick = {
                        buildingAgreement = true
                        ApiService.adminInstallmentAgreementPdf(session.token, inv.id, count!!, firstDue) { res ->
                            buildingAgreement = false
                            res.onSuccess {
                                agreementPdf = "Installment_${inv.invoiceNumber}.pdf" to it
                                installmentInvoice = null
                            }
                            res.onFailure { err ->
                                if (err is ApiError && err.unauthorized) onExpired()
                                else Toast.makeText(context, err.message ?: "Failed to create the agreement", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) { Text(if (buildingAgreement) "Creating..." else "Preview agreement") }
            },
            dismissButton = { TextButton(shape = AppActionShape, enabled = !buildingAgreement, onClick = { installmentInvoice = null }) { Text("Cancel") } }
        )
    }
    agreementPdf?.let { (name, bytes) ->
        PdfPreviewDialog(title = "Installment agreement", fileName = name, bytes = bytes, onDismiss = { agreementPdf = null })
    }

    val projectMap = remember(projects) { projects.associateBy { it.id } }
    val ongoingList = invoices.filter { it.status != "paid" }
    val paidList = invoices.filter { it.status == "paid" }
    val overdueList = invoices.filter { invoice ->
        val due = invoiceNextDueDate(invoice, installmentPlans[invoice.id])?.take(10)
        invoice.status != "paid" && !due.isNullOrBlank() &&
            runCatching { java.time.LocalDate.parse(due).isBefore(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Jakarta"))) }.getOrDefault(false)
    }

    val currentList = when (selectedTab) {
        0 -> ongoingList
        1 -> paidList
        else -> overdueList
    }

    Scaffold(
        containerColor = AdminBgGray,
        bottomBar = { AdminBottomBar(currentPage = AdminPage.MASTER_PAYMENTS, onNavigate = onBottomNavigate) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(AdminBgGray)
        ) {
            RoleTopBar(roleTitle = "Admin", userName = session.user.name)

            AdminSubHeader(
                title = "Master Payments",
                onBack = onBack,
                trailingContent = {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(AdminPrimaryBlue)
                            .clickable { showCreateInvoiceDialog = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Create Invoice",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            )

            // Top Summary Cards
            AdminStatRow {
                AdminStatCard(AdminGreen, "Paid on this page", if (loadingInvoices || invoiceLoadFailed) "-" else "${paidList.size}")
                AdminStatCard(AdminRed, "Ongoing on this page", if (loadingInvoices || invoiceLoadFailed) "-" else "${ongoingList.size}")
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(shape = AppActionShape, enabled = !loadingInvoices && invoicePage > 0, onClick = {
                    loadingInvoices = true
                    invoicePage--
                }) { Text("Previous") }
                Text(if (loadingInvoices) "Loading page ${invoicePage + 1}..." else "Page ${invoicePage + 1}", fontSize = 12.sp)
                TextButton(shape = AppActionShape, enabled = !loadingInvoices && !invoiceLoadFailed && invoicePageHasNext(invoicePage, invoices.size), onClick = {
                    loadingInvoices = true
                    invoicePage++
                }) { Text("Next") }
            }
            if (!loadingInvoices && !invoiceLoadFailed && invoicePageAtLimit(invoicePage, invoices.size)) {
                Text("API page limit reached; older invoices may not be shown.", color = AdminRed, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp))
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .shadow(3.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, Color(0xFFE4EBF5), RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AdminTabPill("Ongoing", selectedTab == 0) { selectedTab = 0 }
                    Spacer(modifier = Modifier.width(6.dp))
                    AdminTabPill("Paid", selectedTab == 1) { selectedTab = 1 }
                    Spacer(modifier = Modifier.width(6.dp))
                    AdminTabPill("Overdue", selectedTab == 2) { selectedTab = 2 }
                }
                HorizontalDivider(color = Color(0xFFE4EBF5), thickness = 1.dp)
                Spacer(modifier = Modifier.height(10.dp))

                Text("Filters apply to this page. Use Next to see older invoices.", color = Color.DarkGray, fontSize = 10.sp)
                val listToRender = if (loadingInvoices || invoiceLoadFailed) emptyList() else currentList

                if (!loadingInvoices && !invoiceLoadFailed && listToRender.isEmpty()) AdminV3EmptyState("No invoices in this category on this page.")

                listToRender.forEachIndexed { idx, inv ->
                    val proj = projectMap[inv.projectId]
                    val clientTitle = proj?.clientName ?: "Project #${inv.projectId}"
                    val paid = paidAmounts[inv.id] ?: 0.0
                    val remaining = invoiceRemaining(inv.totalAmount, paid)
                    val plan = installmentPlans[inv.id]
                    val nextDue = invoiceNextDueDate(inv, plan)
                    val accent = when (selectedTab) {
                        0 -> AdminPrimaryBlue
                        1 -> AdminGreen
                        else -> AdminRed
                    }

                    AdminV3AccentCard(
                        accentColor = accent,
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 14.dp,
                        leftBorderWidth = 4.dp,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = clientTitle,
                                        color = Color.Black,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Invoice: ${inv.invoiceNumber} (${inv.invoiceType.uppercase()})",
                                        color = Color.DarkGray,
                                        fontSize = 9.5.sp
                                    )
                                    Text(
                                        text = if (nextDue == null) "Installments completed" else "Due Date: ${adminDate(nextDue)}",
                                        color = if (selectedTab == 2) AdminRed else Color.DarkGray,
                                        fontSize = 9.sp,
                                        fontWeight = if (selectedTab == 2) FontWeight.Bold else FontWeight.Normal
                                    )
                                }

                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = formatRupiah(inv.totalAmount),
                                        color = Color.Black,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            if (inv.status != "paid") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(bottom = 4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(AdminRed)
                                    )
                                    Text(
                                        "ACTION REQUIRED: REVIEW PAYMENT PROOF",
                                        color = AdminRed,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Text("Paid: ${formatRupiah(paid)}  •  Remaining: ${formatRupiah(remaining)}", color = Color.DarkGray, fontSize = 10.sp)
                            Text("Status: ${inv.status.uppercase()}", color = Color.DarkGray, fontSize = 9.sp)
                            Text(if (plan == null) "Payment: Full / custom amount" else "Payment: ${plan.months} monthly installments", color = Color.DarkGray, fontSize = 9.sp)
                            Spacer(modifier = Modifier.height(8.dp))

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    shape = AppActionShape,
                                    onClick = {
                                            onOpenDealDetails(
                                                DealDetailSelection(
                                                    projectId = inv.projectId,
                                                    clientName = clientTitle,
                                                    initialPrice = inv.totalAmount
                                                )
                                            )
                                        }
                                ) {
                                    Text("See Details", fontSize = 11.sp)
                                }

                                OutlinedButton(
                                    shape = AppActionShape,
                                    colors = if (inv.status != "paid") ButtonDefaults.outlinedButtonColors(contentColor = AdminRed) else ButtonDefaults.outlinedButtonColors(),
                                    border = BorderStroke(1.dp, if (inv.status != "paid") AdminRed else Color(0xFFCCCCCC)),
                                    onClick = { receiptProjectId = inv.projectId }
                                ) {
                                    Text("Review payment proof", fontSize = 11.sp, fontWeight = if (inv.status != "paid") FontWeight.Bold else FontWeight.Normal)
                                }

                                if (plan != null) {
                                    OutlinedButton(shape = AppActionShape, onClick = { viewingInstallments = inv }) {
                                        Text("View installments", fontSize = 11.sp)
                                    }
                                } else if (inv.status != "paid") {
                                    OutlinedButton(
                                        shape = AppActionShape,
                                        enabled = !loadingInvoices && !invoiceLoadFailed,
                                        onClick = { pendingInstallmentPlan = inv }
                                    ) {
                                        Text("Set installments", fontSize = 11.sp)
                                    }
                                }

                                if (selectedTab != 1) {
                                    OutlinedButton(
                                        shape = AppActionShape,
                                        enabled = remaining.signum() > 0,
                                        onClick = { installmentInvoice = inv }
                                    ) {
                                        Text("Installment agreement", fontSize = 11.sp)
                                    }
                                    Button(
                                        shape = AppActionShape,
                                        enabled = !loadingInvoices && !invoiceLoadFailed,
                                        onClick = { pendingInvoicePayment = inv }
                                    ) {
                                        Text("Record payment", fontSize = 11.sp)
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(AdminGreen.copy(alpha = 0.15f))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("PAID", color = AdminGreen, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    if (idx < listToRender.lastIndex) {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            }
        }
    }

    if (showCreateInvoiceDialog) {
        val dealProjects = projects.filter { it.status == "deal" }
        var selectedProjectId by remember { mutableStateOf(dealProjects.firstOrNull()?.id) }
        var projectMenuOpen by remember { mutableStateOf(false) }
        var amountInput by remember { mutableStateOf("") }
        var dueDate by remember { mutableStateOf(LocalDate.now(ZoneId.of("Asia/Jakarta")).plusDays(30)) }
        var creatingInvoice by remember { mutableStateOf(false) }
        val selectedProject = dealProjects.firstOrNull { it.id == selectedProjectId }
        val invoiceAmount = amountInput.takeIf { it.matches(Regex("""\d+(\.\d{1,2})?""")) }
            ?.toBigDecimalOrNull()?.takeIf { it > java.math.BigDecimal.ZERO }

        AlertDialog(
            onDismissRequest = { if (!creatingInvoice) showCreateInvoiceDialog = false },
            title = { Text("Create Client Invoice", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (dealProjects.isEmpty()) {
                        Text("No Deal project is available. Invoices can only be created for Deal projects.", color = AdminRed, fontSize = 12.sp)
                    } else {
                        Box {
                            OutlinedButton(
                                shape = AppActionShape,
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !creatingInvoice,
                                onClick = { projectMenuOpen = true }
                            ) {
                                Text(
                                    selectedProject?.let { "${it.projectCode} - ${it.clientName}" } ?: "Select project",
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            DropdownMenu(expanded = projectMenuOpen, onDismissRequest = { projectMenuOpen = false }) {
                                dealProjects.forEach { project ->
                                    DropdownMenuItem(
                                        text = { Text("${project.projectCode} - ${project.clientName}") },
                                        onClick = { selectedProjectId = project.id; projectMenuOpen = false }
                                    )
                                }
                            }
                        }
                        selectedProject?.let { Text("Deal value: ${formatRupiah(it.dealValue)}", fontSize = 11.sp, color = Color.DarkGray) }
                    }
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text("Invoice amount (Rp)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        enabled = !creatingInvoice,
                        isError = amountInput.isNotEmpty() && invoiceAmount == null,
                        supportingText = {
                            if (amountInput.isNotEmpty() && invoiceAmount == null) Text("Enter an amount above zero with at most 2 decimal places.")
                        }
                    )
                    OutlinedButton(
                        shape = AppActionShape,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !creatingInvoice,
                        onClick = {
                            val today = LocalDate.now(ZoneId.of("Asia/Jakarta"))
                            DatePickerDialog(context, { _, year, month, day ->
                                dueDate = LocalDate.of(year, month + 1, day)
                            }, dueDate.year, dueDate.monthValue - 1, dueDate.dayOfMonth).apply {
                                datePicker.minDate = today.atStartOfDay(ZoneId.of("Asia/Jakarta")).toInstant().toEpochMilli()
                            }.show()
                        }
                    ) { Text("Due date: ${adminDate(dueDate.toString())}") }
                }
            },
            confirmButton = {
                Button(
                    shape = AppActionShape,
                    enabled = !creatingInvoice && selectedProject != null && invoiceAmount != null,
                    onClick = {
                        val project = selectedProject ?: return@Button
                        val amt = invoiceAmount ?: return@Button
                        creatingInvoice = true
                        ApiService.adminCreateInvoice(
                            token = session.token,
                            projectId = project.id,
                            totalAmount = amt.toDouble(),
                            dueDate = dueDate.toString()
                        ) { res ->
                            creatingInvoice = false
                            res.onSuccess {
                                showCreateInvoiceDialog = false
                                loadingInvoices = true
                                refreshCount++
                                Toast.makeText(context, "Invoice created!", Toast.LENGTH_SHORT).show()
                            }
                            res.onFailure { e ->
                                if (e is ApiError && e.unauthorized) onExpired()
                                else Toast.makeText(context, e.message ?: "Failed to create invoice", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(enabled = !creatingInvoice, onClick = { showCreateInvoiceDialog = false }) { Text("Cancel") }
            }
        )
    }
    if (showAgentInstallmentRequests) {
        IntegraAdminInstallmentRequestsDialog(
            token = session.token,
            onDismiss = { showAgentInstallmentRequests = false },
            onApproved = { refreshCount++ }
        )
    }
}

// ==========================================
// 9. ADMIN BROADCAST SCREEN
// ==========================================

@Composable
private fun AdminBroadcastRoute(
    session: LoginSession,
    onBack: () -> Unit,
    onBottomNavigate: (AdminPage) -> Unit,
    onExpired: () -> Unit
) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var audience by rememberSaveable { mutableStateOf("all") }
    var notifications by remember { mutableStateOf<List<NotificationDto>>(emptyList()) }
    var refreshCount by remember { mutableIntStateOf(0) }
    var selectedNotif by remember { mutableStateOf<NotificationDto?>(null) }

    LaunchedEffect(session.token, refreshCount) {
        ApiService.adminHome(session.token) { result ->
            result.onSuccess { payload ->
                notifications = payload.notifications
            }
            result.onFailure { err ->
                if (err is ApiError && err.unauthorized) onExpired()
            }
        }
    }

    Scaffold(
        containerColor = AdminBgGray,
        bottomBar = { AdminBottomBar(currentPage = AdminPage.BROADCAST, onNavigate = onBottomNavigate) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(AdminBgGray)
        ) {
            RoleTopBar(roleTitle = "Admin", userName = session.user.name)

            AdminSubHeader(title = "Broadcast", onBack = onBack)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .shadow(3.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, Color(0xFFE4EBF5), RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Text("Create Broadcast", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF18233D))
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Title") },
                    placeholder = { Text("Judul pengumuman") },
                    shape = RoundedCornerShape(16.dp)
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                    label = { Text("Announcements") },
                    placeholder = { Text("Write a message for all agents...") },
                    shape = RoundedCornerShape(16.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))
                Text("Broadcast recipients", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("all" to "All", "upline" to "Upline", "downline" to "Downline").forEach { (key, label) ->
                        FilterChip(selected = audience == key, onClick = { audience = key }, label = { Text(label, fontSize = 11.sp) })
                    }
                }

                Button(
                    onClick = {
                        if (title.isBlank() || message.isBlank()) {
                            Toast.makeText(context, "Please fill Title and Announcements", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        ApiService.adminBroadcast(
                            session.token, title, message,
                            roles = when (audience) { "upline" -> listOf("upline"); "downline" -> listOf("downline"); else -> null }
                        ) { res ->
                            res.onSuccess { r ->
                                Toast.makeText(context, "Broadcast sent to ${r.recipients} agents!", Toast.LENGTH_SHORT).show()
                                title = ""
                                message = ""
                                refreshCount++
                            }
                            res.onFailure { e ->
                                Toast.makeText(context, e.message ?: "Broadcast failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AdminPrimaryBlue),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = "Send Broadcast",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "Previous Broadcast",
                    color = Color.Black,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))

                val listToRender = notifications.take(5)

                if (listToRender.isEmpty()) AdminV3EmptyState("There are no previous broadcasts.")

                listToRender.forEachIndexed { idx, n ->
                    AdminV3AccentCard(
                        accentColor = AdminGreen,
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 12.dp,
                        leftBorderWidth = 4.dp,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.Notifications,
                                    contentDescription = null,
                                    tint = Color.Black,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = n.title,
                                    color = Color.Black,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = n.message,
                                color = Color.DarkGray,
                                fontSize = 10.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Date : ${adminDate(n.createdAt)}",
                                    color = Color.Black,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                OutlinedButton(
                                    shape = AppActionShape,
                                    onClick = { selectedNotif = n }
                                ) {
                                    Text("See Details")
                                }
                            }
                        }
                    }

                    if (idx < listToRender.lastIndex) {
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }

    selectedNotif?.let { n ->
        AlertDialog(
            onDismissRequest = { selectedNotif = null },
            title = { Text(n.title, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = { Text(n.message, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = { selectedNotif = null }) {
                    Text("Close")
                }
            }
        )
    }
}

// ==========================================
// 10. ADMIN EXPORT REPORTS SCREEN (ALL 10 MODULES + PDF/EXCEL)
// ==========================================

@Composable
private fun AdminExportReportsRoute(
    session: LoginSession,
    onBack: () -> Unit,
    onBottomNavigate: (AdminPage) -> Unit,
    onExpired: () -> Unit
) {
    val context = LocalContext.current
    var reportPreviewTitle by remember { mutableStateOf<String?>(null) }
    var reportPdf by remember { mutableStateOf<ByteArray?>(null) }
    var reportPdfName by remember { mutableStateOf("report.pdf") }
    var selectedFormat by rememberSaveable { mutableStateOf("PDF") }
    var reportFrom by rememberSaveable { mutableStateOf("") }
    var reportTo by rememberSaveable { mutableStateOf("") }
    var exportedFiles by remember { mutableStateOf<List<String>?>(null) }
    val selectedReports = remember { mutableStateListOf<String>() }
    var exporting by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }

    fun englishReportLabel(label: String) = when (label) {
        "Agen" -> "Agent"
        "Peran" -> "Role"
        "Total Proyek" -> "Total Projects"
        "Konversi (%)" -> "Conversion (%)"
        "Nilai Deal" -> "Deal Value"
        "Proyek" -> "Project"
        "Tanggal Deal" -> "Deal Date"
        "Penerima" -> "Recipient"
        "Jenis Agen" -> "Agent Type"
        "Nilai Bagi Hasil" -> "Revenue Share"
        "Status Pembayaran Komisi" -> "Commission Payment Status"
        "Batal" -> "Cancelled"
        "Klien" -> "Client"
        "Bukti Pembayaran" -> "Payment Receipt"
        "Jumlah Dibayar" -> "Amount Paid"
        "Tanggal Pembayaran" -> "Payment Date"
        "Metode Pembayaran" -> "Payment Method"
        "Jatuh Tempo" -> "Due Date"
        "Total Tagihan" -> "Total Invoiced"
        "Sudah Dibayar" -> "Paid"
        "Sisa Tagihan" -> "Outstanding Balance"
        "Hari Terlambat" -> "Days Overdue"
        "Umur Pembayaran" -> "Payment Aging"
        "Alasan" -> "Reason"
        "Terakhir Diperbarui" -> "Last Updated"
        "Tanggal Bergabung" -> "Join Date"
        "Nilai Deal Downline" -> "Downline Deal Value"
        "Komisi Downline" -> "Downline Commission"
        "Kategori" -> "Category"
        "Jumlah Proyek" -> "Project Count"
        "Jumlah Deal" -> "Deal Count"
        "Nilai Item Deal" -> "Deal Item Value"
        "Tahap" -> "Stage"
        "Potensi Pendapatan" -> "Potential Revenue"
        "Konversi Historis (%)" -> "Historical Conversion (%)"
        "Estimasi Pendapatan" -> "Estimated Revenue"
        "Catatan" -> "Notes"
        "Proyek Aktif" -> "Active Projects"
        "Jumlah Pembayaran" -> "Payment Count"
        "Jumlah Invoice" -> "Invoice Count"
        else -> label
    }

    val primaryReports = listOf(
        "Deal Summary & Project Value" to "deal-summary",
        "Project Conversion" to "project-conversion",
        "Commission Sharing" to "commission-sharing",
        "Receivables & Payment Aging" to "aging-payment",
        "Agent Performance" to "agent-performance"
    )

    val additionalBookReports = listOf(
        "Payments & Transaction History" to "payment-history",
        "Cancelled Project Analysis" to "cancel-analysis",
        "Agent Hierarchy Productivity" to "agent-hierarchy",
        "Project Category Portfolio" to "project-category",
        "Potential Revenue Forecast" to "revenue-forecast"
    )

    fun validPeriod(): Boolean {
        val from = runCatching { if (reportFrom.isBlank()) null else java.time.LocalDate.parse(reportFrom.trim()) }.getOrElse {
            Toast.makeText(context, "Start date must use YYYY-MM-DD format", Toast.LENGTH_SHORT).show()
            return false
        }
        val to = runCatching { if (reportTo.isBlank()) null else java.time.LocalDate.parse(reportTo.trim()) }.getOrElse {
            Toast.makeText(context, "End date must use YYYY-MM-DD format", Toast.LENGTH_SHORT).show()
            return false
        }
        if (from != null && to != null && from.isAfter(to)) {
            Toast.makeText(context, "Start date must be before the end date", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    fun pickReportDate(current: String, onSelected: (String) -> Unit) {
        val initial = current.takeIf { it.isNotBlank() }?.let { LocalDate.parse(it) } ?: LocalDate.now()
        DatePickerDialog(context, { _, year, month, day ->
            onSelected(LocalDate.of(year, month + 1, day).toString())
        }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
    }

    fun downloadReports(types: List<String>, format: String, from: String?, to: String?) {
        if (types.isEmpty() || exporting) return
        exporting = true
        selectedReports.clear()
        val savedPaths = mutableListOf<String>()
        fun downloadNext(index: Int) {
            if (index == types.size) {
                exporting = false
                exportedFiles = savedPaths.toList()
                return
            }
            ApiService.adminDownloadReportFile(context, session.token, types[index], format, from, to) { result ->
                result.onSuccess { savedPath ->
                    savedPaths.add(savedPath)
                    downloadNext(index + 1)
                }
                result.onFailure { err ->
                    exporting = false
                    if (err is ApiError && err.unauthorized) onExpired()
                    else Toast.makeText(context, "Failed to download ${types[index]} (${index} completed): ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
        downloadNext(0)
    }

    fun loadReport(label: String, typeKey: String) {
        if (!validPeriod() || loading) return
        val from = reportFrom.trim().ifBlank { null }
        val to = reportTo.trim().ifBlank { null }
        loading = true
        ApiService.adminReportPdf(
            session.token, typeKey, from = from, to = to
        ) { res ->
            loading = false
            res.onSuccess { bytes ->
                reportPreviewTitle = label
                reportPdfName = "Integra_${typeKey}.pdf"
                reportPdf = bytes
            }
            res.onFailure { err ->
                if (err is ApiError && err.unauthorized) onExpired()
                else Toast.makeText(context, err.message ?: "Failed to load reports", Toast.LENGTH_LONG).show()
            }
        }
    }

    Scaffold(
        containerColor = AdminBgGray,
        bottomBar = { AdminBottomBar(currentPage = AdminPage.EXPORT_REPORTS, onNavigate = onBottomNavigate) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(AdminBgGray)
        ) {
            RoleTopBar(roleTitle = "Admin", userName = session.user.name)

            AdminSubHeader(title = "Export Reports", onBack = onBack)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .shadow(3.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, Color(0xFFE4EBF5), RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Select reports",
                        color = Color.Black,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("PDF", "Excel").forEach { fmt ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selectedFormat == fmt) AdminPrimaryBlue else AdminFieldGray)
                                    .clickable { selectedFormat = fmt }
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = fmt,
                                    color = if (selectedFormat == fmt) Color.White else Color.Black,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Text("Date range (optional)", fontWeight = FontWeight.SemiBold, color = AdminPrimaryBlue)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(shape = AppActionShape, onClick = { pickReportDate(reportFrom) { reportFrom = it } }, modifier = Modifier.weight(1f)) {
                        Text(if (reportFrom.isBlank()) "From" else reportFrom)
                    }
                    OutlinedButton(shape = AppActionShape, onClick = { pickReportDate(reportTo) { reportTo = it } }, modifier = Modifier.weight(1f)) {
                        Text(if (reportTo.isBlank()) "To" else reportTo)
                    }
                }
                if (reportFrom.isNotBlank() || reportTo.isNotBlank()) {
                    TextButton(onClick = { reportFrom = ""; reportTo = "" }) { Text("Clear dates") }
                }

                primaryReports.forEach { (label, typeKey) ->
                    AdminV3AccentCard(
                        accentColor = AdminPrimaryBlue,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .clickable { loadReport(label, typeKey) },
                        cornerRadius = 14.dp,
                        leftBorderWidth = 4.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = typeKey in selectedReports,
                                    onCheckedChange = { checked ->
                                        if (checked) selectedReports.add(typeKey) else selectedReports.remove(typeKey)
                                    }
                                )
                                Text(
                                    text = label,
                                    color = Color.Black,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = "Preview",
                                tint = AdminGreen,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "More reports",
                    color = Color.Black,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )

                additionalBookReports.forEach { (label, typeKey) ->
                    AdminV3AccentCard(
                        accentColor = AdminGreen,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .clickable { loadReport(label, typeKey) },
                        cornerRadius = 12.dp,
                        leftBorderWidth = 4.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = typeKey in selectedReports,
                                    onCheckedChange = { checked ->
                                        if (checked) selectedReports.add(typeKey) else selectedReports.remove(typeKey)
                                    }
                                )
                                Text(
                                    text = label,
                                    color = Color.Black,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = "Preview",
                                tint = AdminPrimaryBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Text("Tap a report name to preview it, or select it to export.", fontSize = 11.sp)
                Button(shape = AppActionShape,
                    onClick = {
                        if (validPeriod()) downloadReports(
                            selectedReports.toList(), selectedFormat,
                            reportFrom.trim().ifBlank { null }, reportTo.trim().ifBlank { null }
                        )
                    },
                    enabled = selectedReports.isNotEmpty() && !exporting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (exporting) "Downloading..." else "Export ${selectedReports.size} reports ($selectedFormat)")
                }
            }
        }
    }

    reportPdf?.let { bytes ->
        PdfPreviewDialog(
            title = reportPreviewTitle ?: "Report",
            fileName = reportPdfName,
            bytes = bytes,
            onDismiss = { reportPdf = null; reportPreviewTitle = null }
        )
    }

    exportedFiles?.let { paths ->
        AlertDialog(
            onDismissRequest = { exportedFiles = null },
            icon = { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = AdminGreen) },
            title = { Text("Export completed successfully", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("${paths.size} reports saved to your device.")
                    paths.forEach { path ->
                        Text(path, fontSize = 12.sp, color = Color.DarkGray)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { exportedFiles = null }) { Text("OK") }
            }
        )
    }
}

@Composable
private fun AdminTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.clickable { onClick() },
        color = if (selected) AdminPrimaryBlue else Color(0xFFF0F4FA),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            color = if (selected) Color.White else Color(0xFF64738E),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

// ==========================================
// PREVIEWS FOR UPDATED ADMIN SCREENS
// ==========================================

@Preview(showBackground = true, widthDp = 360, heightDp = 740)
@Composable
fun AdminHomeScreenPreview() {
    AdminHomeScreenContent()
}

@Preview(showBackground = true, widthDp = 360, heightDp = 740)
@Composable
fun AdminAgentsHubPreview() {
    AdminAgentsHubScreen()
}

@Preview(showBackground = true, widthDp = 360, heightDp = 740)
@Composable
fun AdminMasterItemPreview() {
    AdminMasterItemScreenContent()
}
