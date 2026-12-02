package com.example.features

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.ZoyaForegroundService
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaState
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class SmartLightColorPreset(
    val label: String,
    val red: Int,
    val green: Int,
    val blue: Int
)

data class SmartLightState(
    val isOn: Boolean = true,
    val colorName: String = "Aurora Cyan",
    val red: Int = 0,
    val green: Int = 229,
    val blue: Int = 255,
    val brightnessPercent: Int = 100,
    val connectedBleLightName: String? = null
) {
    val connectedBleName: String? get() = connectedBleLightName
}

data class DiscoveredBluetoothDeviceInfo(
    val name: String,
    val address: String,
    val isPaired: Boolean,
    val isSmartLightCandidate: Boolean
) {
    val isConnected: Boolean get() = isPaired
}

/**
 * Handles:
 * 1. Phone ⇄ Phone Remote Control (Send & Execute remote ZOYA-CMD commands via WhatsApp/Messenger/SMS/Notification)
 * 2. Smart Bluetooth Connect & Device Manager (Scan, list paired devices, connect audio/BLE devices)
 * 3. Smart Bluetooth RGB Light & Bulb Controller (BLE GATT protocol for Triones/ELK-BLEDOM/MagicLight + Ambient RGB Glow)
 * 4. Feature #15: Clap & Whistle to Find Phone (Real-time acoustic transient clap & high-pitch whistle detector)
 */
object ZoyaRemoteBluetoothLightManager {
    private const val TAG = "ZoyaRemoteBtLight"
    private const val PREFS_NAME = "ZoyaPrefs"
    const val KEY_CLAP_WHISTLE_FINDER = "zoya_clap_whistle_finder_enabled"
    private const val KEY_CLAP_WHISTLE_V15_MIGRATED = "zoya_clap_whistle_v15_default_off"
    const val KEY_REMOTE_PHONE_CONTROL = "zoya_remote_phone_control_enabled"
    const val KEY_REMOTE_SECRET_PIN = "zoya_remote_phone_pin"
    const val KEY_REMOTE_TARGET_CONTACT = "zoya_remote_target_contact"

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _clapWhistleEnabledFlow = MutableStateFlow(false)
    val clapWhistleEnabledFlow: StateFlow<Boolean> = _clapWhistleEnabledFlow.asStateFlow()

    private val _remotePhoneControlEnabledFlow = MutableStateFlow(true)
    val remotePhoneControlEnabledFlow: StateFlow<Boolean> = _remotePhoneControlEnabledFlow.asStateFlow()

    private val _smartLightStateFlow = MutableStateFlow(SmartLightState())
    val smartLightStateFlow: StateFlow<SmartLightState> = _smartLightStateFlow.asStateFlow()

    private val _showAmbientScreenLightFlow = MutableStateFlow(false)
    val showAmbientScreenLightFlow: StateFlow<Boolean> = _showAmbientScreenLightFlow.asStateFlow()

    val LIGHT_COLOR_PRESETS: List<SmartLightColorPreset> = listOf(
        SmartLightColorPreset("Crimson Red", 255, 35, 65),
        SmartLightColorPreset("Royal Sapphire Blue", 30, 120, 255),
        SmartLightColorPreset("Emerald Green", 16, 235, 135),
        SmartLightColorPreset("Romantic Violet", 175, 75, 255),
        SmartLightColorPreset("Rose Pink", 255, 70, 165),
        SmartLightColorPreset("Warm Candle Gold", 255, 185, 45),
        SmartLightColorPreset("Aurora Cyan", 0, 229, 255),
        SmartLightColorPreset("Pure Daylight White", 255, 248, 240)
    )

    private val _bluetoothDevicesFlow = MutableStateFlow<List<DiscoveredBluetoothDeviceInfo>>(emptyList())
    val bluetoothDevicesFlow: StateFlow<List<DiscoveredBluetoothDeviceInfo>> = _bluetoothDevicesFlow.asStateFlow()
    val pairedDevicesFlow: StateFlow<List<DiscoveredBluetoothDeviceInfo>> get() = bluetoothDevicesFlow

    private val _bluetoothStatusFlow = MutableStateFlow("Ready to scan & connect Bluetooth Headphones, Speakers & Smart RGB Lights")
    val bluetoothStatusFlow: StateFlow<String> = _bluetoothStatusFlow.asStateFlow()

    private val _isScanningBleFlow = MutableStateFlow(false)
    val isScanningBleFlow: StateFlow<Boolean> = _isScanningBleFlow.asStateFlow()

    private val _lastClapWhistleEventFlow = MutableStateFlow("")
    val lastClapWhistleEventFlow: StateFlow<String> = _lastClapWhistleEventFlow.asStateFlow()

    private val _lastRemoteCommandLogFlow = MutableStateFlow("Ready for Phone ⇄ Phone Remote Control")
    val lastRemoteCommandLogFlow: StateFlow<String> = _lastRemoteCommandLogFlow.asStateFlow()

    // Clap & Whistle real-time acoustic state
    @Volatile
    private var rollingBackgroundPeak = 900f

    @Volatile
    private var lastClapTimestampMs = 0L

    @Volatile
    private var clapStreakCount = 0

    @Volatile
    private var pendingClapCandidateAtMs = 0L

    @Volatile
    private var pendingClapCandidateRms = 0f

    @Volatile
    private var pendingClapDecayCount = 0

    @Volatile
    private var continuousSpeechFrames = 0

    @Volatile
    private var whistleStreakFrames = 0

    @Volatile
    private var prevWhistleZcr = -1

    @Volatile
    private var lastClapTriggerAtMs = 0L

    // BLE Smart Light GATT state
    private var activeLightGatt: BluetoothGatt? = null
    private var activeLightWriteChar: BluetoothGattCharacteristic? = null

    private fun ensureClapWhistleDefaultOffMigration(prefs: android.content.SharedPreferences) {
        if (!prefs.getBoolean(KEY_CLAP_WHISTLE_V15_MIGRATED, false)) {
            prefs.edit()
                .putBoolean(KEY_CLAP_WHISTLE_FINDER, false)
                .putBoolean(KEY_CLAP_WHISTLE_V15_MIGRATED, true)
                .apply()
        }
    }

    fun syncPreferences(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        ensureClapWhistleDefaultOffMigration(prefs)
        _clapWhistleEnabledFlow.value = prefs.getBoolean(KEY_CLAP_WHISTLE_FINDER, false)
        _remotePhoneControlEnabledFlow.value = prefs.getBoolean(KEY_REMOTE_PHONE_CONTROL, true)
        refreshPairedBluetoothDevices(context)
    }

    fun isClapWhistleFinderEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        ensureClapWhistleDefaultOffMigration(prefs)
        val enabled = prefs.getBoolean(KEY_CLAP_WHISTLE_FINDER, false)
        _clapWhistleEnabledFlow.value = enabled
        return enabled
    }

    fun setClapWhistleFinderEnabled(context: Context, enabled: Boolean): String {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CLAP_WHISTLE_V15_MIGRATED, true)
            .putBoolean(KEY_CLAP_WHISTLE_FINDER, enabled)
            .apply()
        resetClapWhistleDetectorState()
        _clapWhistleEnabledFlow.value = enabled
        return if (enabled) {
            "Clap & Whistle to Find Phone is now ON! Clap 2 times or whistle loudly anytime to make Zoya flash the torch and call out 'Boss, ami ekhane!'."
        } else {
            "Clap & Whistle to Find Phone is now OFF."
        }
    }

    fun isRemotePhoneControlEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_REMOTE_PHONE_CONTROL, true)
        _remotePhoneControlEnabledFlow.value = enabled
        return enabled
    }

    fun isRemoteControlEnabled(context: Context): Boolean = isRemotePhoneControlEnabled(context)

    fun setRemotePhoneControlEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_REMOTE_PHONE_CONTROL, enabled)
            .apply()
        _remotePhoneControlEnabledFlow.value = enabled
    }

    fun setRemoteControlEnabled(context: Context, enabled: Boolean) = setRemotePhoneControlEnabled(context, enabled)

    fun getRemotePin(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_REMOTE_SECRET_PIN, "1234")?.trim()?.ifEmpty { "1234" } ?: "1234"
    }

    fun getRemoteControlPin(context: Context): String = getRemotePin(context)

    fun setRemotePin(context: Context, pin: String) {
        val clean = pin.trim().ifEmpty { "1234" }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_REMOTE_SECRET_PIN, clean)
            .apply()
    }

    fun setRemoteControlPin(context: Context, pin: String) = setRemotePin(context, pin)

    fun getRemoteTargetContact(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_REMOTE_TARGET_CONTACT, "")?.trim().orEmpty()
    }

    fun getTrustedRemoteContact(context: Context): String = getRemoteTargetContact(context)

    fun setRemoteTargetContact(context: Context, contact: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_REMOTE_TARGET_CONTACT, contact.trim())
            .apply()
    }

    fun setTrustedRemoteContact(context: Context, contact: String) = setRemoteTargetContact(context, contact)

    fun dismissAmbientScreenLight() {
        _showAmbientScreenLightFlow.value = false
    }

    // =========================================================================
    // FEATURE 15: CLAP & WHISTLE TO FIND PHONE (Real-time 16kHz PCM Detector)
    // =========================================================================

    private fun resetClapWhistleDetectorState() {
        clapStreakCount = 0
        lastClapTimestampMs = 0L
        pendingClapCandidateAtMs = 0L
        pendingClapCandidateRms = 0f
        pendingClapDecayCount = 0
        continuousSpeechFrames = 0
        whistleStreakFrames = 0
        prevWhistleZcr = -1
    }

    /**
     * Analyzes each 20ms (320-sample) 16kHz PCM microphone frame for:
     * 1. Isolated Double-Clap impulse transient (2 sharp broadband spikes with rapid post-impulse decay within 190ms..850ms)
     * 2. Sustained pure sinusoidal Whistle (~1500Hz..3600Hz steady zero-crossing rate for ~300ms)
     * Rejects continuous human speech and background chatter so it never false-triggers while talking.
     */
    fun processMicFrameForClapAndWhistle(
        context: Context,
        buffer: ShortArray,
        length: Int,
        isSpeakingOrBusy: Boolean
    ) {
        if (!_clapWhistleEnabledFlow.value || isSpeakingOrBusy || length <= 0) {
            resetClapWhistleDetectorState()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastClapTriggerAtMs < 12_000L) return

        if (clapStreakCount > 0 && now - lastClapTimestampMs > 850L) {
            clapStreakCount = 0
        }

        var peak = 0
        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSample = buffer[0].toInt()

        for (i in 0 until length) {
            val s = buffer[i].toInt()
            val absS = abs(s)
            if (absS > peak) peak = absS
            sumSq += s.toDouble() * s.toDouble()
            if ((s >= 0 && prevSample < 0) || (s < 0 && prevSample >= 0)) {
                zeroCrossings++
            }
            prevSample = s
        }

        val rms = sqrt(sumSq / length).toFloat()
        val crestRatio = peak.toFloat() / max(rms, 1f)

        // 1. Verify pending clap candidate decayed rapidly (real claps decay within 20..60ms; speech stays loud)
        if (pendingClapCandidateAtMs > 0L) {
            if (rms < pendingClapCandidateRms * 0.58f && peak < 15000) {
                pendingClapDecayCount++
                if (pendingClapDecayCount >= 1) {
                    val gap = pendingClapCandidateAtMs - lastClapTimestampMs
                    if (clapStreakCount == 1 && gap in 190L..850L) {
                        resetClapWhistleDetectorState()
                        lastClapTriggerAtMs = now
                        triggerClapOrWhistleResponse(context, detectedBy = "Double Clap 👏")
                        return
                    } else {
                        clapStreakCount = 1
                        lastClapTimestampMs = pendingClapCandidateAtMs
                    }
                    pendingClapCandidateAtMs = 0L
                    pendingClapDecayCount = 0
                }
            } else if (now - pendingClapCandidateAtMs > 80L) {
                // Sustained energy -> human voice/noise, NOT an isolated clap impulse
                pendingClapCandidateAtMs = 0L
                pendingClapDecayCount = 0
            }
        }

        // 2. Clap Transient Impulse Detection (isolated high-crest spike outside sustained speech)
        val isSharpClapSpike = peak >= 21000 &&
            peak > rollingBackgroundPeak * 5.0f &&
            crestRatio >= 3.4f &&
            zeroCrossings in 45..175 &&
            continuousSpeechFrames <= 1

        if (isSharpClapSpike && pendingClapCandidateAtMs == 0L) {
            pendingClapCandidateAtMs = now
            pendingClapCandidateRms = rms
            pendingClapDecayCount = 0
        } else {
            rollingBackgroundPeak = (rollingBackgroundPeak * 0.94f + peak * 0.06f).coerceIn(700f, 12000f)
            if (rms > 1150f && !isSharpClapSpike) {
                continuousSpeechFrames = (continuousSpeechFrames + 1).coerceAtMost(50)
            } else if (rms < 900f) {
                continuousSpeechFrames = (continuousSpeechFrames - 1).coerceAtLeast(0)
            }
        }

        // 3. Pure Steady High-Pitch Whistle Detection (~1500Hz..3600Hz sinusoid)
        val zcrSteady = prevWhistleZcr < 0 || abs(zeroCrossings - prevWhistleZcr) <= 10
        val isWhistleToneFrame = rms >= 4200f &&
            zeroCrossings in 60..144 &&
            crestRatio in 1.25f..1.80f &&
            zcrSteady

        if (isWhistleToneFrame) {
            whistleStreakFrames++
            prevWhistleZcr = zeroCrossings
            if (whistleStreakFrames >= 15) { // ~300ms continuous clean whistle
                resetClapWhistleDetectorState()
                lastClapTriggerAtMs = now
                triggerClapOrWhistleResponse(context, detectedBy = "Whistle 🎵")
            }
        } else {
            whistleStreakFrames = 0
            prevWhistleZcr = -1
        }
    }

    fun triggerClapOrWhistleResponse(context: Context, detectedBy: String = "Double Clap 👏"): String {
        val appCtx = context.applicationContext
        _lastClapWhistleEventFlow.value = "$detectedBy • Boss, ami ekhane!"
        // Flash torch + speak "Boss, ami ekhane!"
        thread(start = true, name = "ZoyaClapFinder") {
            val cm = appCtx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val camId = try { cm?.cameraIdList?.firstOrNull() } catch (_: Exception) { null }
            for (i in 0 until 6) {
                if (camId != null) {
                    try { cm?.setTorchMode(camId, i % 2 == 0) } catch (_: Exception) {}
                }
                Thread.sleep(210L)
            }
            if (camId != null) {
                try { cm?.setTorchMode(camId, false) } catch (_: Exception) {}
            }
        }

        val activeService = ZoyaForegroundService.activeService
        if (activeService != null && ZoyaForegroundService.currentState == ZoyaState.LISTENING) {
            activeService.sendTextMessage(
                "[System Alert]: User just triggered '$detectedBy' to find their phone! Immediately say out loud in a cheerful, loud voice: 'Boss, ami ekhane! Apnar phone ekhane ache!'"
            )
        } else {
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val voiceName = prefs.getString("voice_name", "Aoede") ?: "Aoede"
            mainHandler.post {
                VoicePreviewPlayer.speakGuideText(
                    context = appCtx,
                    cacheKey = "${voiceName}_clap_finder_here",
                    spokenText = "Boss, ami ekhane! Apnar phone ekhane ache, flashlight jaliye diyechi!",
                    voiceName = voiceName,
                    bengaliText = "বস, আমি এখানে! আপনার ফোন এখানেই আছে!",
                    englishText = "Boss, I am right here! Your phone is right here!",
                    onStarted = {},
                    onFinished = {}
                )
            }
        }
        return "Triggered Clap & Whistle Phone Finder ($detectedBy) with flashlight strobe and voice response!"
    }

    // =========================================================================
    // FEATURE: SMART BLUETOOTH CONNECT & DEVICE MANAGER
    // =========================================================================

    fun hasBluetoothConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasBluetoothScanPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshPairedBluetoothDevices(context: Context): List<DiscoveredBluetoothDeviceInfo> {
        if (!hasBluetoothConnectPermission(context)) {
            return emptyList()
        }
        return try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter ?: return emptyList()
            val bonded = adapter.bondedDevices.orEmpty()
            val mapped = bonded.map { dev ->
                val devName = dev.name?.ifBlank { "Bluetooth Device" } ?: "Bluetooth Device"
                DiscoveredBluetoothDeviceInfo(
                    name = devName,
                    address = dev.address,
                    isPaired = true,
                    isSmartLightCandidate = isLikelySmartLightName(devName)
                )
            }
            _bluetoothDevicesFlow.value = mapped
            mapped
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read bonded Bluetooth devices: ${e.message}")
            emptyList()
        }
    }

    private fun isLikelySmartLightName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains("led") ||
            lower.contains("light") ||
            lower.contains("bulb") ||
            lower.contains("rgb") ||
            lower.contains("bledom") ||
            lower.contains("triones") ||
            lower.contains("elk") ||
            lower.contains("magic") ||
            lower.contains("lamp") ||
            lower.contains("strip")
    }

    @SuppressLint("MissingPermission")
    fun controlBluetoothConnection(
        context: Context,
        actionRaw: String,
        deviceNameRaw: String = ""
    ): String {
        val action = actionRaw.trim().lowercase()
        val targetDevice = deviceNameRaw.trim()
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bm?.adapter
            ?: return "This device does not have a Bluetooth adapter."

        if (!hasBluetoothConnectPermission(context)) {
            openBluetoothSettings(context)
            return "Opened Bluetooth Settings. Please allow Nearby Devices (Bluetooth) permission in Zoya > All Permissions so I can manage Bluetooth directly."
        }

        return when {
            action.contains("off") || action.contains("disable") || action.contains("bondho") -> {
                val turnedOff = try {
                    @Suppress("DEPRECATION")
                    adapter.disable()
                } catch (_: Exception) {
                    false
                }
                if (!turnedOff) {
                    openBluetoothSettings(context)
                    "Opened Bluetooth controls so you can tap Off (Android 13+ requires confirmation)."
                } else {
                    "Bluetooth turned OFF."
                }
            }

            action.contains("on") || action.contains("enable") || action.contains("chalu") -> {
                if (adapter.isEnabled) {
                    val paired = refreshPairedBluetoothDevices(context)
                    val names = paired.take(5).joinToString(", ") { it.name }.ifEmpty { "none paired yet" }
                    "Bluetooth is already ON. Paired devices: $names."
                } else {
                    val turnedOn = try {
                        @Suppress("DEPRECATION")
                        adapter.enable()
                    } catch (_: Exception) {
                        false
                    }
                    if (!turnedOn) {
                        try {
                            val enableIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(enableIntent)
                        } catch (_: Exception) {
                            openBluetoothSettings(context)
                        }
                    }
                    "Turning Bluetooth ON..."
                }
            }

            action.contains("scan") || action.contains("list") || action.contains("search") || action.contains("dekho") -> {
                val paired = refreshPairedBluetoothDevices(context)
                startBleLightAndDeviceScan(context)
                if (paired.isEmpty()) {
                    openBluetoothSettings(context)
                    "Scanning for nearby Bluetooth devices and opened Bluetooth Settings."
                } else {
                    val summary = paired.joinToString(", ") { "${it.name} (${it.address})" }
                    "Scanning nearby Bluetooth devices. Paired devices ready: $summary."
                }
            }

            else -> {
                // Connect to a specific Bluetooth device (headphone, speaker, watch, smart light, other phone)
                val paired = refreshPairedBluetoothDevices(context)
                if (targetDevice.isNotEmpty()) {
                    val matched = paired.firstOrNull {
                        it.name.equals(targetDevice, ignoreCase = true) ||
                            it.name.lowercase().contains(targetDevice.lowercase()) ||
                            targetDevice.lowercase().contains(it.name.lowercase())
                    }
                    if (matched != null) {
                        if (matched.isSmartLightCandidate) {
                            connectToBleSmartLight(context, matched.address, matched.name)
                            return "Connecting to Bluetooth Smart Light '${matched.name}' (${matched.address})..."
                        }
                        openBluetoothSettings(context)
                        mainHandler.postDelayed({
                            com.example.accessibility.ZoyaAccessibilityService.clickTextOnScreen(matched.name)
                        }, 900L)
                        return "Connecting to Bluetooth device '${matched.name}'..."
                    }
                }
                openBluetoothSettings(context)
                if (targetDevice.isNotEmpty()) {
                    mainHandler.postDelayed({
                        com.example.accessibility.ZoyaAccessibilityService.clickTextOnScreen(targetDevice)
                    }, 950L)
                    "Opened Bluetooth Settings and searching for '$targetDevice' to connect."
                } else {
                    val listText = paired.take(4).joinToString(", ") { it.name }.ifEmpty { "No paired devices" }
                    "Opened Bluetooth Settings. Paired devices: $listText."
                }
            }
        }
    }

    fun openBluetoothSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Could not open Bluetooth settings: ${e.message}")
        }
    }

    // =========================================================================
    // FEATURE: SMART BLUETOOTH RGB LIGHT & BULB CONTROLLER (BLE + Ambient Mode)
    // =========================================================================

    @SuppressLint("MissingPermission")
    fun startBleLightAndDeviceScan(context: Context): String {
        if (!hasBluetoothScanPermission(context) || !hasBluetoothConnectPermission(context)) {
            _bluetoothStatusFlow.value = "Bluetooth Scan permission needed — grant in All Permissions"
            return "Please grant Nearby Bluetooth permission in Zoya > All Permissions."
        }
        try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val scanner = bm?.adapter?.bluetoothLeScanner
                ?: return "Bluetooth LE Scanner unavailable (turn Bluetooth ON first)."
            _isScanningBleFlow.value = true
            _bluetoothStatusFlow.value = "Scanning for nearby Bluetooth Headphones, Speakers & BLE RGB Lights..."
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult?) {
                    val device = result?.device ?: return
                    val name = device.name?.trim().orEmpty()
                    if (name.isEmpty()) return
                    val current = _bluetoothDevicesFlow.value.toMutableList()
                    if (current.none { it.address == device.address }) {
                        val isLight = isLikelySmartLightName(name)
                        current.add(
                            DiscoveredBluetoothDeviceInfo(
                                name = name,
                                address = device.address,
                                isPaired = device.bondState == BluetoothDevice.BOND_BONDED,
                                isSmartLightCandidate = isLight
                            )
                        )
                        _bluetoothDevicesFlow.value = current
                        if (isLight && activeLightGatt == null) {
                            connectToBleSmartLight(context, device.address, name)
                        }
                    }
                }
            }
            scanner.startScan(callback)
            mainHandler.postDelayed({
                _isScanningBleFlow.value = false
                _bluetoothStatusFlow.value = "Found ${_bluetoothDevicesFlow.value.size} Bluetooth device(s)"
                try { scanner.stopScan(callback) } catch (_: Exception) {}
            }, 6_000L)
            return "Scanning nearby Bluetooth & BLE RGB Smart Lights for 6 seconds..."
        } catch (e: Exception) {
            _isScanningBleFlow.value = false
            Log.w(TAG, "BLE scan error: ${e.message}")
            return "Bluetooth scan error: ${e.message}"
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToBleSmartLight(context: Context, address: String, displayName: String): String {
        if (!hasBluetoothConnectPermission(context)) {
            return "Please grant Bluetooth Connect permission first."
        }
        try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val device = bm?.adapter?.getRemoteDevice(address)
                ?: return "Could not reach BLE Light $displayName"
            activeLightGatt?.close()
            activeLightGatt = device.connectGatt(context.applicationContext, false, object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        _smartLightStateFlow.value = _smartLightStateFlow.value.copy(
                            connectedBleLightName = displayName
                        )
                        gatt.discoverServices()
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        if (_smartLightStateFlow.value.connectedBleLightName == displayName) {
                            _smartLightStateFlow.value = _smartLightStateFlow.value.copy(
                                connectedBleLightName = null
                            )
                        }
                    }
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    for (service in gatt.services.orEmpty()) {
                        for (ch in service.characteristics.orEmpty()) {
                            val props = ch.properties
                            val isWritable = (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                                (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                            if (isWritable) {
                                activeLightWriteChar = ch
                                val st = _smartLightStateFlow.value
                                sendBleRgbPayload(gatt, ch, st.isOn, st.red, st.green, st.blue)
                                return
                            }
                        }
                    }
                }
            })
            return "Connecting to BLE Smart RGB Light '$displayName'..."
        } catch (e: Exception) {
            Log.w(TAG, "connectToBleSmartLight failed: ${e.message}")
            return "Failed to connect to '$displayName': ${e.message}"
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendBleRgbPayload(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        isOn: Boolean,
        r: Int,
        g: Int,
        b: Int
    ) {
        try {
            // Universal BLE RGB packets:
            // 1) Triones / MagicLight / HappyLighting: [0x56, R, G, B, 0x00, 0xF0, 0xAA] (Power: [0xCC, 0x23/0x24, 0x33])
            // 2) ELK-BLEDOM / LotusLantern: [0x7E, 0x00, 0x05, 0x03, R, G, B, 0x00, 0xEF]
            val nameLower = _smartLightStateFlow.value.connectedBleLightName?.lowercase().orEmpty()
            val payload = if (!isOn) {
                if (nameLower.contains("bledom") || nameLower.contains("elk")) {
                    byteArrayOf(0x7E, 0x00, 0x04, 0x00, 0x00, 0x00, 0xFF.toByte(), 0x00, 0xEF.toByte())
                } else {
                    byteArrayOf(0xCC.toByte(), 0x24, 0x33)
                }
            } else {
                if (nameLower.contains("bledom") || nameLower.contains("elk")) {
                    byteArrayOf(
                        0x7E, 0x00, 0x05, 0x03,
                        r.toByte(), g.toByte(), b.toByte(),
                        0x00, 0xEF.toByte()
                    )
                } else {
                    byteArrayOf(
                        0x56,
                        r.toByte(), g.toByte(), b.toByte(),
                        0x00, 0xF0.toByte(), 0xAA.toByte()
                    )
                }
            }
            @Suppress("DEPRECATION")
            characteristic.value = payload
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        } catch (e: Exception) {
            Log.w(TAG, "BLE RGB write failed: ${e.message}")
        }
    }

    fun controlSmartLight(
        context: Context,
        actionOrColorRaw: String,
        brightnessPercent: Int = 100,
        showAmbientGlow: Boolean = false
    ): String {
        val lower = actionOrColorRaw.trim().lowercase()
        val clampedBrightness = brightnessPercent.coerceIn(10, 100)

        if (lower.contains("off") || lower.contains("bondho") || lower.contains("nibhao")) {
            _smartLightStateFlow.value = _smartLightStateFlow.value.copy(isOn = false)
            _showAmbientScreenLightFlow.value = false
            // Also turn off phone flashlight if it was on
            try {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                val camId = cm?.cameraIdList?.firstOrNull()
                if (camId != null) cm.setTorchMode(camId, false)
            } catch (_: Exception) {}
            val gatt = activeLightGatt
            val ch = activeLightWriteChar
            if (gatt != null && ch != null) {
                sendBleRgbPayload(gatt, ch, false, 0, 0, 0)
            }
            return "Smart Light & Torch turned OFF."
        }

        val (colorName, rgb) = when {
            lower.contains("red") || lower.contains("lal") || lower.contains("লাল") ->
                "Crimson Red" to Triple(255, 35, 65)
            lower.contains("blue") || lower.contains("nil") || lower.contains("নীল") ->
                "Royal Sapphire Blue" to Triple(30, 120, 255)
            lower.contains("green") || lower.contains("sobuj") || lower.contains("সবুজ") ->
                "Emerald Green" to Triple(16, 235, 135)
            lower.contains("purple") || lower.contains("violet") || lower.contains("romantic") || lower.contains("beguni") ->
                "Romantic Violet" to Triple(175, 75, 255)
            lower.contains("pink") || lower.contains("gulabi") || lower.contains("golapi") || lower.contains("love") ->
                "Rose Pink" to Triple(255, 70, 165)
            lower.contains("yellow") || lower.contains("gold") || lower.contains("holud") || lower.contains("warm") ->
                "Warm Candle Gold" to Triple(255, 185, 45)
            lower.contains("cyan") || lower.contains("sky") || lower.contains("akash") || lower.contains("disco") ->
                "Aurora Cyan" to Triple(0, 229, 255)
            else ->
                "Pure Daylight White" to Triple(255, 248, 240)
        }

        val scale = clampedBrightness / 100f
        val r = (rgb.first * scale).toInt().coerceIn(0, 255)
        val g = (rgb.second * scale).toInt().coerceIn(0, 255)
        val b = (rgb.third * scale).toInt().coerceIn(0, 255)

        // Attempt auto-connect to any paired BLE Smart Light if not connected yet
        if (activeLightGatt == null) {
            val pairedLights = refreshPairedBluetoothDevices(context).filter { it.isSmartLightCandidate }
            pairedLights.firstOrNull()?.let { candidate ->
                connectToBleSmartLight(context, candidate.address, candidate.name)
            }
            startBleLightAndDeviceScan(context)
        }

        _smartLightStateFlow.value = _smartLightStateFlow.value.copy(
            isOn = true,
            colorName = colorName,
            red = r,
            green = g,
            blue = b,
            brightnessPercent = clampedBrightness
        )

        if (showAmbientGlow || activeLightGatt == null) {
            _showAmbientScreenLightFlow.value = true
        }

        val gatt = activeLightGatt
        val ch = activeLightWriteChar
        return if (gatt != null && ch != null) {
            sendBleRgbPayload(gatt, ch, true, r, g, b)
            "Smart Bluetooth Light (${_smartLightStateFlow.value.connectedBleLightName}) set to $colorName at $clampedBrightness% brightness!"
        } else {
            "Smart Light set to $colorName ($clampedBrightness%)! Scanning for nearby Bluetooth BLE RGB lights and activated Ambient RGB Room Light glow."
        }
    }

    // =========================================================================
    // FEATURE: PHONE ⇄ PHONE REMOTE CONTROL (Control Another Mobile by Voice)
    // =========================================================================

    /**
     * Sends a remote control command packet `#ZOYA-CMD:<PIN>:<ACTION>:<PARAM>` to another phone
     * via WhatsApp, Messenger, or SMS so the other phone's Zoya executes it automatically!
     */
    fun sendRemoteCommandToOtherPhone(
        context: Context,
        targetContactRaw: String,
        remoteActionRaw: String,
        parameterRaw: String = "",
        platformRaw: String = "whatsapp"
    ): String {
        val savedTarget = getRemoteTargetContact(context)
        val targetContact = targetContactRaw.trim().ifEmpty { savedTarget }
        if (targetContact.isEmpty()) {
            return "Please tell me the contact name or number of the other phone (or save a Remote Target Phone in Settings > Live Screen & Mobile Control)."
        }

        val pin = getRemotePin(context)
        val normalizedAction = normalizeRemoteActionKey(remoteActionRaw)
        val cleanParam = parameterRaw.trim().ifEmpty { "default" }
        val commandPacket = "#ZOYA-CMD:$pin:$normalizedAction:$cleanParam"

        _lastRemoteCommandLogFlow.value = "Sent -> $targetContact: $normalizedAction ($cleanParam)"

        val sendResult = ToolExecutionEngine(context).sendDirectMessage(
            nameOrNumber = targetContact,
            message = commandPacket,
            platformRaw = platformRaw
        )
        return "Sent Remote Phone Control command ($normalizedAction) to '$targetContact'. $sendResult"
    }

    private fun normalizeRemoteActionKey(raw: String): String {
        val lower = raw.trim().lowercase()
        return when {
            lower.contains("torch_off") || (lower.contains("torch") && lower.contains("off")) || (lower.contains("light") && lower.contains("off")) ->
                "TORCH_OFF"
            lower.contains("torch") || lower.contains("flash") || lower.contains("light") ->
                "TORCH_ON"
            lower.contains("ring") || lower.contains("siren") || lower.contains("alarm") || lower.contains("find") || lower.contains("baja") ->
                "RING_SIREN"
            lower.contains("stop_siren") || lower.contains("silent") || lower.contains("mute") ->
                "MUTE"
            lower.contains("photo") || lower.contains("selfie") || lower.contains("camera") || lower.contains("chobi") ->
                "TAKE_PHOTO"
            lower.contains("battery") || lower.contains("charge") || lower.contains("status") ->
                "BATTERY_REPORT"
            lower.contains("lock") ->
                "LOCK_SCREEN"
            lower.contains("vol") || lower.contains("sound") ->
                "VOLUME_MAX"
            lower.contains("speak") || lower.contains("say") || lower.contains("bolo") ->
                "SPEAK_TEXT"
            else ->
                raw.trim().uppercase().replace(" ", "_")
        }
    }

    /**
     * Inspects incoming notifications (from WhatsApp, Messenger, Telegram, or SMS) for `#ZOYA-CMD:<PIN>:<ACTION>:<PARAM>`.
     * IfRemote Phone Control is enabled and the PIN matches, executes the command on THIS device automatically!
     */
    fun onIncomingMessageInspectForRemoteControl(
        context: Context,
        senderName: String,
        messageText: String
    ): Boolean {
        if (!isRemotePhoneControlEnabled(context)) return false
        val trimmed = messageText.trim()
        if (!trimmed.contains("#ZOYA-CMD:", ignoreCase = true)) return false

        val packet = trimmed.substringAfter("#ZOYA-CMD:", "").trim()
        val parts = packet.split(":", limit = 3)
        if (parts.size < 2) return false

        val incomingPin = parts[0].trim()
        val expectedPin = getRemotePin(context)
        if (incomingPin != expectedPin) {
            _lastRemoteCommandLogFlow.value = "Blocked remote command from $senderName (Wrong PIN)"
            return false
        }

        val action = parts[1].trim().uppercase()
        val param = parts.getOrNull(2)?.trim().orEmpty()
        executeIncomingRemoteCommand(context.applicationContext, senderName, action, param)
        return true
    }

    fun executeIncomingRemoteCommand(
        context: Context,
        senderName: String,
        action: String,
        param: String
    ): String {
        val summary = when (action) {
            "TORCH_ON" -> {
                try {
                    val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                    val camId = cm?.cameraIdList?.firstOrNull()
                    if (camId != null) cm.setTorchMode(camId, true)
                } catch (_: Exception) {}
                "Remote Torch turned ON by $senderName"
            }
            "TORCH_OFF" -> {
                try {
                    val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                    val camId = cm?.cameraIdList?.firstOrNull()
                    if (camId != null) cm.setTorchMode(camId, false)
                } catch (_: Exception) {}
                "Remote Torch turned OFF by $senderName"
            }
            "RING_SIREN" -> {
                ZoyaExtraPowerFeatures.startFindMyPhoneSiren(context)
                "Remote Find-My-Phone Siren triggered by $senderName"
            }
            "TAKE_PHOTO" -> {
                ZoyaExtraPowerFeatures.triggerVoicePhotoCapture(context, if (param.isBlank()) "front" else param)
                "Remote Camera Selfie triggered by $senderName"
            }
            "LOCK_SCREEN" -> {
                com.example.accessibility.ZoyaAccessibilityService.lockScreenNow()
                "Remote Screen Lock triggered by $senderName"
            }
            "BATTERY_REPORT" -> {
                val report = ZoyaSmartFeaturesManager.getBatteryStatusReport(context)
                scope.launch {
                    ZoyaSmartFeaturesManager.trySendBackgroundDirectReply(
                        context = context,
                        recipientQuery = senderName,
                        messageText = "Zoya Remote Status: $report"
                    )
                }
                "Sent Remote Battery Report ($report) to $senderName"
            }
            "SPEAK_TEXT" -> {
                val spoken = param.ifBlank { "Hello Boss, remote voice message received!" }
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val voiceName = prefs.getString("voice_name", "Aoede") ?: "Aoede"
                mainHandler.post {
                    VoicePreviewPlayer.speakGuideText(
                        context = context,
                        cacheKey = "${voiceName}_remote_speak_${spoken.hashCode()}",
                        spokenText = spoken,
                        voiceName = voiceName,
                        bengaliText = spoken,
                        englishText = spoken,
                        onStarted = {},
                        onFinished = {}
                    )
                }
                "Spoke remote message from $senderName: \"$spoken\""
            }
            else -> {
                "Executed remote command $action from $senderName"
            }
        }
        _lastRemoteCommandLogFlow.value = summary
        return summary
    }
}
