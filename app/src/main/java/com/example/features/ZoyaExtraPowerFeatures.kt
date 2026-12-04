package com.example.features

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import com.example.accessibility.ZoyaAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class VoicePhotoCaptureRequest(
    val requestId: Long,
    val useFrontCamera: Boolean,
    val countdownSeconds: Int = 3
)

object ZoyaExtraPowerFeatures {
    private const val TAG = "ZoyaExtraFeatures"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .build()

    // 1. Voice Selfie & Photo Capture state
    private val _voicePhotoRequestFlow = MutableStateFlow<VoicePhotoCaptureRequest?>(null)
    val voicePhotoRequestFlow: StateFlow<VoicePhotoCaptureRequest?> = _voicePhotoRequestFlow.asStateFlow()

    // 2. Find My Phone Siren & Flashlight Strobe state
    private val _isFindMyPhoneActiveFlow = MutableStateFlow(false)
    val isFindMyPhoneActiveFlow: StateFlow<Boolean> = _isFindMyPhoneActiveFlow.asStateFlow()
    private var sirenJob: Job? = null

    fun triggerVoicePhotoCapture(
        context: Context,
        cameraTypeRaw: String
    ): String {
        val lower = cameraTypeRaw.trim().lowercase()
        val useFront = lower.contains("front") ||
            lower.contains("selfie") ||
            lower.contains("samne") ||
            lower.isEmpty()

        val hasCameraPerm = context.checkSelfPermission(android.Manifest.permission.CAMERA) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

        if (hasCameraPerm) {
            _voicePhotoRequestFlow.value = VoicePhotoCaptureRequest(
                requestId = System.currentTimeMillis(),
                useFrontCamera = useFront,
                countdownSeconds = 3
            )
        }

        // Also support system camera intent + Accessibility shutter tap if user is outside Zoya app
        val isAppInForeground = com.example.overlay.ZoyaOverlayManager.isAppInForeground
        if (!isAppInForeground || !hasCameraPerm) {
            try {
                val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (useFront) {
                        putExtra("android.intent.extras.CAMERA_FACING", 1)
                        putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                        putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
                    } else {
                        putExtra("android.intent.extras.CAMERA_FACING", 0)
                        putExtra("android.intent.extras.LENS_FACING_BACK", 1)
                        putExtra("android.intent.extra.USE_FRONT_CAMERA", false)
                    }
                }
                context.startActivity(intent)
                ZoyaAccessibilityService.clickCameraShutterAfterDelay(2700L)
                return if (useFront) {
                    "Opened front camera for a selfie and will click the shutter in 3 seconds! Tell the user to smile."
                } else {
                    "Opened back camera and will take the photo in 3 seconds!"
                }
            } catch (e: Exception) {
                Log.w(TAG, "System camera launch failed: ${e.message}")
            }
        }

        return if (useFront) {
            "Started 3-second voice selfie countdown on front camera! Tell the user to smile—photo will be saved to Gallery automatically."
        } else {
            "Started 3-second photo capture countdown on back camera! Photo will be saved to Gallery automatically."
        }
    }

    fun clearVoicePhotoRequest(requestId: Long) {
        val current = _voicePhotoRequestFlow.value
        if (current != null && current.requestId == requestId) {
            _voicePhotoRequestFlow.value = null
        }
    }

    fun saveCapturedPhotoToGallery(
        context: Context,
        jpegBytes: ByteArray,
        isSelfie: Boolean
    ): Uri? {
        return try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val prefix = if (isSelfie) "Zoya_Selfie" else "Zoya_Photo"
            val fileName = "${prefix}_$stamp.jpg"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Zoya")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                out.write(jpegBytes)
                out.flush()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            }

            mainHandler.post {
                Toast.makeText(
                    context,
                    if (isSelfie) "Selfie Gallery-te save hoyeche! 📸" else "Photo Gallery-te save hoyeche! 📸",
                    Toast.LENGTH_SHORT
                ).show()
            }
            uri
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save photo to MediaStore", e)
            null
        }
    }

    fun startFindMyPhoneSiren(context: Context): String {
        if (_isFindMyPhoneActiveFlow.value) {
            return "Find My Phone siren and flashlight strobe are already ringing!"
        }
        _isFindMyPhoneActiveFlow.value = true
        sirenJob?.cancel()

        val appCtx = context.applicationContext
        sirenJob = scope.launch {
            var toneGen: ToneGenerator? = null
            val cameraManager = appCtx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val cameraId = try {
                cameraManager?.cameraIdList?.firstOrNull()
            } catch (_: Exception) {
                null
            }
            var torchOn = false

            try {
                // Boost volume so the user can hear the phone from across the room
                val audioCtx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    appCtx.createAttributionContext("zoya_audio")
                } else {
                    appCtx
                }
                val am = audioCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                am?.let {
                    val maxAlarm = it.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                    it.setStreamVolume(AudioManager.STREAM_ALARM, maxAlarm, 0)
                    val maxMusic = it.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    it.setStreamVolume(AudioManager.STREAM_MUSIC, maxMusic, 0)
                }

                toneGen = ToneGenerator(AudioManager.STREAM_ALARM, 100)
                val endAt = System.currentTimeMillis() + 12_000L

                while (isActive && _isFindMyPhoneActiveFlow.value && System.currentTimeMillis() < endAt) {
                    torchOn = !torchOn
                    if (cameraId != null) {
                        try {
                            cameraManager?.setTorchMode(cameraId, torchOn)
                        } catch (_: Exception) {}
                    }
                    try {
                        toneGen.startTone(ToneGenerator.TONE_CDMA_HIGH_L, 260)
                    } catch (_: Exception) {}
                    delay(340L)
                }
            } catch (e: Exception) {
                Log.w(TAG, "FindMyPhone siren error: ${e.message}")
            } finally {
                if (cameraId != null) {
                    try {
                        cameraManager?.setTorchMode(cameraId, false)
                    } catch (_: Exception) {}
                }
                try {
                    toneGen?.release()
                } catch (_: Exception) {}
                _isFindMyPhoneActiveFlow.value = false
            }
        }
        return "Activated Find My Phone Siren and Flashlight Strobe at 100% volume for 12 seconds! Tell the user 'Ami ekhane achi! Flashlight aar alarm bajacchi!'"
    }

    fun stopFindMyPhoneSiren(context: Context): String {
        val wasActive = _isFindMyPhoneActiveFlow.value
        _isFindMyPhoneActiveFlow.value = false
        sirenJob?.cancel()
        sirenJob = null
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val camId = cm?.cameraIdList?.firstOrNull()
            if (camId != null) cm.setTorchMode(camId, false)
        } catch (_: Exception) {}
        return if (wasActive) "Stopped Find My Phone siren and flashlight." else "Find My Phone siren was already off."
    }

    suspend fun fetchLiveWeatherReport(cityRaw: String): String = withContext(Dispatchers.IO) {
        val city = cityRaw.trim().ifEmpty { "Dhaka" }
        val (lat, lon, resolvedName) = resolveCityCoordinates(city)

        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=1"

        return@withContext try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Zoya-Assistant-Android/1.8")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use "Could not fetch live weather right now (HTTP ${response.code})."
                }
                val body = response.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val current = root["current"]?.jsonObject
                val daily = root["daily"]?.jsonObject

                val tempC = current?.get("temperature_2m")?.jsonPrimitive?.doubleOrNull
                val feelsLikeC = current?.get("apparent_temperature")?.jsonPrimitive?.doubleOrNull
                val humidity = current?.get("relative_humidity_2m")?.jsonPrimitive?.intOrNull
                val windKmh = current?.get("wind_speed_10m")?.jsonPrimitive?.doubleOrNull
                val weatherCode = current?.get("weather_code")?.jsonPrimitive?.intOrNull ?: 0

                val maxTemp = daily?.get("temperature_2m_max")?.jsonArray?.firstOrNull()?.jsonPrimitive?.doubleOrNull
                val minTemp = daily?.get("temperature_2m_min")?.jsonArray?.firstOrNull()?.jsonPrimitive?.doubleOrNull
                val rainProb = daily?.get("precipitation_probability_max")?.jsonArray?.firstOrNull()?.jsonPrimitive?.intOrNull ?: 0

                val conditionDesc = describeWeatherCode(weatherCode)
                buildString {
                    append("Live Weather for $resolvedName: ")
                    append("Current Temperature ${tempC ?: "--"}°C (Feels like ${feelsLikeC ?: tempC ?: "--"}°C), ")
                    append("Condition: $conditionDesc, ")
                    append("Humidity: ${humidity ?: "--"}%, Wind: ${windKmh ?: "--"} km/h. ")
                    if (maxTemp != null && minTemp != null) {
                        append("Today's High: ${maxTemp}°C, Low: ${minTemp}°C. ")
                    }
                    append("Rain Probability today: $rainProb%.")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Weather fetch failed: ${e.message}")
            "Could not fetch live weather right now: ${e.message}"
        }
    }

    private fun resolveCityCoordinates(cityRaw: String): Triple<Double, Double, String> {
        val lower = cityRaw.lowercase()
        when {
            lower.contains("dhaka") -> return Triple(23.8103, 90.4125, "Dhaka")
            lower.contains("chittagong") || lower.contains("chattogram") -> return Triple(22.3569, 91.7832, "Chattogram")
            lower.contains("sylhet") -> return Triple(24.8949, 91.8687, "Sylhet")
            lower.contains("rajshahi") -> return Triple(24.3745, 88.6042, "Rajshahi")
            lower.contains("khulna") -> return Triple(22.8456, 89.5403, "Khulna")
            lower.contains("barisal") || lower.contains("barishal") -> return Triple(22.7010, 90.3535, "Barishal")
            lower.contains("rangpur") -> return Triple(25.7439, 89.2752, "Rangpur")
            lower.contains("mymensingh") -> return Triple(24.7471, 90.4203, "Mymensingh")
            lower.contains("comilla") || lower.contains("cumilla") -> return Triple(23.4607, 91.1809, "Cumilla")
            lower.contains("kolkata") -> return Triple(22.5726, 88.3639, "Kolkata")
            lower.contains("delhi") -> return Triple(28.6139, 77.2090, "New Delhi")
            lower.contains("mumbai") -> return Triple(19.0760, 72.8777, "Mumbai")
        }

        // Dynamic geocoding lookup via Open-Meteo Geocoding API
        return try {
            val encoded = Uri.encode(cityRaw)
            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json"
            val req = Request.Builder().url(geoUrl).build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val root = json.parseToJsonElement(body).jsonObject
                    val first = root["results"]?.jsonArray?.firstOrNull()?.jsonObject
                    val lat = first?.get("latitude")?.jsonPrimitive?.doubleOrNull
                    val lon = first?.get("longitude")?.jsonPrimitive?.doubleOrNull
                    val name = first?.get("name")?.jsonPrimitive?.content ?: cityRaw
                    if (lat != null && lon != null) {
                        return@use Triple(lat, lon, name)
                    }
                }
                Triple(23.8103, 90.4125, "Dhaka")
            }
        } catch (_: Exception) {
            Triple(23.8103, 90.4125, "Dhaka")
        }
    }

    private fun describeWeatherCode(code: Int): String = when (code) {
        0 -> "Clear Sky (পরিষ্কার আকাশ)"
        1, 2, 3 -> "Partly Cloudy (আংশিক মেঘলা)"
        45, 48 -> "Foggy (কুয়াশা)"
        51, 53, 55 -> "Light Drizzle (গুঁড়ি গুঁড়ি বৃষ্টি)"
        61, 63, 65, 80, 81, 82 -> "Rain (বৃষ্টি)"
        95, 96, 99 -> "Thunderstorm (বজ্রসহ বৃষ্টি)"
        else -> "Mild / Cloudy"
    }
}
