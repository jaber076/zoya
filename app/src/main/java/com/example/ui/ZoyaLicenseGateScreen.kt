package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.license.ZoyaAccessMode
import com.example.license.ZoyaFreeTrialManager
import com.example.license.ZoyaLicenseApiClient
import com.example.license.ZoyaLicenseController
import com.example.license.ZoyaLicenseGateState
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowDeep
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

@Composable
fun ZoyaLicenseGateRoot(
    content: @Composable (ZoyaAccessMode) -> Unit
) {
    val context = LocalContext.current
    val gateState by ZoyaLicenseController.gateState.collectAsStateWithLifecycle()
    val isBusy by ZoyaLicenseController.isActionBusy.collectAsStateWithLifecycle()
    val deviceShortId by ZoyaLicenseController.deviceShortId.collectAsStateWithLifecycle()
    val remainingTrialMs by ZoyaLicenseController.remainingTrialMs.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        ZoyaLicenseController.ensureInitialized(context)
    }

    // Use a stable content key so per-second countdown ticks in FreeVoiceTrial don't crossfade ZoyaScreen
    val transitionKey = when (gateState) {
        is ZoyaLicenseGateState.Checking -> "checking"
        is ZoyaLicenseGateState.NeedsActivation -> "activation"
        is ZoyaLicenseGateState.NetworkError -> "network_error"
        is ZoyaLicenseGateState.Maintenance -> "maintenance"
        is ZoyaLicenseGateState.FreeVoiceTrial -> "app_free_trial"
        is ZoyaLicenseGateState.Unlocked -> "app_unlocked"
    }

    AnimatedContent(
        targetState = transitionKey,
        transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
        label = "licenseGateTransition"
    ) { key ->
        when (key) {
            "checking" -> {
                LicenseCheckingScreen()
            }

            "activation" -> {
                val state = gateState as? ZoyaLicenseGateState.NeedsActivation
                    ?: ZoyaLicenseGateState.NeedsActivation()
                val canTryFreeVoice = ZoyaLicenseController.canReturnToFreeTrial() && remainingTrialMs > 0L
                LicenseActivationScreen(
                    prefillEmail = state.prefillEmail,
                    errorCode = state.errorCode,
                    errorMessage = state.errorMessage,
                    isBusy = isBusy,
                    deviceShortId = deviceShortId,
                    canTryFreeVoice = canTryFreeVoice,
                    remainingTrialMs = remainingTrialMs,
                    onActivate = { licenseKey, email ->
                        ZoyaLicenseController.activate(context, licenseKey, email)
                    },
                    onContinueFreeVoice = {
                        ZoyaLicenseController.returnToFreeTrialIfAvailable(context)
                    },
                    onBuyLicenseKey = {
                        openLicenseWebsite(context)
                    }
                )
            }

            "network_error" -> {
                val state = gateState as? ZoyaLicenseGateState.NetworkError
                    ?: ZoyaLicenseGateState.NetworkError("Server unreachable.")
                LicenseNetworkErrorScreen(
                    message = state.message,
                    isBusy = isBusy,
                    deviceShortId = deviceShortId,
                    onRetry = {
                        ZoyaLicenseController.startLaunchVerification(context)
                    },
                    onEnterKey = {
                        ZoyaLicenseController.switchToActivationScreen(context)
                    }
                )
            }

            "maintenance" -> {
                val state = gateState as? ZoyaLicenseGateState.Maintenance
                if (state != null) {
                    LicenseMaintenanceScreen(
                        message = state.message,
                        userEmail = state.userEmail,
                        isBusy = isBusy,
                        onRefresh = {
                            ZoyaLicenseController.refreshLiveStatus(context, force = true)
                        },
                        onLogout = {
                            ZoyaLicenseController.logout(context)
                        }
                    )
                }
            }

            "app_free_trial" -> {
                content(ZoyaAccessMode.FreeVoiceTrial(remainingMs = remainingTrialMs))
            }

            "app_unlocked" -> {
                val state = gateState as? ZoyaLicenseGateState.Unlocked
                if (state != null) {
                    content(ZoyaAccessMode.FullLicense(state))
                }
            }
        }
    }
}

internal fun openLicenseWebsite(context: Context) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(ZoyaLicenseApiClient.DEFAULT_BASE_URL))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "Browser khola jacche na", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun CosmicGateBackdrop(
    accentColor: Color = SkyGlowPrimary,
    secondaryAccent: Color = AuroraViolet,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.20f),
                            secondaryAccent.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.24f),
                        radius = size.maxDimension * 0.65f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            AuroraTeal.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.85f, size.height * 0.88f),
                        radius = size.maxDimension * 0.50f
                    )
                )
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun LicenseCheckingScreen() {
    val pulseTransition = rememberInfiniteTransition(label = "licensePulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    CosmicGateBackdrop {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                SkyGlowPrimary.copy(alpha = 0.28f),
                                AuroraViolet.copy(alpha = 0.28f)
                            )
                        )
                    )
                    .border(1.5.dp, SkyGlowLight.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = "License verify hocche",
                    tint = SkyGlowLight,
                    modifier = Modifier.size(40.dp)
                )
            }

            Text(
                text = "License Check Hocche",
                style = MaterialTheme.typography.headlineMedium,
                color = PearlWhite,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "Zoya Server-er sathe live connect hocche...",
                style = MaterialTheme.typography.bodyMedium,
                color = SilverMuted,
                textAlign = TextAlign.Center
            )

            CircularProgressIndicator(
                color = SkyGlowLight,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun LicenseActivationScreen(
    prefillEmail: String,
    errorCode: String?,
    errorMessage: String?,
    isBusy: Boolean,
    deviceShortId: String,
    canTryFreeVoice: Boolean,
    remainingTrialMs: Long,
    onActivate: (licenseKey: String, email: String) -> Unit,
    onContinueFreeVoice: () -> Unit,
    onBuyLicenseKey: () -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var licenseKey by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable(prefillEmail) { mutableStateOf(prefillEmail) }

    val heartPulse = rememberInfiniteTransition(label = "licenseHeartPulse")
    val heartScale by heartPulse.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "heartScale"
    )

    BackHandler(enabled = canTryFreeVoice && !isBusy) {
        onContinueFreeVoice()
    }

    CosmicGateBackdrop {
        Box(modifier = Modifier.fillMaxSize()) {
            // Top bar matching the clean minimal header (Back circle + "License" + Right circular icon)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (canTryFreeVoice) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(ObsidianSurface.copy(alpha = 0.95f))
                                .border(1.dp, HairlineBorder, CircleShape)
                                .clickable(enabled = !isBusy) { onContinueFreeVoice() }
                                .testTag("license_back_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = PearlWhite,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    Text(
                        text = "License",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = PearlWhite
                        )
                    )
                }

                // Top-right circular status pill with rose dot (tapping copies Device ID)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("copy_device_id_button")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(ObsidianSurface.copy(alpha = 0.95f))
                            .border(1.dp, HairlineBorder, CircleShape)
                            .clickable {
                                if (deviceShortId.isNotBlank()) {
                                    val clipboard =
                                        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(
                                        ClipData.newPlainText("Zoya Device ID", deviceShortId)
                                    )
                                    Toast.makeText(
                                        context,
                                        "Device ID copy hoyeche: $deviceShortId",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Zoya Pro License active korle sob feature khule jabe",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsNone,
                            contentDescription = "Device ID & License Info",
                            tint = PearlWhite,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .align(Alignment.TopEnd)
                            .clip(CircleShape)
                            .background(RoseSilk)
                    )
                }
            }

            // Centered minimal airy layout matching the reference screenshot in Zoya dark style
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 74.dp, bottom = 24.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 430.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Iconic glowing sky-blue Heart center mark
                    Box(
                        modifier = Modifier
                            .size(74.dp)
                            .graphicsLayer {
                                scaleX = heartScale
                                scaleY = heartScale
                            }
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        SkyGlowPrimary.copy(alpha = 0.30f),
                                        Color.Transparent
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "Zoya Pro Heart",
                            tint = SkyGlowPrimary,
                            modifier = Modifier.size(46.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "Zoya Pro unlock koro",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Black,
                            color = PearlWhite
                        ),
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Free mode-e protidin kichu minute kotha bola jay.\nSob pro tools, smart phone control ar unlimited kothar jonno ekbar license activate koro — zoyaowner.ai.studio theke key nao ar niche diye dao.",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = SilverMuted,
                            lineHeight = 22.sp
                        ),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )

                    Spacer(modifier = Modifier.height(26.dp))

                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            color = CrimsonSoft.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, CrimsonSoft.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = "License error",
                                    tint = CrimsonSoft,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PearlWhite
                                    )
                                    if (!errorCode.isNullOrBlank()) {
                                        Text(
                                            text = "Code: $errorCode",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CrimsonSoft.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Recessed pill input 1: License Key
                    OutlinedTextField(
                        value = licenseKey,
                        onValueChange = { licenseKey = it.uppercase().take(80) },
                        placeholder = {
                            Text(
                                text = "ZOYA-XXXX-XXXX-XXXX",
                                color = SilverMuted.copy(alpha = 0.72f),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = "License key",
                                tint = SkyGlowLight
                            )
                        },
                        singleLine = true,
                        enabled = !isBusy,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Next
                        ),
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SkyGlowPrimary,
                            unfocusedBorderColor = HairlineBorder,
                            focusedTextColor = PearlWhite,
                            unfocusedTextColor = PearlWhite,
                            cursorColor = SkyGlowLight,
                            focusedContainerColor = ObsidianSurface.copy(alpha = 0.92f),
                            unfocusedContainerColor = ObsidianSurface.copy(alpha = 0.78f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("license_key_input")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Recessed pill input 2: Registered Email
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.take(120) },
                        placeholder = {
                            Text(
                                text = "Tomar registered email dao",
                                color = SilverMuted.copy(alpha = 0.72f)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Email,
                                contentDescription = "Registered email",
                                tint = SkyGlowLight
                            )
                        },
                        singleLine = true,
                        enabled = !isBusy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                keyboardController?.hide()
                                if (!isBusy && licenseKey.isNotBlank() && email.isNotBlank()) {
                                    onActivate(licenseKey, email)
                                }
                            }
                        ),
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SkyGlowPrimary,
                            unfocusedBorderColor = HairlineBorder,
                            focusedTextColor = PearlWhite,
                            unfocusedTextColor = PearlWhite,
                            cursorColor = SkyGlowLight,
                            focusedContainerColor = ObsidianSurface.copy(alpha = 0.92f),
                            unfocusedContainerColor = ObsidianSurface.copy(alpha = 0.78f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("license_email_input")
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // Primary sky-blue gradient pill button: "Activate koro"
                    val canSubmit = !isBusy && licenseKey.isNotBlank() && email.isNotBlank()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                if (canSubmit) {
                                    Brush.horizontalGradient(
                                        listOf(SkyGlowLight, SkyGlowPrimary, SkyGlowDeep)
                                    )
                                } else {
                                    Brush.horizontalGradient(
                                        listOf(
                                            SkyGlowPrimary.copy(alpha = 0.42f),
                                            SkyGlowDeep.copy(alpha = 0.42f)
                                        )
                                    )
                                }
                            )
                            .border(
                                1.dp,
                                if (canSubmit) PearlWhite.copy(alpha = 0.30f) else HairlineBorder,
                                RoundedCornerShape(18.dp)
                            )
                            .clickable(enabled = canSubmit) {
                                keyboardController?.hide()
                                onActivate(licenseKey, email)
                            }
                            .testTag("activate_license_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isBusy) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = ObsidianDeep,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Activate hocche...",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        color = ObsidianDeep,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                )
                            }
                        } else {
                            Text(
                                text = "Activate koro",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    color = if (canSubmit) ObsidianDeep else PearlWhite.copy(alpha = 0.7f),
                                    fontWeight = FontWeight.Black
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Secondary elevated pill button: "License kino — zoyaowner.ai.studio"
                    Surface(
                        color = ObsidianElevated.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = !isBusy, onClick = onBuyLicenseKey)
                            .testTag("buy_license_key_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "License kino — zoyaowner.ai.studio",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    color = PearlWhite,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }

                    if (canTryFreeVoice) {
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(
                            onClick = onContinueFreeVoice,
                            enabled = !isBusy,
                            modifier = Modifier.testTag("continue_free_voice_trial_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Free Voice Trial",
                                tint = SkyGlowLight,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Free Voice Trial (${ZoyaFreeTrialManager.formatCountdown(remainingTrialMs)} baki)",
                                color = SkyGlowLight,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Clean 2-line Banglish footer matching screenshot
                    Text(
                        text = "Ekta license = ekta phone • Phone change korcho?\nWebsite dashboard theke unlink koro",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = SilverMuted.copy(alpha = 0.82f),
                            lineHeight = 18.sp
                        ),
                        textAlign = TextAlign.Center
                    )

                    if (deviceShortId.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianSurfaceVariant.copy(alpha = 0.6f))
                                .border(0.8.dp, HairlineBorder, RoundedCornerShape(12.dp))
                                .clickable {
                                    val clipboard =
                                        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(
                                        ClipData.newPlainText("Zoya Device ID", deviceShortId)
                                    )
                                    Toast.makeText(
                                        context,
                                        "Device ID copy hoyeche: $deviceShortId",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Device ID: $deviceShortId",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    color = SilverMuted
                                )
                            )
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Device ID copy koro",
                                tint = SkyGlowLight,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LicenseNetworkErrorScreen(
    message: String,
    isBusy: Boolean,
    deviceShortId: String,
    onRetry: () -> Unit,
    onEnterKey: () -> Unit
) {
    CosmicGateBackdrop(accentColor = AmberWarm, secondaryAccent = SkyGlowPrimary) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(AmberWarm.copy(alpha = 0.16f))
                    .border(1.2.dp, AmberWarm.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudOff,
                    contentDescription = "Server unreachable",
                    tint = AmberWarm,
                    modifier = Modifier.size(34.dp)
                )
            }

            Text(
                text = "Server Verify Kora Lagbe",
                style = MaterialTheme.typography.headlineSmall,
                color = PearlWhite,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = SilverMuted,
                textAlign = TextAlign.Center
            )

            Button(
                onClick = onRetry,
                enabled = !isBusy,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SkyGlowPrimary,
                    contentColor = ObsidianDeep
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("retry_license_verify_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        color = ObsidianDeep,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Abar Try Koro", fontWeight = FontWeight.Bold)
                }
            }

            OutlinedButton(
                onClick = onEnterKey,
                enabled = !isBusy,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("switch_license_key_button")
            ) {
                Text("Onno License Key Dao", color = PearlWhite)
            }

            if (deviceShortId.isNotBlank()) {
                Text(
                    text = "Device ID: $deviceShortId",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = SilverMuted.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
private fun LicenseMaintenanceScreen(
    message: String,
    userEmail: String,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onLogout: () -> Unit
) {
    CosmicGateBackdrop(accentColor = AuroraViolet, secondaryAccent = AmberWarm) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(78.dp)
                    .clip(CircleShape)
                    .background(AuroraViolet.copy(alpha = 0.2f))
                    .border(1.2.dp, AmberWarm.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Build,
                    contentDescription = "Maintenance mode",
                    tint = AmberWarm,
                    modifier = Modifier.size(34.dp)
                )
            }

            Text(
                text = "Maintenance Cholche",
                style = MaterialTheme.typography.headlineSmall,
                color = PearlWhite,
                fontWeight = FontWeight.Bold
            )

            Surface(
                color = ObsidianSurface.copy(alpha = 0.92f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, AmberWarm.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PearlWhite,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(18.dp)
                )
            }

            Button(
                onClick = onRefresh,
                enabled = !isBusy,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldGlow,
                    contentColor = ObsidianDeep
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("refresh_maintenance_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        color = ObsidianDeep,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Abar Check Koro", fontWeight = FontWeight.Bold)
                }
            }

            TextButton(
                onClick = onLogout,
                enabled = !isBusy,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("maintenance_logout_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Logout,
                    contentDescription = null,
                    tint = SilverMuted,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (userEmail.isNotBlank()) "Logout koro ($userEmail)" else "Logout koro",
                    color = SilverMuted
                )
            }
        }
    }
}
