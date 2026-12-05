package com.example.features

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.ZoyaForegroundService
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class DiscoveredBluetoothDeviceInfo(
    val name: String,
    val address: String,
    val isPaired: Boolean
) {
    val isConnected: Boolean get() = isPaired
}

/**
 * Handles:
 * 1. Smart Bluetooth Connect & Device Manager (Scan, list paired devices, connect audio/BLE devices)
 * 2. Clap & Whistle to Find Phone (Real-time acoustic transient clap & high-pitch whistle detector)
 */
object ZoyaRemoteBluetoothLightManager {
    private const val TAG = "ZoyaRemoteBtLight"
    private const val PREFS_NAME = "ZoyaPrefs"
    const val KEY_CLAP_WHISTLE_FINDER = "zoya_clap_whistle_finder_enabled"
    private const val KEY_CLAP_WHISTLE_V15_MIGRATED = "zoya_clap_whistle_v15_default_off"

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _clapWhistleEnabledFlow = MutableStateFlow(false)
    val clapWhistleEnabledFlow: StateFlow<Boolean> = _clapWhistleEnabledFlow.asStateFlow()

    private val _bluetoothDevicesFlow = MutableStateFlow<List<DiscoveredBluetoothDeviceInfo>>(emptyList())
    val bluetoothDevicesFlow: StateFlow<List<DiscoveredBluetoothDeviceInfo>> = _bluetoothDevicesFlow.asStateFlow()
    val pairedDevicesFlow: StateFlow<List<DiscoveredBluetoothDeviceInfo>> get() = bluetoothDevicesFlow

    private val _bluetoothStatusFlow = MutableStateFlow("Ready to scan & connect Bluetooth Headphones, Speakers & Watches")
    val bluetoothStatusFlow: StateFlow<String> = _bluetoothStatusFlow.asStateFlow()

    private val _isScanningBleFlow = MutableStateFlow(false)
    val isScanningBleFlow: StateFlow<Boolean> = _isScanningBleFlow.asStateFlow()

    private val _lastClapWhistleEventFlow = MutableStateFlow("")
    val lastClapWhistleEventFlow: StateFlow<String> = _lastClapWhistleEventFlow.asStateFlow()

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

    // =========================================================================
    // CLAP & WHISTLE TO FIND PHONE (Real-time 16kHz PCM Detector)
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
                pendingClapCandidateAtMs = 0L
                pendingClapDecayCount = 0
            }
        }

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

        val zcrSteady = prevWhistleZcr < 0 || abs(zeroCrossings - prevWhistleZcr) <= 10
        val isWhistleToneFrame = rms >= 4200f &&
            zeroCrossings in 60..144 &&
            crestRatio in 1.25f..1.80f &&
            zcrSteady

        if (isWhistleToneFrame) {
            whistleStreakFrames++
            prevWhistleZcr = zeroCrossings
            if (whistleStreakFrames >= 15) {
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
    // SMART BLUETOOTH CONNECT & DEVICE MANAGER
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
                    isPaired = true
                )
            }
            _bluetoothDevicesFlow.value = mapped
            mapped
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read bonded Bluetooth devices: ${e.message}")
            emptyList()
        }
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
                startBluetoothDeviceScan(context)
                if (paired.isEmpty()) {
                    openBluetoothSettings(context)
                    "Scanning for nearby Bluetooth devices and opened Bluetooth Settings."
                } else {
                    val summary = paired.joinToString(", ") { "${it.name} (${it.address})" }
                    "Scanning nearby Bluetooth devices. Paired devices ready: $summary."
                }
            }

            else -> {
                val paired = refreshPairedBluetoothDevices(context)
                if (targetDevice.isNotEmpty()) {
                    val matched = paired.firstOrNull {
                        it.name.equals(targetDevice, ignoreCase = true) ||
                            it.name.lowercase().contains(targetDevice.lowercase()) ||
                            targetDevice.lowercase().contains(it.name.lowercase())
                    }
                    if (matched != null) {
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

    @SuppressLint("MissingPermission")
    fun startBluetoothDeviceScan(context: Context): String {
        if (!hasBluetoothScanPermission(context) || !hasBluetoothConnectPermission(context)) {
            _bluetoothStatusFlow.value = "Bluetooth Scan permission needed — grant in All Permissions"
            return "Please grant Nearby Bluetooth permission in Zoya > All Permissions."
        }
        try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val scanner = bm?.adapter?.bluetoothLeScanner
                ?: return "Bluetooth LE Scanner unavailable (turn Bluetooth ON first)."
            _isScanningBleFlow.value = true
            _bluetoothStatusFlow.value = "Scanning for nearby Bluetooth Headphones, Speakers & Watches..."
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult?) {
                    val device = result?.device ?: return
                    val name = device.name?.trim().orEmpty()
                    if (name.isEmpty()) return
                    val current = _bluetoothDevicesFlow.value.toMutableList()
                    if (current.none { it.address == device.address }) {
                        current.add(
                            DiscoveredBluetoothDeviceInfo(
                                name = name,
                                address = device.address,
                                isPaired = device.bondState == BluetoothDevice.BOND_BONDED
                            )
                        )
                        _bluetoothDevicesFlow.value = current
                    }
                }
            }
            scanner.startScan(callback)
            mainHandler.postDelayed({
                _isScanningBleFlow.value = false
                _bluetoothStatusFlow.value = "Found ${_bluetoothDevicesFlow.value.size} Bluetooth device(s)"
                try { scanner.stopScan(callback) } catch (_: Exception) {}
            }, 6_000L)
            return "Scanning nearby Bluetooth devices for 6 seconds..."
        } catch (e: Exception) {
            _isScanningBleFlow.value = false
            Log.w(TAG, "BLE scan error: ${e.message}")
            return "Bluetooth scan error: ${e.message}"
        }
    }
}
