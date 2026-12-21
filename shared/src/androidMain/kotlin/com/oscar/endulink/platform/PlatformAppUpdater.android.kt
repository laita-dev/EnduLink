package com.oscar.endulink.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.core.content.FileProvider
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager as PlayAppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallException
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

object AndroidAppContext {
    var appContext: Context? = null
    private var hostActivityRef: WeakReference<ComponentActivity>? = null
    private var updateLauncher: ActivityResultLauncher<IntentSenderRequest>? = null
    private var wifiAddNetworkLauncher: ActivityResultLauncher<Intent>? = null
    @Volatile
    private var pendingWifiAddCallback: ((Int, Intent?) -> Unit)? = null

    fun attachActivity(
        activity: ComponentActivity,
        launcher: ActivityResultLauncher<IntentSenderRequest>,
        wifiLauncher: ActivityResultLauncher<Intent>? = null
    ) {
        appContext = activity.applicationContext
        hostActivityRef = WeakReference(activity)
        updateLauncher = launcher
        wifiAddNetworkLauncher = wifiLauncher
    }

    fun detachActivity(activity: ComponentActivity) {
        if (hostActivityRef?.get() === activity) {
            hostActivityRef = null
            updateLauncher = null
            wifiAddNetworkLauncher = null
        }
    }

    fun dispatchWifiAddNetworkResult(resultCode: Int, data: Intent?) {
        val cb = pendingWifiAddCallback
        pendingWifiAddCallback = null
        cb?.invoke(resultCode, data)
    }

    internal fun launchWifiAddNetworks(
        intent: Intent,
        onResult: (resultCode: Int, data: Intent?) -> Unit
    ): Boolean {
        val launcher = wifiAddNetworkLauncher ?: return false
        if (hostActivityRef?.get() == null) return false
        pendingWifiAddCallback = onResult
        return try {
            launcher.launch(intent)
            true
        } catch (_: Exception) {
            pendingWifiAddCallback = null
            false
        }
    }

    internal fun currentActivity(): ComponentActivity? = hostActivityRef?.get()
    internal fun currentUpdateLauncher(): ActivityResultLauncher<IntentSenderRequest>? = updateLauncher
}

actual object PlatformAppUpdater {

    @Volatile
    private var playUpdateManager: PlayAppUpdateManager? = null

    @Volatile
    private var cachedPlayUpdateInfo: AppUpdateInfo? = null

    private var flexibleInstallListener: InstallStateUpdatedListener? = null

    private fun getOrCreatePlayManager(ctx: Context): PlayAppUpdateManager {
        return playUpdateManager ?: AppUpdateManagerFactory.create(ctx.applicationContext).also {
            playUpdateManager = it
        }
    }

    actual fun getAppVersionName(): String {
        val ctx = AndroidAppContext.appContext ?: return "0.1.0"
        return try {
            val pInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            pInfo.versionName ?: "0.1.0"
        } catch (_: Exception) {
            "0.1.0"
        }
    }

    actual fun getAppPackageId(): String {
        return AndroidAppContext.appContext?.packageName ?: "com.laitadev.endulink"
    }

    actual fun isTestChannel(): Boolean {
        val ctx = AndroidAppContext.appContext
        val pkgIsTest = ctx?.packageName?.endsWith(".test") == true
        return pkgIsTest || getAppVersionName().contains("-")
    }

    actual fun isStoreManagedDistribution(): Boolean {
        // Las versiones de producción siempre se actualizan por Google Play;
        // únicamente el canal -test usa GitHub Releases.
        return !isTestChannel()
    }

    actual fun openExternalUrl(url: String) {
        val ctx = AndroidAppContext.appContext ?: return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (_: Exception) {}
    }

    private fun playStoreWebUrl(packageId: String): String {
        return "https://play.google.com/store/apps/details?id=$packageId"
    }

    actual fun openStoreListing(storeUrl: String?) {
        val ctx = AndroidAppContext.appContext ?: return
        val packageId = getAppPackageId().removeSuffix(".test")
        if (!storeUrl.isNullOrBlank() && !storeUrl.contains("play.google.com/store/apps/details")) {
            openExternalUrl(storeUrl)
            return
        }
        // 1. Abrir directamente en la app oficial de Google Play Store (evita Xiaomi GetApps / navegador)
        val playAppIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageId")).apply {
            setPackage("com.android.vending")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(playAppIntent)
            return
        } catch (_: Exception) {}

        // 2. Fallback genérico market://
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageId")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(marketIntent)
            return
        } catch (_: Exception) {}

        // 3. Fallback web a Google Play Store
        openExternalUrl(storeUrl?.takeIf { it.isNotBlank() } ?: playStoreWebUrl(packageId))
    }

    private fun openPlayStoreListing(ctx: Context, packageId: String) {
        openStoreListing(playStoreWebUrl(packageId))
    }

    private suspend fun fetchPlayUpdateInfo(manager: PlayAppUpdateManager): Result<AppUpdateInfo> =
        suspendCancellableCoroutine { cont ->
            manager.appUpdateInfo
                .addOnSuccessListener { info ->
                    if (cont.isActive) cont.resume(Result.success(info))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(Result.failure(err))
                }
        }

    actual suspend fun checkStoreUpdate(): Result<StoreUpdateCheckResult> {
        val ctx = AndroidAppContext.appContext
            ?: return Result.failure(IllegalStateException("Contexto Android no inicializado"))
        val pkg = getAppPackageId()
        val storeUrl = playStoreWebUrl(pkg)

        val manager = getOrCreatePlayManager(ctx)
        val infoResult = fetchPlayUpdateInfo(manager)

        return infoResult.fold(
            onSuccess = { info ->
                cachedPlayUpdateInfo = info
                if (info.installStatus() == InstallStatus.DOWNLOADED) {
                    runCatching { manager.completeUpdate() }
                }
                val availability = info.updateAvailability()
                val updateAvailable = availability == UpdateAvailability.UPDATE_AVAILABLE ||
                    availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
                val canInApp = updateAvailable && (
                    info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) ||
                        info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
                    )
                val availableVersion = if (updateAvailable) {
                    AppUpdateManager.formatPlayStoreVersionCode(info.availableVersionCode())
                } else {
                    null
                }
                Result.success(
                    StoreUpdateCheckResult(
                        isUpdateAvailable = updateAvailable,
                        availableVersionName = availableVersion,
                        releaseNotes = null,
                        storeUrl = storeUrl,
                        canStartInAppUpdate = canInApp,
                        isPublishedInStore = true
                    )
                )
            },
            onFailure = { err ->
                cachedPlayUpdateInfo = null
                if (err is InstallException) {
                    // Si se instaló fuera de Play Store o la beta aún no responde al API in-app,
                    // comprobamos la última versión estable publicada para poder avisar y llevar a Google Play.
                    val fallbackRelease = AppUpdateManager.checkForUpdate().getOrNull()
                    val hasNewer = fallbackRelease?.isNewer == true
                    Result.success(
                        StoreUpdateCheckResult(
                            isUpdateAvailable = hasNewer,
                            availableVersionName = if (hasNewer) fallbackRelease?.versionName else null,
                            releaseNotes = if (hasNewer) fallbackRelease?.releaseNotes else null,
                            storeUrl = storeUrl,
                            canStartInAppUpdate = false,
                            isPublishedInStore = hasNewer,
                            statusDetail = "Abre Google Play para comprobar o instalar la última versión oficial de EnduLink."
                        )
                    )
                } else {
                    Result.failure(err)
                }
            }
        )
    }

    actual suspend fun startStoreUpdate(storeUrl: String?): Boolean = withContext(Dispatchers.Main) {
        val ctx = AndroidAppContext.appContext ?: return@withContext false
        val pkg = getAppPackageId()
        val manager = getOrCreatePlayManager(ctx)
        val launcher = AndroidAppContext.currentUpdateLauncher()

        val info = cachedPlayUpdateInfo ?: fetchPlayUpdateInfo(manager).getOrNull()?.also {
            cachedPlayUpdateInfo = it
        }

        if (info != null && launcher != null) {
            if (info.installStatus() == InstallStatus.DOWNLOADED) {
                manager.completeUpdate()
                return@withContext true
            }
            val availability = info.updateAvailability()
            val updateAvailable = availability == UpdateAvailability.UPDATE_AVAILABLE ||
                availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
            if (updateAvailable) {
                val chosenType = when {
                    info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
                    info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
                    else -> null
                }
                if (chosenType != null) {
                    if (chosenType == AppUpdateType.FLEXIBLE) {
                        registerFlexibleCompleteListener(manager)
                    }
                    val started = runCatching {
                        manager.startUpdateFlowForResult(
                            info,
                            launcher,
                            AppUpdateOptions.newBuilder(chosenType).build()
                        )
                    }.getOrDefault(false)
                    if (started) return@withContext true
                }
            }
        }

        if (!storeUrl.isNullOrBlank() && !storeUrl.contains("play.google.com/store/apps/details")) {
            openExternalUrl(storeUrl)
        } else {
            openPlayStoreListing(ctx, pkg)
        }
        true
    }

    private fun registerFlexibleCompleteListener(manager: PlayAppUpdateManager) {
        flexibleInstallListener?.let { prev ->
            runCatching { manager.unregisterListener(prev) }
        }
        val listener = InstallStateUpdatedListener { state ->
            if (state.installStatus() == InstallStatus.DOWNLOADED) {
                flexibleInstallListener?.let { current ->
                    runCatching { manager.unregisterListener(current) }
                }
                flexibleInstallListener = null
                runCatching { manager.completeUpdate() }
            }
        }
        flexibleInstallListener = listener
        runCatching { manager.registerListener(listener) }
    }

    fun resumePendingPlayStoreUpdateIfNeeded() {
        if (!isStoreManagedDistribution()) return
        val ctx = AndroidAppContext.appContext ?: return
        val launcher = AndroidAppContext.currentUpdateLauncher() ?: return
        val manager = getOrCreatePlayManager(ctx)
        manager.appUpdateInfo.addOnSuccessListener { info ->
            cachedPlayUpdateInfo = info
            if (info.installStatus() == InstallStatus.DOWNLOADED) {
                runCatching { manager.completeUpdate() }
            } else if (
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS &&
                info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
            ) {
                runCatching {
                    manager.startUpdateFlowForResult(
                        info,
                        launcher,
                        AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build()
                    )
                }
            }
        }
    }

    actual suspend fun downloadAndInstallApk(url: String, onProgress: (Float) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val ctx = AndroidAppContext.appContext ?: return@withContext false
        if (isStoreManagedDistribution()) {
            return@withContext startStoreUpdate()
        }
        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = true
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "EnduLink-App")
            connection.setRequestProperty("Cache-Control", "no-cache")
            connection.setRequestProperty("Pragma", "no-cache")
            connection.connect()

            if (connection.responseCode !in 200..299) {
                connection.disconnect()
                return@withContext false
            }

            val totalBytes = connection.contentLengthLong
            val input = connection.inputStream

            val updatesDir = File(ctx.cacheDir, "updates")
            if (!updatesDir.exists()) updatesDir.mkdirs()
            // Limpiar descargas anteriores para evitar residuos
            try {
                updatesDir.listFiles()?.forEach { it.delete() }
            } catch (_: Exception) {}

            // Nombre único para que el instalador de paquetes de Android no reutilice metadatos en caché
            val apkFile = File(updatesDir, "endulink-update-${System.currentTimeMillis()}.apk")
            if (apkFile.exists()) apkFile.delete()

            val output = FileOutputStream(apkFile)
            val buffer = ByteArray(32 * 1024)
            var downloaded = 0L
            var lastReportedPct = -1
            var read: Int

            while (input.read(buffer).also { read = it } != -1) {
                output.write(buffer, 0, read)
                downloaded += read
                if (totalBytes > 0) {
                    val progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                    val pct = (progress * 100).toInt()
                    if (pct != lastReportedPct) {
                        lastReportedPct = pct
                        onProgress(progress)
                    }
                }
            }

            output.flush()
            output.close()
            input.close()
            connection.disconnect()

            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(installIntent)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}

