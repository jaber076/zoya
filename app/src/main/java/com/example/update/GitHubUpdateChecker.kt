package com.example.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import com.example.BuildConfig
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GitHubReleaseInfo(
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val publishedDate: String?,
    val isUpdateAvailable: Boolean,
    val isMandatory: Boolean = false,
    val apkSizeBytes: Long? = null,
    val source: String = "GitHub"
)

sealed class UpdateCheckResult {
    data object Idle : UpdateCheckResult()
    data object Loading : UpdateCheckResult()
    data class Success(val release: GitHubReleaseInfo) : UpdateCheckResult()
    data class NoReleases(val repoUrl: String) : UpdateCheckResult()
    data class Error(val message: String, val repoUrl: String) : UpdateCheckResult()
}

private data class AtomEntryInfo(
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedDate: String?
)

object GitHubUpdateChecker {
    private const val REPO_OWNER = "jaber076"
    private const val REPO_NAME = "zoya"
    private const val GITHUB_BASE = "https://github.com"
    const val REPO_RELEASES_URL = "$GITHUB_BASE/$REPO_OWNER/$REPO_NAME/releases"
    private const val WEB_LATEST_RELEASE_URL = "$REPO_RELEASES_URL/latest"
    private const val RELEASES_ATOM_URL = "$REPO_RELEASES_URL.atom"
    private const val TAGS_ATOM_URL = "$GITHUB_BASE/$REPO_OWNER/$REPO_NAME/tags.atom"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val TAGS_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/tags?per_page=1"
    private val USER_AGENT = "Zoya-Assistant-Android/${BuildConfig.VERSION_NAME}"

    fun isSafeHttpsUrl(rawUrl: String?): Boolean {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isBlank() || !candidate.startsWith("https://", ignoreCase = true)) {
            return false
        }
        return try {
            val uri = URI(candidate)
            if (!"https".equals(uri.scheme, ignoreCase = true)) return false
            val host = uri.host?.lowercase()?.trim().orEmpty()
            if (host.isBlank()) return false
            if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) {
                return false
            }
            if (host == "127.0.0.1" || host == "0.0.0.0" || host == "::1" || host == "[::1]" || host == "169.254.169.254") {
                return false
            }
            if (isPrivateOrLoopbackLiteral(host)) {
                return false
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isPrivateOrLoopbackLiteral(host: String): Boolean {
        val bare = host.removePrefix("[").removeSuffix("]")
        val looksNumericIpv4 = bare.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$"""))
        val looksIpv6 = bare.contains(":")
        if (!looksNumericIpv4 && !looksIpv6) return false
        return try {
            val addr = InetAddress.getByName(bare)
            addr.isAnyLocalAddress ||
                addr.isLoopbackAddress ||
                addr.isLinkLocalAddress ||
                addr.isSiteLocalAddress ||
                addr.isMulticastAddress
        } catch (_: Exception) {
            true
        }
    }

    @Volatile
    private var apiRateLimitedUntilMs: Long = 0L

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis()
            if (now < apiRateLimitedUntilMs) {
                return@withContext checkWebFallback(currentVersion)
            }

            val request = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", USER_AGENT)
                .header("Cache-Control", "no-cache")
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> {
                        parseApiReleaseResponse(body, currentVersion)
                    }

                    response.code == 403 || response.code == 429 -> {
                        recordRateLimit(response.header("X-RateLimit-Reset"))
                        checkWebFallback(currentVersion)
                    }

                    response.code == 404 -> {
                        val webResult = checkWebFallback(currentVersion)
                        if (webResult is UpdateCheckResult.Success) {
                            webResult
                        } else {
                            checkTagsApiFallback(currentVersion)
                        }
                    }

                    else -> {
                        val webResult = checkWebFallback(currentVersion)
                        if (webResult is UpdateCheckResult.Success || webResult is UpdateCheckResult.NoReleases) {
                            webResult
                        } else {
                            UpdateCheckResult.Error(
                                message = "Update check fail ho gaya (HTTP ${response.code}).",
                                repoUrl = REPO_RELEASES_URL
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(
                message = "Update server se connect nahi ho paya: ${e.message ?: "Network error"}",
                repoUrl = REPO_RELEASES_URL
            )
        }
    }

    suspend fun findApkDownloadUrlForTag(versionOrTag: String): String? = withContext(Dispatchers.IO) {
        val raw = versionOrTag.trim()
        if (raw.isBlank()) return@withContext null
        val normalizedTag = if (raw.startsWith("v", ignoreCase = true)) raw else "v$raw"
        val candidates = listOf(normalizedTag, raw).distinct()

        for (candidate in candidates) {
            val encodedTag = encodeUrlComponent(candidate)
            try {
                val apiReq = Request.Builder()
                    .url("https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/tags/$encodedTag")
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", USER_AGENT)
                    .build()
                client.newCall(apiReq).execute().use { response ->
                    if (response.isSuccessful) {
                        val obj = json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apkAsset = obj["assets"]?.jsonArray
                            ?.mapNotNull { it.jsonObject }
                            ?.firstOrNull { asset ->
                                asset["name"]?.jsonPrimitive?.content?.endsWith(".apk", ignoreCase = true) == true
                            }
                            ?.get("browser_download_url")
                            ?.jsonPrimitive
                            ?.content
                        if (!apkAsset.isNullOrBlank()) return@withContext apkAsset
                    }
                }
            } catch (_: Exception) {
                // Fall back to expanded_assets HTML below
            }

            val fromExpanded = fetchApkFromExpandedAssets(encodedTag)
            if (!fromExpanded.isNullOrBlank()) return@withContext fromExpanded
        }
        null
    }

    private fun recordRateLimit(resetHeaderSeconds: String?) {
        val now = System.currentTimeMillis()
        val resetMs = resetHeaderSeconds?.toLongOrNull()?.times(1000L)
        apiRateLimitedUntilMs = if (resetMs != null && resetMs > now) {
            minOf(resetMs, now + TimeUnit.MINUTES.toMillis(15))
        } else {
            now + TimeUnit.MINUTES.toMillis(5)
        }
    }

    private fun parseApiReleaseResponse(body: String, currentVersion: String): UpdateCheckResult {
        val obj = json.parseToJsonElement(body).jsonObject
        val tag = obj["tag_name"]?.jsonPrimitive?.content.orEmpty().ifBlank { "1.2" }
        val title = obj["name"]?.jsonPrimitive?.content.orEmpty().ifBlank { tag }
        val rawNotes = obj["body"]?.jsonPrimitive?.content.orEmpty()
        val notes = sanitizeReleaseNotes(rawNotes, tag)
        val htmlUrl = obj["html_url"]?.jsonPrimitive?.content.orEmpty().ifBlank { REPO_RELEASES_URL }
        val publishedAt = obj["published_at"]?.jsonPrimitive?.content?.take(10)

        val apkAssetObj = obj["assets"]?.jsonArray
            ?.mapNotNull { it.jsonObject }
            ?.firstOrNull { asset ->
                asset["name"]?.jsonPrimitive?.content?.endsWith(".apk", ignoreCase = true) == true
            }
        val apkAssetUrl = apkAssetObj
            ?.get("browser_download_url")
            ?.jsonPrimitive
            ?.content
            ?.takeIf { isSafeHttpsUrl(it) }
        val apkAssetSize = apkAssetObj
            ?.get("size")
            ?.jsonPrimitive
            ?.content
            ?.toLongOrNull()
            ?.takeIf { it > 0L }

        val updateAvailable = isNewerVersion(remote = tag, current = currentVersion)
        return UpdateCheckResult.Success(
            GitHubReleaseInfo(
                tagName = tag,
                title = title,
                releaseNotes = notes,
                htmlUrl = htmlUrl.takeIf { isSafeHttpsUrl(it) } ?: REPO_RELEASES_URL,
                apkDownloadUrl = apkAssetUrl,
                publishedDate = publishedAt,
                isUpdateAvailable = updateAvailable,
                isMandatory = false,
                apkSizeBytes = apkAssetSize,
                source = "GitHub Release"
            )
        )
    }

    /**
     * Rate-limit-free fallback using GitHub's public web endpoints (releases/latest redirect,
     * releases.atom, expanded_assets, and tags.atom). Avoids the 60 req/hr unauthenticated
     * api.github.com IP quota that triggers HTTP 403 on shared networks.
     */
    private fun checkWebFallback(currentVersion: String): UpdateCheckResult {
        // 1. Try public releases/latest redirect page
        val latestReq = Request.Builder()
            .url(WEB_LATEST_RELEASE_URL)
            .header("Accept", "text/html,application/xhtml+xml")
            .header("User-Agent", USER_AGENT)
            .header("Cache-Control", "no-cache")
            .build()

        var webStatusCode = 0
        try {
            client.newCall(latestReq).execute().use { response ->
                webStatusCode = response.code
                val finalUrl = response.request.url.toString()
                val html = if (response.isSuccessful) response.body?.string().orEmpty() else ""

                if (response.isSuccessful && finalUrl.contains("/releases/tag/")) {
                    val encodedTag = finalUrl
                        .substringAfter("/releases/tag/")
                        .substringBefore("?")
                        .substringBefore("#")
                        .trim()
                    val decodedTag = decodeUrlComponent(encodedTag)
                    if (decodedTag.isNotBlank()) {
                        val atomInfo = fetchLatestAtomEntry(RELEASES_ATOM_URL)
                        val matchingAtom = atomInfo?.takeIf {
                            it.tagName.equals(decodedTag, ignoreCase = true)
                        }
                        val apkUrl = extractApkDownloadUrl(html)
                            ?: fetchApkFromExpandedAssets(encodedTag)
                        val title = matchingAtom?.title?.ifBlank { "Update $decodedTag" }
                            ?: "Update $decodedTag"
                        val notes = matchingAtom?.releaseNotes?.ifBlank { defaultDescription(decodedTag) }
                            ?: defaultDescription(decodedTag)
                        val publishedDate = matchingAtom?.publishedDate
                            ?: extractPublishedDateFromHtml(html)

                        return UpdateCheckResult.Success(
                            GitHubReleaseInfo(
                                tagName = decodedTag,
                                title = title,
                                releaseNotes = notes,
                                htmlUrl = finalUrl,
                                apkDownloadUrl = apkUrl,
                                publishedDate = publishedDate,
                                isUpdateAvailable = isNewerVersion(remote = decodedTag, current = currentVersion)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Continue to Atom feed fallbacks below
        }

        // 2. Try releases.atom (also covers pre-releases)
        val releaseAtom = fetchLatestAtomEntry(RELEASES_ATOM_URL)
        if (releaseAtom != null && releaseAtom.tagName.isNotBlank()) {
            val encodedTag = encodeUrlComponent(releaseAtom.tagName)
            val apkUrl = fetchApkFromExpandedAssets(encodedTag)
            return UpdateCheckResult.Success(
                GitHubReleaseInfo(
                    tagName = releaseAtom.tagName,
                    title = releaseAtom.title.ifBlank { "Update ${releaseAtom.tagName}" },
                    releaseNotes = releaseAtom.releaseNotes.ifBlank { defaultDescription(releaseAtom.tagName) },
                    htmlUrl = releaseAtom.htmlUrl.ifBlank { "$REPO_RELEASES_URL/tag/$encodedTag" },
                    apkDownloadUrl = apkUrl,
                    publishedDate = releaseAtom.publishedDate,
                    isUpdateAvailable = isNewerVersion(remote = releaseAtom.tagName, current = currentVersion)
                )
            )
        }

        // 3. Try tags.atom (if repo has tags without formal releases)
        val tagAtom = fetchLatestAtomEntry(TAGS_ATOM_URL)
        if (tagAtom != null && tagAtom.tagName.isNotBlank()) {
            val encodedTag = encodeUrlComponent(tagAtom.tagName)
            return UpdateCheckResult.Success(
                GitHubReleaseInfo(
                    tagName = tagAtom.tagName,
                    title = "Update ${tagAtom.tagName}",
                    releaseNotes = defaultDescription(tagAtom.tagName),
                    htmlUrl = tagAtom.htmlUrl.ifBlank { "$REPO_RELEASES_URL/tag/$encodedTag" },
                    apkDownloadUrl = null,
                    publishedDate = tagAtom.publishedDate,
                    isUpdateAvailable = isNewerVersion(remote = tagAtom.tagName, current = currentVersion)
                )
            )
        }

        return if (webStatusCode == 200 || webStatusCode == 404) {
            UpdateCheckResult.NoReleases(REPO_RELEASES_URL)
        } else {
            UpdateCheckResult.Error(
                message = "Update check abhi complete nahi ho paya. Thodi der baad try karo.",
                repoUrl = REPO_RELEASES_URL
            )
        }
    }

    private fun fetchApkFromExpandedAssets(encodedTag: String): String? {
        val url = "$REPO_RELEASES_URL/expanded_assets/$encodedTag"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "text/html")
            .header("User-Agent", USER_AGENT)
            .build()
        return try {
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return null
                extractApkDownloadUrl(response.body?.string().orEmpty())
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractApkDownloadUrl(html: String): String? {
        if (html.isBlank()) return null
        val match = APK_HREF_REGEX.find(html) ?: return null
        val path = match.groupValues.getOrNull(1).orEmpty().trim()
        if (path.isBlank()) return null
        return if (path.startsWith("http", ignoreCase = true)) {
            path
        } else {
            "$GITHUB_BASE$path"
        }
    }

    private fun extractPublishedDateFromHtml(html: String): String? {
        val match = RELATIVE_TIME_REGEX.find(html) ?: return null
        return match.groupValues.getOrNull(1)?.take(10)?.ifBlank { null }
    }

    private fun fetchLatestAtomEntry(feedUrl: String): AtomEntryInfo? {
        val req = Request.Builder()
            .url(feedUrl)
            .header("Accept", "application/atom+xml,application/xml,text/xml")
            .header("User-Agent", USER_AGENT)
            .header("Cache-Control", "no-cache")
            .build()
        return try {
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return null
                parseLatestAtomEntry(response.body?.string().orEmpty())
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseLatestAtomEntry(xml: String): AtomEntryInfo? {
        val entryMatch = ENTRY_REGEX.find(xml) ?: return null
        val entry = entryMatch.groupValues[1]

        val linkHref = LINK_HREF_REGEX.find(entry)?.groupValues?.getOrNull(1).orEmpty().trim()
        val rawTitle = unescapeXmlEntities(TITLE_REGEX.find(entry)?.groupValues?.getOrNull(1).orEmpty()).trim()
        val updated = UPDATED_REGEX.find(entry)?.groupValues?.getOrNull(1)?.trim()?.take(10)
        val rawContent = CONTENT_REGEX.find(entry)?.groupValues?.getOrNull(1).orEmpty()

        val tagFromLink = if (linkHref.contains("/releases/tag/")) {
            decodeUrlComponent(
                linkHref.substringAfter("/releases/tag/")
                    .substringBefore("?")
                    .substringBefore("#")
                    .trim()
            )
        } else {
            ""
        }

        val tagFromId = ID_REGEX.find(entry)?.groupValues?.getOrNull(1)
            ?.substringAfterLast("/")
            ?.trim()
            .orEmpty()

        val tagName = tagFromLink.ifBlank { tagFromId }.ifBlank { rawTitle }
        if (tagName.isBlank()) return null

        val plainNotes = htmlToPlainText(unescapeXmlEntities(rawContent))
        val cleanedNotes = sanitizeReleaseNotes(plainNotes, tagName)

        return AtomEntryInfo(
            tagName = tagName,
            title = rawTitle.ifBlank { "Update $tagName" },
            releaseNotes = cleanedNotes,
            htmlUrl = linkHref.ifBlank { "$REPO_RELEASES_URL/tag/${encodeUrlComponent(tagName)}" },
            publishedDate = updated
        )
    }

    private fun checkTagsApiFallback(currentVersion: String): UpdateCheckResult {
        val tagsReq = Request.Builder()
            .url(TAGS_API)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(tagsReq).execute().use { response ->
            if (!response.isSuccessful) {
                return if (response.code == 404) {
                    UpdateCheckResult.NoReleases(REPO_RELEASES_URL)
                } else if (response.code == 403 || response.code == 429) {
                    recordRateLimit(response.header("X-RateLimit-Reset"))
                    UpdateCheckResult.NoReleases(REPO_RELEASES_URL)
                } else {
                    UpdateCheckResult.Error(
                        message = "Update check fail ho gaya (HTTP ${response.code}).",
                        repoUrl = REPO_RELEASES_URL
                    )
                }
            }
            val body = response.body?.string().orEmpty()
            val tags = json.parseToJsonElement(body).jsonArray
            if (tags.isEmpty()) {
                return UpdateCheckResult.NoReleases(REPO_RELEASES_URL)
            }
            val firstTag = tags.first().jsonObject["name"]?.jsonPrimitive?.content.orEmpty()
            if (firstTag.isBlank()) {
                return UpdateCheckResult.NoReleases(REPO_RELEASES_URL)
            }
            val updateAvailable = isNewerVersion(remote = firstTag, current = currentVersion)
            return UpdateCheckResult.Success(
                GitHubReleaseInfo(
                    tagName = firstTag,
                    title = "Update $firstTag",
                    releaseNotes = defaultDescription(firstTag),
                    htmlUrl = "$REPO_RELEASES_URL/tag/${encodeUrlComponent(firstTag)}",
                    apkDownloadUrl = null,
                    publishedDate = null,
                    isUpdateAvailable = updateAvailable
                )
            )
        }
    }

    private fun unescapeXmlEntities(input: String): String {
        if (input.isBlank()) return ""
        return input
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }

    private fun htmlToPlainText(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</(p|div|li|h[1-6])>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<li[^>]*>", RegexOption.IGNORE_CASE), "• ")
            .replace(Regex("<[^>]+>"), "")
            .trim()
    }

    private fun decodeUrlComponent(value: String): String {
        return try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }
    }

    private fun encodeUrlComponent(value: String): String {
        return try {
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        } catch (_: Exception) {
            value
        }
    }

    private fun sanitizeReleaseNotes(rawBody: String, versionTag: String): String {
        val urlRegex = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
        val cleanedLines = rawBody
            .lines()
            .map { it.trim() }
            .filterNot { line ->
                line.isBlank() ||
                    line.contains("github.com", ignoreCase = true) ||
                    line.contains(REPO_OWNER, ignoreCase = true) ||
                    line.contains("$REPO_OWNER/$REPO_NAME", ignoreCase = true) ||
                    line.contains("full changelog", ignoreCase = true) ||
                    line.contains("what's changed", ignoreCase = true)
            }
            .map { line ->
                line.replace(urlRegex, "")
                    .replace("**", "")
                    .replace("__", "")
                    .replace("## ", "")
                    .replace("### ", "")
                    .trim()
            }
            .filter { it.isNotBlank() }

        return if (cleanedLines.isEmpty()) {
            defaultDescription(versionTag)
        } else {
            cleanedLines.joinToString("\n")
        }
    }

    private fun defaultDescription(versionTag: String): String {
        return "Zoya $versionTag aa gaya hai! Faster voice reply, smooth 120 FPS orb, aur behtar experience ke saath update karo."
    }

    internal fun isNewerVersion(remote: String, current: String): Boolean {
        val remoteParts = normalizeVersion(remote)
        val currentParts = normalizeVersion(current)
        if (remoteParts.isEmpty()) return false

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun normalizeVersion(version: String): List<Int> {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
        val numericPrefix = cleaned.substringBefore("-").substringBefore("+")
        return numericPrefix.split(".")
            .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
    }

    private val ENTRY_REGEX = Regex("<entry>(.*?)</entry>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TITLE_REGEX = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val UPDATED_REGEX = Regex("<updated[^>]*>(.*?)</updated>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val ID_REGEX = Regex("<id[^>]*>(.*?)</id>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val CONTENT_REGEX = Regex("<content[^>]*>(.*?)</content>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val LINK_HREF_REGEX = Regex("""<link[^>]*href\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val APK_HREF_REGEX = Regex("""href\s*=\s*"(/[^"]+/releases/download/[^"]+\.apk)"""", RegexOption.IGNORE_CASE)
    private val RELATIVE_TIME_REGEX = Regex("""datetime\s*=\s*"(\d{4}-\d{2}-\d{2}[^"]*)"""", RegexOption.IGNORE_CASE)
}
