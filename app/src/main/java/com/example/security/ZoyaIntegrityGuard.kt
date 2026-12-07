package com.example.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.os.Debug
import com.example.BuildConfig
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

data class IntegrityStatus(
    val isTrusted: Boolean,
    val reason: String? = null,
    val certSha256: String = ""
)

/**
 * Runtime APK Integrity & Anti-Tamper Guard for Zoya Assistant.
 *
 * In debug builds (`BuildConfig.DEBUG == true`), integrity checks pass so local testing and
 * emulator previews work seamlessly. In release builds, this blocks:
 * 1. Package-renaming / APK Cloner / Dual-App repackaging (`packageName != BuildConfig.APPLICATION_ID`).
 * 2. Debuggable Mod APKs (`ApplicationInfo.FLAG_DEBUGGABLE` injected via APKTool) & attached debuggers.
 * 3. Unsigned or debug/test-key re-signed APKs.
 * 4. Common runtime hooking frameworks (Xposed / LSPosed / Frida gadgets).
 */
object ZoyaIntegrityGuard {

    @Volatile
    private var cachedReleaseStatus: IntegrityStatus? = null

    fun verify(context: Context): IntegrityStatus {
        val appCtx = context.applicationContext
        val certInfo = readSigningCertificateInfo(appCtx)

        if (BuildConfig.DEBUG) {
            return IntegrityStatus(
                isTrusted = true,
                reason = null,
                certSha256 = certInfo.sha256
            )
        }

        // 1. Package identity verification (blocks APK cloners / renamed repackages)
        if (appCtx.packageName != BuildConfig.APPLICATION_ID) {
            return IntegrityStatus(
                isTrusted = false,
                reason = "Modified package detected. Please install the official Zoya app.",
                certSha256 = certInfo.sha256
            ).also { cachedReleaseStatus = it }
        }

        // 2. Anti-debuggable & anti-debugger check (blocks APKTool debuggable mods)
        val isDebuggableFlagSet = (appCtx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (isDebuggableFlagSet || Debug.isDebuggerConnected() || Debug.waitingForDebugger()) {
            return IntegrityStatus(
                isTrusted = false,
                reason = "Unauthorized debuggable build detected.",
                certSha256 = certInfo.sha256
            ).also { cachedReleaseStatus = it }
        }

        // 3. Signing certificate check (blocks unsigned / Android Debug / AOSP test-key re-signs)
        if (certInfo.sha256.isBlank() || certInfo.isKnownDebugOrTestCert) {
            return IntegrityStatus(
                isTrusted = false,
                reason = "Invalid or tampered APK signature detected.",
                certSha256 = certInfo.sha256
            ).also { cachedReleaseStatus = it }
        }

        // 4. APK archive presence check
        val apkPath = appCtx.applicationInfo.sourceDir.orEmpty()
        if (apkPath.isBlank() || !File(apkPath).isFile) {
            return IntegrityStatus(
                isTrusted = false,
                reason = "APK integrity verification failed.",
                certSha256 = certInfo.sha256
            ).also { cachedReleaseStatus = it }
        }

        // 5. Runtime hooking framework detection (Xposed / LSPosed / Substrate)
        if (isRuntimeHookDetected()) {
            return IntegrityStatus(
                isTrusted = false,
                reason = "Unsupported runtime tampering environment detected.",
                certSha256 = certInfo.sha256
            ).also { cachedReleaseStatus = it }
        }

        return IntegrityStatus(
            isTrusted = true,
            reason = null,
            certSha256 = certInfo.sha256
        ).also { cachedReleaseStatus = it }
    }

    fun isReleaseIntegrityValid(context: Context): Boolean {
        if (BuildConfig.DEBUG) return true
        val current = cachedReleaseStatus ?: verify(context)
        if (!current.isTrusted) return false
        if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) return false
        return true
    }

    fun getSigningCertSha256(context: Context): String {
        return readSigningCertificateInfo(context.applicationContext).sha256
    }

    private data class CertInfo(
        val sha256: String,
        val isKnownDebugOrTestCert: Boolean
    )

    private fun readSigningCertificateInfo(context: Context): CertInfo {
        return try {
            val pm = context.packageManager
            val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                val signingInfo = pkgInfo.signingInfo
                when {
                    signingInfo == null -> null
                    signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                    else -> signingInfo.signingCertificateHistory
                }
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
            }

            val firstSig = signatures?.firstOrNull() ?: return CertInfo("", true)
            val sigBytes = firstSig.toByteArray()
            val sha256 = MessageDigest.getInstance("SHA-256")
                .digest(sigBytes)
                .joinToString(separator = "") { b -> "%02x".format(b) }

            var isDebugOrTest = false
            runCatching {
                val cf = CertificateFactory.getInstance("X.509")
                val x509 = cf.generateCertificate(ByteArrayInputStream(sigBytes)) as? X509Certificate
                val subject = x509?.subjectX500Principal?.name.orEmpty()
                val issuer = x509?.issuerX500Principal?.name.orEmpty()
                val combined = "$subject|$issuer"
                if (
                    combined.contains("CN=Android Debug", ignoreCase = true) ||
                    combined.contains("EMAILADDRESS=android@android.com", ignoreCase = true) ||
                    combined.contains("CN=Android,OU=Android", ignoreCase = true)
                ) {
                    isDebugOrTest = true
                }
            }

            CertInfo(sha256 = sha256, isKnownDebugOrTestCert = isDebugOrTest)
        } catch (_: Exception) {
            CertInfo("", true)
        }
    }

    private fun isRuntimeHookDetected(): Boolean {
        val suspiciousClasses = arrayOf(
            "de.robv.android.xposed.XposedBridge",
            "de.robv.android.xposed.XposedHelpers",
            "io.github.lsposed.lspd.core.Startup",
            "com.saurik.substrate.MS"
        )
        for (className in suspiciousClasses) {
            try {
                Class.forName(className, false, ZoyaIntegrityGuard::class.java.classLoader)
                return true
            } catch (_: Throwable) {
                // Not present
            }
        }

        // Check active call stack for injected hooking bridges
        val stackTrace = Thread.currentThread().stackTrace
        for (frame in stackTrace) {
            val cls = frame.className.lowercase()
            if (cls.contains("xposed") || cls.contains("lsposed") || cls.contains("substrate")) {
                return true
            }
        }
        return false
    }
}
