package app.pinimage.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class Release(val version: String, val url: String, val sha256: String?, val checksumUrl: String?, val size: Long)

private const val MAX_APK_BYTES = 200L * 1024 * 1024
private val json = Json { ignoreUnknownKeys = true }

@Serializable
private data class Listing(@SerialName("tag_name") val tag: String, val assets: List<Asset> = emptyList())

@Serializable
private data class Asset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long = 0,
    val digest: String? = null,
)

/** GitHub's answer about the latest release; null when it is not newer than [installed] or has no APK. */
fun newerRelease(answer: String, installed: String): Release? {
    val listing = json.decodeFromString<Listing>(answer)
    val version = listing.tag.removePrefix("v")
    val apk = listing.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) } ?: return null
    if (!isNewer(version, installed) || apk.size !in 1..MAX_APK_BYTES) return null
    return Release(
        version = version,
        url = apk.url,
        sha256 = apk.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
        checksumUrl = listing.assets.firstOrNull { it.name == "${apk.name}.sha256" }?.url,
        size = apk.size,
    )
}

/** "1.10.0" is newer than "1.9.3". Anything that is not numbers and dots never is. */
fun isNewer(candidate: String, installed: String): Boolean {
    val new = numbers(candidate) ?: return false
    val old = numbers(installed) ?: return false
    return (0 until maxOf(new.size, old.size))
        .map { new.getOrElse(it) { 0 }.compareTo(old.getOrElse(it) { 0 }) }
        .firstOrNull { it != 0 }?.let { it > 0 } ?: false
}

private fun numbers(version: String): List<Int>? =
    version.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }

/** The first word of a `sha256sum` file. */
fun checksumIn(text: String): String? =
    text.trim().substringBefore(' ').lowercase().takeIf { it.matches(Regex("[0-9a-f]{64}")) }
