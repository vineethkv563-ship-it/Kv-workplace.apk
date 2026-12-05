package com.example.data.remote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.ui.theme.AmberShift
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val AUTH_TAG = "Auth"

/**
 * Reactive Kotlin Flow wrapping FirebaseAuth.AuthStateListener.
 */
fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Silent Auto-Sign-In on startup using GetGoogleIdOption (one credential option per request).
 */
fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope,
) {
    val auth = runCatching { Firebase.auth }.getOrNull()
    if (auth == null) {
        onUnauthenticated()
        return
    }
    if (auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    if (clientId.isBlank()) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    scope.launch {
        try {
            val activity = context.findActivity() ?: context
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (_: NoCredentialException) {
            onUnauthenticated()
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

/**
 * Interactive Google Sign-In using GetSignInWithGoogleOption (strictly one option per request
 * for Android API 36 bottom-sheet responsiveness).
 */
fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {},
) {
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found.")
        return
    }
    if (clientId.isBlank()) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id is blank.")
        return
    }
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("Unable to launch Google Sign-In without an active screen.")
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned by Google Sign-In.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(AUTH_TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: NoCredentialException) {
            Log.w(AUTH_TAG, "No Google account available on device: ${e.message}", e)
            onAuthError("No Google account found on this device. Add an account in Android Settings or continue with Company Code sync.")
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Google Sign-In failed.")
        }
    }
}

/**
 * Tears down Firestore listeners cleanly inside NonCancellable before signing out of Firebase Auth
 * so in-flight listeners do not race into PERMISSION_DENIED.
 */
fun signOutCloudSync(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onBeforeSignOut: () -> Unit = {},
    onSignOutComplete: () -> Unit = {},
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                onBeforeSignOut()
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                runCatching { Firebase.auth.signOut() }
                onSignOutComplete()
            }
        }
    }
}

/**
 * Minimal, privacy-safe Synchronization Status Icon Badge for Staff, Supervisor, and Regular Admin
 * portals. Displays ONLY a visual synchronization icon reflecting the live state:
 * - SYNCED: synchronization success icon
 * - SYNCING: rotating refresh/sync icon
 * - PENDING: pending upload indicator
 * - OFFLINE: offline indicator
 * - FAILED: retry synchronization icon (tappable to retry immediately)
 *
 * Strictly NEVER displays any email address, Super Admin identity, or internal backup account details.
 */
@Composable
fun SyncStatusIconBadge(
    syncStatus: CloudSyncStatusUiState,
    onRetryClick: () -> Unit,
    onStatusHint: (String) -> Unit = {},
    darkSurface: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val state = syncStatus.indicatorState
    val rotationAngle = if (state == SyncIndicatorState.SYNCING) {
        val infiniteTransition = rememberInfiniteTransition(label = "sync_icon_rotation")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sync_rotation_angle"
        )
        animated
    } else {
        0f
    }

    val (icon, tint, contentDesc, hintMessage) = when (state) {
        SyncIndicatorState.SYNCED -> Quad(
            Icons.Outlined.CloudDone,
            if (darkSurface) Color(0xFF34D399) else EmeraldLive,
            "Synced",
            "Company data synchronized."
        )
        SyncIndicatorState.SYNCING -> Quad(
            Icons.Outlined.Sync,
            if (darkSurface) CobaltBright else CobaltPrimary,
            "Syncing",
            "Synchronizing company data..."
        )
        SyncIndicatorState.PENDING -> Quad(
            Icons.Outlined.CloudUpload,
            AmberShift,
            "Sync pending",
            "Pending changes queued for automatic sync."
        )
        SyncIndicatorState.OFFLINE -> Quad(
            Icons.Outlined.CloudOff,
            if (darkSurface) Color(0xFF94A3B8) else MaterialTheme.colorScheme.onSurfaceVariant,
            "Offline",
            "Offline — changes will sync automatically when connected."
        )
        SyncIndicatorState.FAILED -> Quad(
            Icons.Outlined.SyncProblem,
            if (darkSurface) Color(0xFFF87171) else CrimsonAlert,
            "Sync failed, tap to retry",
            "Retrying synchronization..."
        )
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    IconButton(
        onClick = {
            if (!syncStatus.isConnected) {
                onStatusHint("Connecting with your own Google account...")
                onGoogleSignInClicked(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = {
                        onStatusHint("Live company sync connected.")
                        onRetryClick()
                    },
                    onAuthError = { msg -> onStatusHint(msg) },
                    scope = scope,
                    onAuthCancelled = {}
                )
            } else if (state == SyncIndicatorState.FAILED || state == SyncIndicatorState.PENDING) {
                onStatusHint(hintMessage)
                onRetryClick()
            } else {
                onStatusHint(hintMessage)
            }
        },
        modifier = modifier.testTag("sync_status_icon")
    ) {
        Icon(
            imageVector = icon,
            contentDescription = if (!syncStatus.isConnected) "Tap to connect company sync" else contentDesc,
            tint = tint,
            modifier = Modifier
                .size(22.dp)
                .rotate(rotationAngle)
        )
    }
}

/**
 * Slim, privacy-safe one-tap banner shown ONLY when a device has not yet connected its own
 * Google account to centralized company sync. Disappears automatically once connected.
 * Strictly NEVER exposes any email address or backend credential details.
 */
@Composable
fun ConnectOwnGoogleSyncBanner(
    syncStatus: CloudSyncStatusUiState,
    message: String,
    onConnected: () -> Unit,
    onError: (String) -> Unit,
    darkSurface: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (syncStatus.isConnected) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("connect_own_google_sync_banner"),
        shape = RoundedCornerShape(12.dp),
        color = if (darkSurface) Color(0xFF172554) else CobaltContainer.copy(alpha = 0.72f),
        border = BorderStroke(
            width = 1.dp,
            color = if (darkSurface) CobaltBright.copy(alpha = 0.45f) else CobaltPrimary.copy(alpha = 0.35f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudOff,
                contentDescription = "Company sync paused",
                tint = if (darkSurface) CobaltBright else CobaltPrimary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (darkSurface) Color(0xFFE2E8F0) else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    isLoading = true
                    onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            isLoading = false
                            onConnected()
                        },
                        onAuthError = { msg ->
                            isLoading = false
                            onError(msg)
                        },
                        scope = scope,
                        onAuthCancelled = { isLoading = false }
                    )
                },
                enabled = !isLoading,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("banner_connect_google_sync_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Connect")
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

/**
 * Visible interactive "Sign in with Google" button for connecting real-time cross-phone cloud sync.
 */
@Composable
fun CloudSyncGoogleSignInButton(
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Sign in with Google",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(false) }

    Button(
        onClick = {
            isLoading = true
            onGoogleSignInClicked(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    isLoading = false
                    onAuthSuccess()
                },
                onAuthError = { msg ->
                    isLoading = false
                    onAuthError(msg)
                },
                scope = scope,
                onAuthCancelled = {
                    isLoading = false
                }
            )
        },
        enabled = !isLoading,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("google_cloud_sync_signin_button")
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                strokeWidth = 2.dp
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Connecting...")
        } else {
            Icon(
                imageVector = Icons.Outlined.Login,
                contentDescription = "Sign in with Google",
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(label)
        }
    }
}

/**
 * Privacy-safe compact Cloud Sync strip for Auth / pre-login setup.
 * Strictly NEVER shows any email address, Super Admin identity, or internal backup details.
 * Once connected, displays only the clean synchronization icon badge and minimal status label.
 */
@Composable
fun CloudSyncStatusCard(
    syncStatus: CloudSyncStatusUiState,
    onGoogleAuthSuccess: () -> Unit,
    onGoogleAuthError: (String) -> Unit,
    onForceSyncNow: () -> Unit,
    onDisconnectCloudSync: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Keep unused callback parameter signature-compatible for callers without exposing account management in non-Super Admin portals
    val unusedDisconnect = onDisconnectCloudSync
    val isConnected = syncStatus.isConnected

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("cloud_sync_status_card"),
        shape = RoundedCornerShape(14.dp),
        color = if (isConnected) EmeraldSoft.copy(alpha = 0.7f) else CobaltContainer.copy(alpha = 0.55f),
        border = BorderStroke(
            width = 1.dp,
            color = if (isConnected) EmeraldLive.copy(alpha = 0.35f) else CobaltPrimary.copy(alpha = 0.3f)
        )
    ) {
        if (!isConnected) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudOff,
                        contentDescription = "Cloud sync offline",
                        tint = CobaltPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Automatic Company Sync (Use Your Own Google Account)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Sign in once with this phone's own Google account. Admin's email is never required — updates sync automatically by Company Code.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                CloudSyncGoogleSignInButton(
                    onAuthSuccess = onGoogleAuthSuccess,
                    onAuthError = onGoogleAuthError,
                    label = "Continue with Your Google Account",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            val stateLabel = when (syncStatus.indicatorState) {
                SyncIndicatorState.SYNCED -> "Synced"
                SyncIndicatorState.SYNCING -> "Syncing..."
                SyncIndicatorState.PENDING -> "Sync pending"
                SyncIndicatorState.OFFLINE -> "Offline"
                SyncIndicatorState.FAILED -> "Sync failed • Tap icon to retry"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SyncStatusIconBadge(
                        syncStatus = syncStatus,
                        onRetryClick = onForceSyncNow
                    )
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (unusedDisconnect != null && syncStatus.indicatorState == SyncIndicatorState.FAILED) {
                    IconButton(
                        onClick = onForceSyncNow,
                        modifier = Modifier.testTag("cloud_sync_now_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = "Retry synchronization",
                            tint = CobaltPrimary
                        )
                    }
                }
            }
        }
    }
}
