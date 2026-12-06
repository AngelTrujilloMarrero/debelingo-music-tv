package com.debelingo.musictv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Descarga el APK de la nueva versión y lanza el instalador de Android.
 *
 * **No es instalación silenciosa**: el sistema pide **confirmación** al usuario.
 * Requiere `android.permission.REQUEST_INSTALL_PACKAGES` y, en Android O+,
 * permitir «instalar apps desconocidas» para esta app; si no, abrimos los
 * ajustes correspondientes. (PerenkeGain en escritorio sí se auto-reemplaza;
 * en Android no es posible sin ser app de sistema.)
 */
object UpdateManager {

    sealed class UpdateResult {
        data object LaunchedInstaller : UpdateResult()
        data object NeedUnknownSourcesPermission : UpdateResult()
        data class Failed(val message: String) : UpdateResult()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun downloadAndInstall(context: Context, asset: UpdateChecker.UpdateAsset): UpdateResult =
        withContext(Dispatchers.IO) {
            // ¿Se permite instalar apps desconocidas?
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                openUnknownSourcesSettings(context)
                return@withContext UpdateResult.NeedUnknownSourcesPermission
            }

            val apkFile = try {
                downloadApk(context, asset.downloadUrl, asset.name.ifBlank { "update.apk" })
            } catch (t: Throwable) {
                return@withContext UpdateResult.Failed(t.message ?: t.javaClass.simpleName)
            }

            try {
                launchInstaller(context, apkFile)
                UpdateResult.LaunchedInstaller
            } catch (t: Throwable) {
                UpdateResult.Failed(t.message ?: t.javaClass.simpleName)
            }
        }

    private fun downloadApk(context: Context, url: String, fileName: String): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeName = fileName.substringAfterLast('/').ifBlank { "update.apk" }
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val target = File(dir, safeName)

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "DeBelingoMusicTv-Updater")
            .header("Accept", "application/octet-stream")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code} descargando APK")
            val body = response.body ?: error("Cuerpo vacío")
            target.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
        if (!target.exists() || target.length() == 0L) error("APK descargado vacío")
        return target
    }

    private fun launchInstaller(context: Context, apkFile: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            context.packageName + ".fileprovider",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }
}
