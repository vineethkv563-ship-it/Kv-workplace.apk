package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TimerOff
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.AmberShift
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TealTelemetry

/**
 * Actions and modules selectable ONLY from the Staff Portal Menu bottom sheet.
 * Keeping every option inside this sheet prevents accidental touches on the home screen.
 */
enum class StaffMenuAction {
    OPEN_WORK_APPS,
    OPEN_FLOORS_AND_QR,
    OPEN_QR_SCANNER,
    OPEN_SUPERVISOR_CALLS,
    OPEN_SHIFT_AND_ROSTER,
    OPEN_PROFILE,
    OPEN_GLOBAL_SEARCH,
    CAPTURE_DUTY_PHOTO,
    OPEN_EARLY_LOGOUT_REQUESTS,
    OPEN_ESSENTIAL_CONTROLS,
    OPEN_FEEDBACK,
    OPEN_CHANGE_PASSWORD,
    SYNC_UPDATES,
    SHIFT_LOGOUT
}

/**
 * Plain, empty pure-black Staff Portal Home Screen shown immediately after login.
 *
 * Accidental-Touch Protection:
 * - Pure black canvas with zero cards, banners, status pills, or app tiles visible.
 * - Top section displays only the non-interactive company logo and welcome text.
 * - Bottom center contains a single deliberate "Menu" button that opens all options in a sheet.
 */
@Composable
fun StaffPlainBlackHomeScreen(
    companyName: String,
    staffName: String,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    val resolvedCompany = companyName.trim().ifBlank { "KV Workplace" }
    val firstName = staffName.trim().substringBefore(" ").ifBlank { "" }
    val welcomeLine = if (firstName.isNotEmpty()) {
        "Welcome, $firstName"
    } else {
        "Welcome"
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("staff_plain_black_home_screen")
    ) {
        // Top Header ONLY — purely visual, completely non-tappable
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 48.dp, start = 28.dp, end = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF0D1017),
                border = BorderStroke(1.dp, Color(0xFF1F2633)),
                modifier = Modifier.size(64.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.kv_workplace_logo),
                    contentDescription = "$resolvedCompany logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp)
                )
            }

            Text(
                text = resolvedCompany.uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 1.8.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = Color(0xFF8C97AB),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            Text(
                text = welcomeLine,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Medium
                ),
                color = Color(0xFFF3F6FA),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("staff_plain_home_welcome_text")
            )
        }

        // Bottom Center ONLY — Single deliberate Menu trigger button
        Surface(
            onClick = onOpenMenu,
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF141923),
            contentColor = Color.White,
            border = BorderStroke(1.dp, Color(0xFF2D374B)),
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp)
                .widthIn(min = 164.dp)
                .height(56.dp)
                .testTag("staff_home_menu_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = "Open Menu",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Menu",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.4.sp
                    ),
                    color = Color.White
                )
            }
        }
    }
}

/**
 * Clean, mobile-friendly Material 3 Bottom Sheet displaying all authorized Staff Portal
 * modules and actions only after tapping the bottom-center Menu button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffPortalMenuBottomSheet(
    companyName: String,
    staffName: String,
    employeeCode: String,
    canCaptureDutyPhotos: Boolean,
    hasActiveShift: Boolean,
    onSelectAction: (StaffMenuAction) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val resolvedCompany = companyName.trim().ifBlank { "KV Workplace" }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0E131D),
        contentColor = IceText,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Color(0xFF39445A))
        },
        modifier = Modifier.testTag("staff_portal_menu_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Sheet Header with explicit Close (X) button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Menu",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = IceText
                    )
                    Text(
                        text = buildString {
                            if (staffName.isNotBlank()) append(staffName.trim())
                            if (employeeCode.isNotBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append(employeeCode.trim())
                            }
                            if (isNotEmpty()) append(" • ")
                            append(resolvedCompany)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = IceMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = CircleShape,
                    color = Color(0xFF1A2232),
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.size(48.dp)
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("staff_menu_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close Menu",
                            tint = IceText,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            // Quick Search bar inside Menu (keeps Global Search 1 tap away without cluttering Home)
            Surface(
                onClick = { onSelectAction(StaffMenuAction.OPEN_GLOBAL_SEARCH) },
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF151C2A),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("staff_menu_search_button")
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
                        contentDescription = "Search modules and options",
                        tint = CobaltBright,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Search any module or option...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = IceMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = "MODULES",
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = IceMuted
            )

            // 2-Column Primary Modules Grid
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StaffMenuModuleTile(
                        title = "Work Apps",
                        subtitle = "Apps & shift hub",
                        icon = Icons.Outlined.Apps,
                        accentColor = CobaltBright,
                        testTag = "menu_item_work_apps",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_WORK_APPS) },
                        modifier = Modifier.weight(1f)
                    )
                    StaffMenuModuleTile(
                        title = "Floors & QR",
                        subtitle = "Tasks & complaints",
                        icon = Icons.Outlined.CleaningServices,
                        accentColor = EmeraldLive,
                        testTag = "menu_item_floors",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_FLOORS_AND_QR) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StaffMenuModuleTile(
                        title = "Scan Floor QR",
                        subtitle = "Check-in / out",
                        icon = Icons.Outlined.QrCodeScanner,
                        accentColor = TealTelemetry,
                        testTag = "menu_item_scan_qr",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_QR_SCANNER) },
                        modifier = Modifier.weight(1f)
                    )
                    StaffMenuModuleTile(
                        title = "Supervisor Calls",
                        subtitle = "Contacts & logs",
                        icon = Icons.Outlined.SupportAgent,
                        accentColor = AmberShift,
                        testTag = "menu_item_calls",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_SUPERVISOR_CALLS) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StaffMenuModuleTile(
                        title = "Shift & Roster",
                        subtitle = "Schedule & hours",
                        icon = Icons.Outlined.Schedule,
                        accentColor = CobaltPrimary,
                        testTag = "menu_item_shift",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_SHIFT_AND_ROSTER) },
                        modifier = Modifier.weight(1f)
                    )
                    StaffMenuModuleTile(
                        title = "My Profile",
                        subtitle = "ID & emergency",
                        icon = Icons.Outlined.Person,
                        accentColor = IceText,
                        testTag = "menu_item_profile",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_PROFILE) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.7f))

            Text(
                text = "QUICK ACTIONS",
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = IceMuted
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF131926),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    if (canCaptureDutyPhotos) {
                        StaffMenuActionRow(
                            title = "Capture Duty Photo",
                            subtitle = "Upload official floor / task photo",
                            icon = Icons.Outlined.CameraAlt,
                            tint = EmeraldLive,
                            testTag = "menu_action_duty_photo",
                            onClick = { onSelectAction(StaffMenuAction.CAPTURE_DUTY_PHOTO) }
                        )
                        HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))
                    }

                    StaffMenuActionRow(
                        title = "Early Logout / Requests",
                        subtitle = "Send permission or shift request to Admin",
                        icon = Icons.Outlined.TimerOff,
                        tint = AmberShift,
                        testTag = "menu_action_requests",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_EARLY_LOGOUT_REQUESTS) }
                    )
                    HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))

                    StaffMenuActionRow(
                        title = "Notification Shield & Controls",
                        subtitle = "Device controls & Staff Mode guard",
                        icon = Icons.Outlined.NotificationsOff,
                        tint = CobaltBright,
                        testTag = "menu_action_controls",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_ESSENTIAL_CONTROLS) }
                    )
                    HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))

                    StaffMenuActionRow(
                        title = "Submit Feedback",
                        subtitle = "Share notes or issue report",
                        icon = Icons.Outlined.Feedback,
                        tint = TealTelemetry,
                        testTag = "menu_action_feedback",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_FEEDBACK) }
                    )
                    HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))

                    StaffMenuActionRow(
                        title = "Change Password",
                        subtitle = "Update your staff portal password",
                        icon = Icons.Outlined.Key,
                        tint = IceMuted,
                        testTag = "menu_action_password",
                        onClick = { onSelectAction(StaffMenuAction.OPEN_CHANGE_PASSWORD) }
                    )
                    HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))

                    StaffMenuActionRow(
                        title = "Sync Latest Updates",
                        subtitle = "Refresh schedules, alerts & settings",
                        icon = Icons.Outlined.Sync,
                        tint = CobaltBright,
                        testTag = "menu_action_sync",
                        onClick = { onSelectAction(StaffMenuAction.SYNC_UPDATES) }
                    )
                    HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))

                    StaffMenuActionRow(
                        title = if (hasActiveShift) "Shift Logout & End Session" else "Sign Out",
                        subtitle = if (hasActiveShift) "Clock out and unlock device" else "Return to login screen",
                        icon = Icons.AutoMirrored.Rounded.Logout,
                        tint = CrimsonAlert,
                        titleColor = CrimsonAlert,
                        testTag = "menu_action_logout",
                        onClick = { onSelectAction(StaffMenuAction.SHIFT_LOGOUT) }
                    )
                }
            }

            // Easy thumb-reach Close button at the bottom
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, ObsidianBorder),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("staff_menu_bottom_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = IceMuted,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Close Menu",
                    style = MaterialTheme.typography.labelLarge,
                    color = IceText
                )
            }
        }
    }
}

@Composable
private fun StaffMenuModuleTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF151C2A),
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = modifier
            .heightIn(min = 92.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = IceText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = IceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StaffMenuActionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    testTag: String,
    onClick: () -> Unit,
    titleColor: Color = IceText
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = IceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = IceMuted.copy(alpha = 0.65f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Minimal Top Bar displayed ONLY while a staff member is inside an opened module.
 * Provides a one-tap Back button straight to the plain black safe Home screen,
 * plus Search and Menu icons for quick navigation.
 */
@Composable
fun StaffModuleTopBar(
    moduleTitle: String,
    onBackToPlainHome: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder.copy(alpha = 0.75f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBackToPlainHome,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("staff_module_back_home_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Home Screen",
                    tint = IceText
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = moduleTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = IceText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tap back to return to safe Home screen",
                    style = MaterialTheme.typography.labelSmall,
                    color = IceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onOpenSearch,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("staff_module_search_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = "Search options",
                    tint = CobaltBright
                )
            }

            IconButton(
                onClick = onOpenMenu,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("staff_module_menu_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = "Open Menu",
                    tint = IceText
                )
            }
        }
    }
}
