package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.RequestPage
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AllowedAppEntity
import com.example.data.local.UserRole
import com.example.ui.screens.appVisualSpec
import com.example.ui.theme.AmberShift
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TealTelemetry

enum class StaffSearchCategory(val label: String) {
    ALL("All"),
    MODULES("Modules"),
    ACTIONS("Quick Actions"),
    WORK_APPS("Work Apps")
}

sealed class StaffSearchTarget {
    data object OpenHomeApps : StaffSearchTarget()
    data object OpenFloorsAndComplaints : StaffSearchTarget()
    data object OpenProfileAndFamily : StaffSearchTarget()
    data object OpenSupervisorCalls : StaffSearchTarget()
    data object OpenCallLogs : StaffSearchTarget()
    data object OpenShiftAndRoster : StaffSearchTarget()
    data object OpenQrCheckIn : StaffSearchTarget()
    data object OpenQrCheckOut : StaffSearchTarget()
    data object OpenDutyPhotoCapture : StaffSearchTarget()
    data object OpenEarlyLogoutRequests : StaffSearchTarget()
    data object OpenEssentialControls : StaffSearchTarget()
    data object OpenFeedbackDialog : StaffSearchTarget()
    data object OpenChangePassword : StaffSearchTarget()
    data object OpenAppLogoutOtp : StaffSearchTarget()
    data object OpenNotificationShieldSettings : StaffSearchTarget()
    data object TriggerShiftLogin : StaffSearchTarget()
    data object TriggerShiftLogout : StaffSearchTarget()
    data object TriggerCloudSync : StaffSearchTarget()
    data class LaunchApprovedWorkApp(val app: AllowedAppEntity) : StaffSearchTarget()
}

data class StaffSearchItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: StaffSearchCategory,
    val keywords: List<String>,
    val target: StaffSearchTarget,
    val badgeLabel: String? = null
)

/**
 * Pure, role-enforced Global Search catalog & relevance engine for Staff Mode.
 *
 * Security & Permission Guarantee:
 * - Strictly builds entries ONLY for `UserRole.EMPLOYEE`.
 * - NEVER exposes Admin Console, Super Admin tools, Staff Master Excel, Geofence Settings,
 *   Company Configuration, Duty Policy Editor, or disabled corporate applications.
 */
object StaffGlobalSearchEngine {

    fun buildAuthorizedCatalog(
        role: String?,
        allowedApps: List<AllowedAppEntity>,
        hasActiveShift: Boolean,
        canCaptureDutyPhotos: Boolean = true
    ): List<StaffSearchItem> {
        if (role != UserRole.EMPLOYEE) return emptyList()

        val items = mutableListOf(
            // Core Staff Modules & Tabs
            StaffSearchItem(
                id = "module_home_apps",
                title = "Home & Approved Work Apps",
                subtitle = "Main launcher, live clock, shift controls & approved corporate apps",
                category = StaffSearchCategory.MODULES,
                keywords = listOf("home", "launcher", "apps", "dashboard", "clock", "work", "main"),
                target = StaffSearchTarget.OpenHomeApps,
                badgeLabel = "Apps Tab"
            ),
            StaffSearchItem(
                id = "module_floors_complaints",
                title = "Floors & Cleaning Complaints",
                subtitle = "View assigned floor tasks, claim complaints & complete with photo proof",
                category = StaffSearchCategory.MODULES,
                keywords = listOf(
                    "floor", "floors", "cleaning", "housekeeping", "complaint", "complaints",
                    "ticket", "task", "tasks", "restroom", "washroom", "maintenance"
                ),
                target = StaffSearchTarget.OpenFloorsAndComplaints,
                badgeLabel = "Floors Tab"
            ),
            StaffSearchItem(
                id = "module_supervisor_calls",
                title = "On-Duty Supervisors & Shift Contacts",
                subtitle = "Priority shift mobile numbers, on-duty supervisor board & direct dial",
                category = StaffSearchCategory.MODULES,
                keywords = listOf(
                    "supervisor", "supervisors", "call", "calls", "phone", "shift mobile",
                    "contact", "contacts", "manager", "help", "support", "on duty", "ladies", "gents"
                ),
                target = StaffSearchTarget.OpenSupervisorCalls,
                badgeLabel = "Calls Tab"
            ),
            StaffSearchItem(
                id = "module_call_logs",
                title = "Work Call Log & Duration Timer",
                subtitle = "Track official work call duration and recent shift call history",
                category = StaffSearchCategory.MODULES,
                keywords = listOf("call log", "call history", "timer", "dialer", "duration", "telemetry"),
                target = StaffSearchTarget.OpenCallLogs,
                badgeLabel = "Calls Tab"
            ),
            StaffSearchItem(
                id = "module_shift_roster",
                title = "Shift Attendance & Weekly Duty Roster",
                subtitle = "View your weekly office duty schedule, export Excel (.xlsx) & attendance log",
                category = StaffSearchCategory.MODULES,
                keywords = listOf(
                    "shift", "roster", "weekly", "schedule", "timetable", "attendance",
                    "export", "excel", "xlsx", "hours", "break", "log", "history", "monday"
                ),
                target = StaffSearchTarget.OpenShiftAndRoster,
                badgeLabel = "Shift Tab"
            ),
            StaffSearchItem(
                id = "module_profile_family",
                title = "My Staff Profile & Emergency Contacts",
                subtitle = "Employee details, department, ID code & family emergency contacts",
                category = StaffSearchCategory.MODULES,
                keywords = listOf(
                    "profile", "employee", "my details", "hr", "family", "emergency",
                    "contact", "address", "personal", "account", "id"
                ),
                target = StaffSearchTarget.OpenProfileAndFamily,
                badgeLabel = "Profile Tab"
            ),

            // Direct Quick Actions (often nested or scrolled below the fold)
            StaffSearchItem(
                id = "action_qr_checkin",
                title = "Scan Floor QR — Check-In",
                subtitle = "Scan your assigned floor wall QR code to mark floor deployment check-in",
                category = StaffSearchCategory.ACTIONS,
                keywords = listOf("qr", "scan", "scanner", "barcode", "check in", "checkin", "floor qr", "deployment"),
                target = StaffSearchTarget.OpenQrCheckIn,
                badgeLabel = "Scanner"
            ),
            StaffSearchItem(
                id = "action_qr_checkout",
                title = "Scan Floor QR — Check-Out",
                subtitle = "Scan floor wall QR code to complete floor check-out",
                category = StaffSearchCategory.ACTIONS,
                keywords = listOf("qr", "scan", "check out", "checkout", "leave floor", "floor qr"),
                target = StaffSearchTarget.OpenQrCheckOut,
                badgeLabel = "Scanner"
            ),
            StaffSearchItem(
                id = "action_early_logout_requests",
                title = "Early Logout, Leave & Shift Requests",
                subtitle = "Submit early logout, leave, shift change, or maintenance request to Admin",
                category = StaffSearchCategory.ACTIONS,
                keywords = listOf(
                    "early logout", "leave", "request", "requests", "permission", "shift change",
                    "maintenance", "ask admin", "approval", "reply"
                ),
                target = StaffSearchTarget.OpenEarlyLogoutRequests,
                badgeLabel = "Request"
            ),
            StaffSearchItem(
                id = "action_essential_controls",
                title = "Essential Phone Controls",
                subtitle = "Quick Wi-Fi, sound, brightness, and permitted essential device controls",
                category = StaffSearchCategory.ACTIONS,
                keywords = listOf(
                    "essential", "controls", "wifi", "wi-fi", "sound", "volume", "brightness",
                    "bluetooth", "flashlight", "torch", "device", "quick controls"
                ),
                target = StaffSearchTarget.OpenEssentialControls,
                badgeLabel = "Controls"
            ),
            StaffSearchItem(
                id = "action_change_password",
                title = "Change My Password",
                subtitle = "Update your personal KV Workplace staff login password",
                category = StaffSearchCategory.ACTIONS,
                keywords = listOf("password", "change password", "reset", "security", "pin", "login", "credential"),
                target = StaffSearchTarget.OpenChangePassword,
                badgeLabel = "Security"
            ),
            StaffSearchItem(
                id = "action_feedback",
                title = "Send Feedback / Change Request",
                subtitle = "Report an issue, suggestion, or operational feedback to management",
                category = StaffSearchCategory.ACTIONS,
                keywords = listOf("feedback", "issue", "report", "problem", "suggestion", "support", "help"),
                target = StaffSearchTarget.OpenFeedbackDialog,
                badgeLabel = "Feedback"
            ),
            StaffSearchItem(
                id = "action_notification_shield",
                title = "Staff Notification Shield",
                subtitle = "Verify or enable OS-level blocking for WhatsApp, Instagram & unauthorized apps",
                category = StaffSearchCategory.ACTIONS,
                keywords = listOf(
                    "notification", "notifications", "shield", "block", "blocking", "whatsapp",
                    "instagram", "facebook", "social media", "silent", "dnd", "restriction"
                ),
                target = StaffSearchTarget.OpenNotificationShieldSettings,
                badgeLabel = "Shield"
            ),
            StaffSearchItem(
                id = "action_cloud_sync",
                title = "Sync Company Updates Now",
                subtitle = "Pull the latest shifts, roster, floor tasks & Admin updates immediately",
                category = StaffSearchCategory.ACTIONS,
                keywords = listOf("sync", "cloud", "refresh", "update", "updates", "reload", "company"),
                target = StaffSearchTarget.TriggerCloudSync,
                badgeLabel = "Sync"
            )
        )

        if (canCaptureDutyPhotos) {
            items.add(
                StaffSearchItem(
                    id = "action_duty_photo",
                    title = "Capture Official Duty Photo",
                    subtitle = "Take timestamped duty photo for supervisor and management review",
                    category = StaffSearchCategory.ACTIONS,
                    keywords = listOf("photo", "photos", "camera", "duty photo", "capture", "proof", "upload", "picture"),
                    target = StaffSearchTarget.OpenDutyPhotoCapture,
                    badgeLabel = "Camera"
                )
            )
        }

        if (hasActiveShift) {
            items.add(
                StaffSearchItem(
                    id = "action_shift_logout",
                    title = "Shift Logout (End Shift)",
                    subtitle = "Complete your active duty shift and unlock device restrictions",
                    category = StaffSearchCategory.ACTIONS,
                    keywords = listOf("logout", "shift logout", "clock out", "end shift", "sign out", "exit"),
                    target = StaffSearchTarget.TriggerShiftLogout,
                    badgeLabel = "Shift"
                )
            )
            items.add(
                StaffSearchItem(
                    id = "action_app_logout_otp",
                    title = "App Logout (OTP Verification)",
                    subtitle = "Sign out of the app with OTP verification when permitted by shift lock",
                    category = StaffSearchCategory.ACTIONS,
                    keywords = listOf("otp", "app logout", "sign out", "two step", "verify"),
                    target = StaffSearchTarget.OpenAppLogoutOtp,
                    badgeLabel = "OTP"
                )
            )
        } else {
            items.add(
                StaffSearchItem(
                    id = "action_shift_login",
                    title = "Shift Login (Start Shift)",
                    subtitle = "Clock in and start your authorized duty shift",
                    category = StaffSearchCategory.ACTIONS,
                    keywords = listOf("login", "shift login", "clock in", "start shift", "punch in"),
                    target = StaffSearchTarget.TriggerShiftLogin,
                    badgeLabel = "Shift"
                )
            )
        }

        // Dynamically add ONLY Admin-approved & currently enabled corporate apps
        allowedApps
            .filter { it.isEnabled }
            .forEach { app ->
                items.add(
                    StaffSearchItem(
                        id = "work_app_${app.id}",
                        title = app.displayName,
                        subtitle = app.description.ifBlank { "Admin-approved corporate application" },
                        category = StaffSearchCategory.WORK_APPS,
                        keywords = listOf(
                            app.displayName.lowercase(),
                            app.appKey.lowercase(),
                            app.category.lowercase(),
                            app.description.lowercase(),
                            "app",
                            "approved app"
                        ),
                        target = StaffSearchTarget.LaunchApprovedWorkApp(app),
                        badgeLabel = "Approved App"
                    )
                )
            }

        return items
    }

    fun filterAndRank(
        catalog: List<StaffSearchItem>,
        query: String,
        selectedCategory: StaffSearchCategory = StaffSearchCategory.ALL
    ): List<StaffSearchItem> {
        val scoped = if (selectedCategory == StaffSearchCategory.ALL) {
            catalog
        } else {
            catalog.filter { it.category == selectedCategory }
        }

        val normalizedQuery = query.trim().lowercase()
        if (normalizedQuery.isEmpty()) return scoped

        val tokens = normalizedQuery.split(Regex("\\s+")).filter { it.isNotBlank() }

        return scoped.mapNotNull { item ->
            val titleLower = item.title.lowercase()
            val subtitleLower = item.subtitle.lowercase()
            val badgeLower = item.badgeLabel?.lowercase().orEmpty()
            val keywordsLower = item.keywords.map { it.lowercase() }

            val allTokensMatch = tokens.all { token ->
                titleLower.contains(token) ||
                    subtitleLower.contains(token) ||
                    badgeLower.contains(token) ||
                    keywordsLower.any { kw -> kw.contains(token) }
            }
            if (!allTokensMatch) return@mapNotNull null

            val score = when {
                titleLower == normalizedQuery -> 100
                titleLower.startsWith(normalizedQuery) -> 90
                titleLower.split(" ", "-", "/", "&").any { it.startsWith(normalizedQuery) } -> 80
                titleLower.contains(normalizedQuery) -> 70
                keywordsLower.any { it == normalizedQuery } -> 65
                keywordsLower.any { it.startsWith(normalizedQuery) } -> 55
                keywordsLower.any { it.contains(normalizedQuery) } -> 45
                else -> 30
            }
            item to score
        }
            .sortedWith(compareByDescending<Pair<StaffSearchItem, Int>> { it.second }.thenBy { it.first.title })
            .map { it.first }
    }
}

/**
 * Compact, clearly visible persistent Global Search trigger bar rendered across all Staff tabs.
 */
@Composable
fun StaffGlobalSearchBar(
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpenSearch)
            .testTag("staff_global_search_trigger")
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = "Open Global Staff Search",
                tint = CobaltBright,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "Search features, floors, roster, apps…",
                style = MaterialTheme.typography.bodyMedium,
                color = IceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CobaltBright.copy(alpha = 0.16f)
            ) {
                Text(
                    text = "FIND",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = CobaltBright,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/**
 * Full-screen interactive Global Search overlay available everywhere inside Staff Mode.
 */
@Composable
fun StaffGlobalSearchOverlay(
    catalog: List<StaffSearchItem>,
    onSelectItem: (StaffSearchItem) -> Unit,
    onDismiss: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(StaffSearchCategory.ALL) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    BackHandler(enabled = true, onBack = onDismiss)

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val results = remember(catalog, query, selectedCategory) {
        StaffGlobalSearchEngine.filterAndRank(catalog, query, selectedCategory)
    }

    val quickJumpIds = remember {
        listOf(
            "action_qr_checkin",
            "module_supervisor_calls",
            "module_shift_roster",
            "action_early_logout_requests",
            "action_essential_controls",
            "action_change_password"
        )
    }
    val quickJumpItems = remember(catalog) {
        quickJumpIds.mapNotNull { id -> catalog.firstOrNull { it.id == id } }
    }

    Surface(
        color = ObsidianDeep,
        modifier = Modifier
            .fillMaxSize()
            .testTag("staff_global_search_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Global Staff Search",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = IceText
                    )
                    Text(
                        text = "Jump directly to any authorized feature, page, or approved work app",
                        style = MaterialTheme.typography.labelSmall,
                        color = IceMuted
                    )
                }
                IconButton(
                    onClick = {
                        keyboardController?.hide()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("staff_global_search_close")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close Global Search",
                        tint = IceText
                    )
                }
            }

            // Live Search Input
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Type QR, supervisor, roster, leave, photo, password…",
                        color = IceMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = CobaltBright
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { query = "" },
                            modifier = Modifier.testTag("staff_global_search_clear")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Clear search query",
                                tint = IceMuted
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboardController?.hide()
                        if (results.size == 1) {
                            onSelectItem(results.first())
                        }
                    }
                ),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CobaltBright,
                    unfocusedBorderColor = ObsidianBorder,
                    focusedContainerColor = ObsidianSurface,
                    unfocusedContainerColor = ObsidianSurface,
                    focusedTextColor = IceText,
                    unfocusedTextColor = IceText,
                    cursorColor = CobaltBright
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("staff_global_search_input")
            )

            // Category Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StaffSearchCategory.entries.forEach { category ->
                    val selected = selectedCategory == category
                    FilterChip(
                        selected = selected,
                        onClick = { selectedCategory = category },
                        label = {
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CobaltBright,
                            selectedLabelColor = IceText,
                            containerColor = ObsidianSurface,
                            labelColor = IceMuted
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = ObsidianBorder,
                            selectedBorderColor = CobaltBright
                        ),
                        modifier = Modifier.testTag("staff_search_filter_${category.name.lowercase()}")
                    )
                }
            }

            // Quick Jump Shortcuts when query is blank
            if (query.isBlank() && selectedCategory == StaffSearchCategory.ALL && quickJumpItems.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "FREQUENT STAFF ACTIONS",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = CobaltBright
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickJumpItems.forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianElevated,
                                border = BorderStroke(1.dp, ObsidianBorder),
                                modifier = Modifier
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        keyboardController?.hide()
                                        onSelectItem(item)
                                    }
                                    .testTag("staff_search_quick_${item.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val (icon, tint) = searchTargetVisual(item.target)
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = tint,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = item.title.substringBefore(" —").substringBefore(" &"),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = IceText
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Results Count Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (query.isBlank()) {
                        "ALL STAFF OPTIONS (${results.size})"
                    } else {
                        "MATCHING RESULTS (${results.size})"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = IceMuted
                )
                Text(
                    text = "Staff Permissions Applied",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldLive
                )
            }

            // Results List
            if (results.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("staff_search_empty_state")
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = IceMuted,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No matching staff option found",
                            style = MaterialTheme.typography.titleMedium,
                            color = IceText
                        )
                        Text(
                            text = "Try searching for QR scan, supervisor, roster, floor complaints, duty photo, controls, or approved work apps. Admin-only features are restricted in Staff Mode.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IceMuted
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(results, key = { it.id }) { item ->
                        StaffSearchResultRow(
                            item = item,
                            onClick = {
                                keyboardController?.hide()
                                onSelectItem(item)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StaffSearchResultRow(
    item: StaffSearchItem,
    onClick: () -> Unit
) {
    val (icon, tint) = searchTargetVisual(item.target)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("staff_search_result_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = item.title,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = IceText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!item.badgeLabel.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = ObsidianElevated
                        ) {
                            Text(
                                text = item.badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = tint,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = IceMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = "Open ${item.title}",
                tint = IceMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun searchTargetVisual(target: StaffSearchTarget): Pair<ImageVector, Color> = when (target) {
    StaffSearchTarget.OpenHomeApps -> Icons.Outlined.Apps to CobaltBright
    StaffSearchTarget.OpenFloorsAndComplaints -> Icons.Outlined.CleaningServices to EmeraldLive
    StaffSearchTarget.OpenProfileAndFamily -> Icons.Outlined.Person to Color(0xFF60A5FA)
    StaffSearchTarget.OpenSupervisorCalls -> Icons.Outlined.SupportAgent to EmeraldLive
    StaffSearchTarget.OpenCallLogs -> Icons.Outlined.History to TealTelemetry
    StaffSearchTarget.OpenShiftAndRoster -> Icons.Outlined.CalendarMonth to CobaltBright
    StaffSearchTarget.OpenQrCheckIn, StaffSearchTarget.OpenQrCheckOut -> Icons.Outlined.QrCodeScanner to EmeraldLive
    StaffSearchTarget.OpenDutyPhotoCapture -> Icons.Outlined.CameraAlt to AmberShift
    StaffSearchTarget.OpenEarlyLogoutRequests -> Icons.Outlined.RequestPage to AmberShift
    StaffSearchTarget.OpenEssentialControls -> Icons.Outlined.Tune to CobaltBright
    StaffSearchTarget.OpenFeedbackDialog -> Icons.Outlined.Feedback to Color(0xFFA78BFA)
    StaffSearchTarget.OpenChangePassword -> Icons.Outlined.LockReset to Color(0xFF38BDF8)
    StaffSearchTarget.OpenAppLogoutOtp -> Icons.AutoMirrored.Outlined.Logout to AmberShift
    StaffSearchTarget.OpenNotificationShieldSettings -> Icons.Outlined.NotificationsOff to CrimsonAlert
    StaffSearchTarget.TriggerShiftLogin -> Icons.Outlined.PlayArrow to EmeraldLive
    StaffSearchTarget.TriggerShiftLogout -> Icons.Outlined.Stop to CrimsonAlert
    StaffSearchTarget.TriggerCloudSync -> Icons.Outlined.CloudSync to CobaltBright
    is StaffSearchTarget.LaunchApprovedWorkApp -> appVisualSpec(target.app.appKey)
}
