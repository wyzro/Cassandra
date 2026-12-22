package com.wyzro.cassandra.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class UpdateInfo(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
)

object AppUpdater {
    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/wyzro/Cassandra/releases/latest"

    fun isNewer(latest: String, current: String): Boolean {
        fun parts(version: String): List<Int> = version
            .removePrefix("v")
            .substringBefore("-")
            .split(".")
            .map { it.toIntOrNull() ?: 0 }
        val latestParts = parts(latest)
        val currentParts = parts(current)
        for (index in 0 until maxOf(latestParts.size, currentParts.size)) {
            val latestPart = latestParts.getOrElse(index) { 0 }
            val currentPart = currentParts.getOrElse(index) { 0 }
            if (latestPart != currentPart) return latestPart > currentPart
        }
        return false
    }

    fun checkForUpdate(currentVersion: String): UpdateInfo? {
        val connection = URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "Cassandra")
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        val root = Json.parseToJsonElement(body).jsonObject
        val tag = root["tag_name"]?.jsonPrimitive?.content.orEmpty()
        if (!isNewer(tag, currentVersion)) return null
        val assets = root["assets"]?.jsonArray.orEmpty().map { it.jsonObject }
        val apkAssets = assets.filter {
            it["name"]?.jsonPrimitive?.content.orEmpty().endsWith(".apk")
        }
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val releaseAssets = apkAssets.filter {
            !it["name"]?.jsonPrimitive?.content.orEmpty().contains("debug", ignoreCase = true)
        }
        val candidates = releaseAssets.ifEmpty { apkAssets }
        val asset = candidates.firstOrNull {
            it["name"]?.jsonPrimitive?.content.orEmpty().contains(abi)
        } ?: candidates.firstOrNull() ?: return null
        return UpdateInfo(
            version = tag.removePrefix("v"),
            notes = root["body"]?.jsonPrimitive?.content.orEmpty(),
            apkUrl = asset["browser_download_url"]?.jsonPrimitive?.content.orEmpty(),
            apkName = asset["name"]?.jsonPrimitive?.content ?: "cassandra-update.apk",
        )
    }

    fun downloadApk(
        context: Context,
        update: UpdateInfo,
        onProgress: (Float) -> Unit,
    ): File {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(directory, update.apkName)
        val connection = URL(update.apkUrl).openConnection() as HttpURLConnection
        connection.setRequestProperty("User-Agent", "Cassandra")
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        val total = connection.contentLengthLong
        connection.inputStream.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var downloaded = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    if (total > 0) onProgress(downloaded.toFloat() / total)
                }
            }
        }
        onProgress(1f)
        return target
    }

    fun canInstall(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
    }

    fun installPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )
    }

    fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
