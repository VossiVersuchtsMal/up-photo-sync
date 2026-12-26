package app.upforphotos.sync

import app.upforphotos.net.ErrorKind
import app.upforphotos.net.RemoteException
import app.upforphotos.net.RemotePaths
import app.upforphotos.net.WebDavClient
import app.upforphotos.net.local
import app.upforphotos.net.sha1
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream

data class MediaItem(
    val id: Long,
    /** Folder on the phone with trailing slash, for example "DCIM/Camera/". */
    val folder: String,
    val name: String,
    val size: Long,
    val modifiedSec: Long,
    val addedSec: Long,
    val isVideo: Boolean,
) {
    val path get() = folder + name
}

interface MediaSource {
    fun scan(): List<MediaItem>
    fun open(item: MediaItem): InputStream
}

data class Entry(
    val path: String,
    val size: Long,
    val modifiedSec: Long,
    val done: Boolean,
    val attempts: Int = 0,
    val error: ErrorKind? = null,
    val atMillis: Long = 0,
)

/** Remembers what was uploaded, so files that are later moved or deleted on the server are not sent again. */
interface Ledger {
    fun all(): Map<String, Entry>
    fun hasContent(sha1: String): Boolean
    fun done(item: MediaItem, sha1: String, remotePath: String?)
    fun failed(item: MediaItem, error: ErrorKind)
}

data class SyncOptions(
    val allFolders: Boolean,
    val folders: Set<String>,
    val includeVideos: Boolean,
    /** Only media added to the phone at or after this time; 0 = everything. */
    val sinceSec: Long,
    val target: List<String>,
    val askIndex: Boolean,
)

data class Progress(
    val name: String, val position: Int, val total: Int, val sentBytes: Long, val sizeBytes: Long, val folder: String = "",
)

data class RunResult(val uploaded: Int, val alreadyThere: Int, val failed: Int, val stoppedBy: RemoteException? = null)

const val MAX_ATTEMPTS = 5

/** No further automatic attempts; the user can start them again. */
val Entry.givenUp get() = !done && error != null && !error.stopsRun && (error.needsUser || attempts >= MAX_ATTEMPTS)

enum class ItemState { NOT_SELECTED, DONE, FAILED, OPEN, OLDER }

fun SyncOptions.stateOf(item: MediaItem, known: Entry?): ItemState {
    val entry = known?.takeIf { it.size == item.size && it.modifiedSec == item.modifiedSec }
    return when {
        !allFolders && item.folder !in folders || item.isVideo && !includeVideos -> ItemState.NOT_SELECTED
        entry?.done == true -> ItemState.DONE
        item.addedSec < sinceSec -> ItemState.OLDER
        entry?.givenUp == true -> ItemState.FAILED
        else -> ItemState.OPEN
    }
}

fun pendingItems(items: List<MediaItem>, known: Map<String, Entry>, options: SyncOptions): List<MediaItem> =
    items.filter { options.stateOf(it, known[it.path]) == ItemState.OPEN }
        // Files that failed before go last, so one difficult file cannot block the others.
        .sortedWith(compareBy<MediaItem> { known[it.path]?.attempts ?: 0 }.thenByDescending { it.addedSec })

/** One synchronised folder as shown in the overview. */
data class FolderSync(
    val path: String, val done: Int = 0, val open: Int = 0, val failed: Int = 0, val older: Int = 0,
    /** Time of the last file that reached the server. */
    val lastMillis: Long = 0,
    val error: ErrorKind? = null,
) {
    val total get() = done + open + failed
}

fun folderOverview(items: List<MediaItem>, known: Map<String, Entry>, options: SyncOptions): List<FolderSync> {
    val byFolder = items.groupBy { it.folder }
    val selected = if (options.allFolders) byFolder.keys else options.folders
    return selected.sorted().map { path ->
        val files = byFolder[path].orEmpty()
        val states = files.groupBy { options.stateOf(it, known[it.path]) }
        fun count(state: ItemState) = states[state]?.size ?: 0
        FolderSync(
            path, count(ItemState.DONE), count(ItemState.OPEN), count(ItemState.FAILED), count(ItemState.OLDER),
            lastMillis = states[ItemState.DONE].orEmpty().maxOfOrNull { known[it.path]?.atMillis ?: 0 } ?: 0,
            error = states[ItemState.FAILED]?.firstNotNullOfOrNull { known[it.path]?.error },
        )
    }
}

class SyncEngine(
    private val source: MediaSource,
    private val ledger: Ledger,
    private val client: WebDavClient,
    private val options: SyncOptions,
    private val onProgress: (Progress) -> Unit = {},
) {
    private var uploaded = 0
    private var alreadyThere = 0
    private var failed = 0
    private var askIndex = options.askIndex

    suspend fun run(): RunResult = withContext(Dispatchers.IO) {
        val tried = HashSet<String>()
        while (true) {
            // Look again after each pass: photos may have been taken in the meantime.
            val pending = pendingItems(source.scan(), ledger.all(), options).filter { it.path !in tried }
            if (pending.isEmpty()) break
            pending.forEachIndexed { index, item ->
                ensureActive()
                tried += item.path
                try {
                    process(item) { sent -> onProgress(Progress(item.name, index + 1, pending.size, sent, item.size, item.folder)) }
                } catch (e: RemoteException) {
                    ledger.failed(item, e.kind)
                    if (e.kind.stopsRun) return@withContext RunResult(uploaded, alreadyThere, failed, e)
                    failed++
                }
            }
        }
        RunResult(uploaded, alreadyThere, failed)
    }

    private suspend fun process(item: MediaItem, sent: (Long) -> Unit) {
        sent(0)
        val context = currentCoroutineContext()
        val (sha1, size) = local { source.open(item).use { it.sha1 { context.ensureActive() } } }
        if (size == 0L) throw RemoteException(ErrorKind.FILE_UNREADABLE, "empty")
        if (ledger.hasContent(sha1) || isIndexed(sha1)) return skip(item, sha1, null)

        val folder = options.target + RemotePaths.folder(item.folder)
        val name = RemotePaths.segment(item.name)
        val temp = ".up-$sha1.part"
        client.ensureFolder(folder)

        var isStored = false
        for (candidate in listOf(name, RemotePaths.withSuffix(name, sha1.take(8)))) {
            val target = folder + candidate
            val existing = client.stat(target)
            if (existing != null) {
                // Size and time are only equal if this app stored the file; otherwise compare the content.
                val same = existing.size == size &&
                    (existing.modifiedSec == item.modifiedSec || client.remoteSha1(target) == sha1)
                if (same) return skip(item, sha1, target.joinToString("/"))
                continue
            }
            if (!isStored) {
                client.upload(folder, temp, size, item.modifiedSec, sha1, { source.open(item) }, sent)
                isStored = true
            }
            if (client.finish(folder, temp, candidate)) {
                ledger.done(item, sha1, target.joinToString("/"))
                uploaded++
                return
            }
        }
        throw RemoteException(ErrorKind.NAME_CONFLICT, name)
    }

    private fun skip(item: MediaItem, sha1: String, remotePath: String?) {
        ledger.done(item, sha1, remotePath)
        alreadyThere++
    }

    private suspend fun isIndexed(sha1: String): Boolean {
        if (!askIndex) return false
        val answer = client.isIndexed(sha1)
        // Stop asking after the first refusal: repeated failures would trigger the server's rate limit.
        if (answer == null) askIndex = false
        return answer == true
    }
}
