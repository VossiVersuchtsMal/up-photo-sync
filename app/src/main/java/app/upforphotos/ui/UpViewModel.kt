package app.upforphotos.ui

import android.app.ActivityManager
import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.upforphotos.app
import app.upforphotos.data.AppSettings
import app.upforphotos.media.MediaAccess
import app.upforphotos.media.PhoneMedia
import app.upforphotos.net.Certificates
import app.upforphotos.net.ErrorKind
import app.upforphotos.net.RemoteException
import app.upforphotos.net.RemotePaths
import app.upforphotos.net.ServerCertificate
import app.upforphotos.net.ServerState
import app.upforphotos.net.WebDavClient
import app.upforphotos.net.address
import app.upforphotos.net.checkServer
import app.upforphotos.sync.FolderSync
import app.upforphotos.sync.Notifications
import app.upforphotos.sync.Progress
import app.upforphotos.sync.Scheduler
import app.upforphotos.sync.folderOverview
import app.upforphotos.sync.uploadProgress
import app.upforphotos.update.UpdateState
import app.upforphotos.update.WhatsNew
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FolderInfo(val path: String, val count: Int, val videos: Int = 0)

data class Overview(
    val pending: Int = 0,
    /** Files in the chosen folders that are left out because only new ones are uploaded. */
    val older: Int = 0,
    val failed: Int = 0,
    val failedWith: ErrorKind? = null,
    val folders: List<FolderInfo> = emptyList(),
    /** The folders that are synchronised, with their result. */
    val synced: List<FolderSync> = emptyList(),
    /** The network allows uploads right now, so a waiting upload has another reason. */
    val networkOk: Boolean = true,
)

sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data object Ok : TestState
    /** Android does not trust this certificate; the user decides. */
    data class Asking(val certificate: ServerCertificate) : TestState
    data class Failed(val kind: ErrorKind, val detail: String) : TestState
}

/** The folder choice on the server; [folders] is null while loading. */
data class Browser(val path: List<String>, val folders: List<String>? = null, val error: ErrorKind? = null)

/** An upload is planned; ASKED = the user has pressed the button. */
enum class Waiting { NO, AUTOMATIC, ASKED }

data class UiState(
    val settings: AppSettings = AppSettings(),
    val access: MediaAccess = MediaAccess.FULL,
    val overview: Overview? = null,
    val progress: Progress? = null,
    val waiting: Waiting = Waiting.NO,
    val test: TestState = TestState.Idle,
    val browser: Browser? = null,
    val update: UpdateState = UpdateState(),
    /** Null until the first check. */
    val server: ServerState? = null,
    val onWifi: Boolean = true,
    /** Android forbids this app to work in the background. */
    val restricted: Boolean = false,
)

interface UpActions {
    fun change(update: (AppSettings) -> AppSettings) = Unit
    /** @param start the user has confirmed new content, so the upload begins even if automatic uploads are off */
    fun saveSelection(selection: Selection, start: Boolean) = Unit
    fun uploadNow() = Unit
    fun stop() = Unit
    fun testConnection(server: String, username: String, password: String) = Unit
    fun answerCertificate(trust: Boolean) = Unit
    fun checkServer() = Unit
    fun browse(path: List<String>) = Unit
    fun closeBrowser() = Unit
    fun useFolder(path: List<String>, newFolder: String) = Unit
    fun forgetUploads() = Unit
    fun setUpdateCheck(on: Boolean) = Unit
    fun setLook(brightness: Brightness, profile: ColorProfile) = Unit
    fun checkForUpdate() = Unit
    fun dismissUpdate(version: String) = Unit
    fun openBatterySettings() = Unit
    fun requestAccess() = Unit
    fun openAppSettings() = Unit
}

class UpViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val access = MutableStateFlow(PhoneMedia.access(app))
    private val overview = MutableStateFlow<Overview?>(null)
    private val test = MutableStateFlow<TestState>(TestState.Idle)
    private val browser = MutableStateFlow<Browser?>(null)
    private val server = MutableStateFlow<ServerState?>(null)
    private val onWifi = MutableStateFlow(true)
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private var watching: Job? = null
    private var browsing: Job? = null
    private val restricted = MutableStateFlow(false)
    private val refresh = MutableStateFlow(0)

    private val waiting = WorkManager.getInstance(app).let { work ->
        combine(
            work.getWorkInfosForUniqueWorkFlow(Scheduler.MANUAL),
            work.getWorkInfosForUniqueWorkFlow(Scheduler.AUTO),
        ) { manual, auto ->
            fun List<WorkInfo>.wait() = any { it.state == WorkInfo.State.ENQUEUED }
            when {
                manual.wait() -> Waiting.ASKED
                auto.wait() -> Waiting.AUTOMATIC
                else -> Waiting.NO
            }
        }
    }

    val state = combine(
        combine(app.settings.flow, access, overview, ::Triple), uploadProgress, waiting,
        combine(test, browser, server, onWifi, ::Connection), combine(app.updates.state, restricted, ::Pair),
    ) { (settings, access, overview), progress, waiting, (test, browser, server, onWifi), (update, restricted) ->
        UiState(settings, access, overview, progress, waiting, test, browser, update, server, onWifi, restricted)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, UiState(app.settings.current, access.value))

    init {
        viewModelScope.launch {
            combine(app.settings.flow, app.db.version, access, refresh) { settings, _, _, _ -> settings }
                .conflate().collect { settings ->
                    overview.value = withContext(Dispatchers.IO) { load(settings) }
                    delay(1500) // the library can be large: do not recount after every single file
                }
        }
    }

    private fun load(settings: AppSettings): Overview {
        if (access.value == MediaAccess.NONE) return Overview()
        val items = app.media.scan()
        val known = app.db.all()
        val synced = folderOverview(items, known, settings.options())
        val network = connectivity.run { getNetworkCapabilities(activeNetwork) }
        return Overview(
            pending = synced.sumOf { it.open },
            older = synced.sumOf { it.older },
            synced = synced,
            networkOk = network != null &&
                (!settings.wifiOnly || network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)),
            failed = synced.sumOf { it.failed },
            failedWith = synced.firstNotNullOfOrNull { it.error },
            folders = items.groupBy { it.folder }.map { (path, files) -> FolderInfo(path, files.size, files.count { it.isVideo }) }
                .sortedByDescending { it.count },
        )
    }

    fun onStart() {
        access.value = PhoneMedia.access(app)
        restricted.value = app.getSystemService(ActivityManager::class.java).isBackgroundRestricted
        viewModelScope.launch { app.updates.checkIfDue() }
        refresh.value++
        Scheduler.ensure(app, app.settings.current)
        runCatching { connectivity.registerDefaultNetworkCallback(networkChanges) }
        checkServer()
    }

    fun onStop() {
        watching?.cancel()
        runCatching { connectivity.unregisterNetworkCallback(networkChanges) }
    }

    private val networkChanges = object : ConnectivityManager.NetworkCallback() {
        private var wifi: Boolean? = null

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = changed(capabilities.isWifi())
        override fun onLost(network: Network) = changed(false)

        // Android reports every change of the signal strength; only a different network matters.
        private fun changed(now: Boolean) {
            if (wifi == now) return
            wifi = now
            viewModelScope.launch {
                refresh.value++
                checkServer()
            }
        }
    }

    private fun NetworkCapabilities.isWifi() =
        hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

    /** Looks for the server now and then every 30 seconds while the app is visible. */
    fun checkServer() {
        onWifi.value = connectivity.run { getNetworkCapabilities(activeNetwork) }?.isWifi() == true
        watching?.cancel()
        if (server.value != ServerState.REACHABLE) server.value = ServerState.CHECKING
        watching = viewModelScope.launch {
            while (true) {
                val settings = app.settings.current
                val url = RemotePaths.parseServer(settings.server)
                server.value = when {
                    !settings.connected || url == null -> null
                    // A busy server may answer late, but the upload shows that it is there.
                    uploadProgress.value != null -> ServerState.REACHABLE
                    else -> checkServer(url, Certificates.client(url, settings.certificate))
                }
                delay(30_000)
            }
        }
    }

    fun change(update: (AppSettings) -> AppSettings) {
        app.settings.update(update)
        Scheduler.apply(app, app.settings.current)
    }

    fun setLook(brightness: Brightness, profile: ColorProfile) =
        app.settings.update { it.copy(brightness = brightness, profile = profile) }

    fun saveSelection(selection: Selection, start: Boolean) {
        val running = uploadProgress.value != null
        change(selection::applyTo)
        if (start) app.db.forgetFailures()
        // A running upload still uses the old selection: begin again with the new one.
        if (start || running) Scheduler.uploadNow(app, app.settings.current, ExistingWorkPolicy.REPLACE)
    }

    fun uploadNow() {
        app.db.forgetFailures()
        Scheduler.uploadNow(app, app.settings.current)
    }

    private val whatsNew = WhatsNew(app)
    val showWhatsNew = MutableStateFlow(whatsNew.isDue())

    fun closeWhatsNew() {
        whatsNew.markSeen()
        showWhatsNew.value = false
    }

    fun setUpdateCheck(on: Boolean) = app.updates.setEnabled(on)
    fun dismissUpdate(version: String) = app.updates.dismiss(version)
    fun checkForUpdate() {
        viewModelScope.launch { app.updates.checkNow() }
    }

    fun stop() {
        app.settings.update { it.copy(due = false) }
        Scheduler.stop(app, app.settings.current)
    }

    fun browse(path: List<String>) {
        browsing?.cancel()
        browser.value = Browser(path)
        browsing = viewModelScope.launch {
            browser.value = try {
                val client = withContext(Dispatchers.IO) { app.settings.client() } ?: throw RemoteException(ErrorKind.AUTH)
                Browser(path, client.listFolders(path))
            } catch (e: RemoteException) {
                Browser(path, emptyList(), e.kind)
            }
        }
    }

    fun closeBrowser() {
        browsing?.cancel()
        browser.value = null
    }

    fun useFolder(path: List<String>, newFolder: String) {
        val target = path + RemotePaths.folder(newFolder)
        browsing?.cancel()
        browser.value = Browser(path)
        browsing = viewModelScope.launch {
            try {
                val client = withContext(Dispatchers.IO) { app.settings.client() } ?: throw RemoteException(ErrorKind.AUTH)
                client.ensureFolder(target)
                change { it.copy(target = target.joinToString("/"), targetChosen = true) }
                browser.value = null
            } catch (e: RemoteException) {
                browser.value = Browser(path, emptyList(), e.kind)
            }
        }
    }

    fun forgetUploads() {
        stop()
        app.db.clear()
    }

    /** Confirmed since the app was opened; saved as soon as the sign-in works. */
    private var confirmed: ServerCertificate? = null
    private var testAgain: () -> Unit = {}

    fun answerCertificate(trust: Boolean) {
        val asked = (test.value as? TestState.Asking)?.certificate ?: return
        if (trust) {
            confirmed = asked
            testAgain()
        } else {
            test.value = TestState.Failed(ErrorKind.CERTIFICATE, "")
        }
    }

    fun testConnection(server: String, username: String, password: String) {
        if (test.value == TestState.Running) return
        testAgain = { testConnection(server, username, password) }
        test.value = TestState.Running
        viewModelScope.launch {
            test.value = try {
                val url = RemotePaths.parseServer(server) ?: throw RemoteException(ErrorKind.BAD_URL)
                val typed = password.trim().takeIf(WebDavClient.appPassword::matches) ?: password
                val secret = typed.ifEmpty { app.settings.password() }.orEmpty()
                if (username.isBlank() || secret.isEmpty()) throw RemoteException(ErrorKind.AUTH)
                val saved = app.settings.current
                val certificate = confirmed?.takeIf { it.address == url.address }?.fingerprint
                    ?: saved.certificate.takeIf { RemotePaths.parseServer(saved.server)?.address == url.address }.orEmpty()
                val client = WebDavClient(url, username.trim(), secret, Certificates.client(url, certificate))
                val canAskIndex = withContext(Dispatchers.IO) {
                    try {
                        client.check()
                    } catch (e: RemoteException) {
                        val presented = if (e.kind == ErrorKind.CERTIFICATE) Certificates.inspect(url, certificate) else null
                        throw if (presented != null) UnknownCertificate(presented) else e
                    }
                    // Any answer but a refusal shows that the index may be queried.
                    runCatching { client.isIndexed("0".repeat(40)) }.getOrNull() != null
                }
                val stored = if (password.isEmpty()) app.settings.current.passwordStored else app.settings.encrypt(secret)
                change {
                    // Another server or user has other folders: ask for the target again.
                    val same = it.server == url.toString() && it.username == username.trim()
                    it.copy(
                        server = url.toString(), username = username.trim(), passwordStored = stored, certificate = certificate,
                        connected = true, canAskIndex = canAskIndex, targetChosen = it.targetChosen && same,
                        target = if (same) it.target else "", lastError = null, lastErrorDetail = "",
                    )
                }
                if (!app.settings.current.targetChosen) browse(emptyList())
                testAgain = {}
                Notifications.clearProblem(app)
                checkServer()
                TestState.Ok
            } catch (e: UnknownCertificate) {
                TestState.Asking(e.certificate)
            } catch (e: RemoteException) {
                TestState.Failed(e.kind, e.detail)
            }
        }
    }
}

private class UnknownCertificate(val certificate: ServerCertificate) : Exception()

private data class Connection(val test: TestState, val browser: Browser?, val server: ServerState?, val onWifi: Boolean)
