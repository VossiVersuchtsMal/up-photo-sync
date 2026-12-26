package app.upforphotos

import app.upforphotos.net.ErrorKind
import app.upforphotos.net.RemoteException
import app.upforphotos.net.RemotePaths
import app.upforphotos.net.WebDavClient
import app.upforphotos.net.sha1
import app.upforphotos.sync.Entry
import app.upforphotos.sync.FolderSync
import app.upforphotos.sync.Ledger
import app.upforphotos.sync.MediaItem
import app.upforphotos.sync.MediaSource
import app.upforphotos.sync.Progress
import app.upforphotos.sync.SyncEngine
import app.upforphotos.sync.SyncOptions
import app.upforphotos.sync.folderOverview
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream

class SyncEngineTest {
    private class Phone : MediaSource {
        val content = LinkedHashMap<MediaItem, ByteArray>()
        val unreadable = mutableSetOf<String>()
        fun add(
            name: String, text: String = "content of $name", folder: String = "DCIM/Camera/",
            added: Long = 2000, video: Boolean = false,
        ) = MediaItem(content.size + 1L, folder, name, text.toByteArray().size.toLong(), 1_700_000_000, added, video)
            .also { content[it] = text.toByteArray() }

        override fun scan() = content.keys.toList()
        override fun open(item: MediaItem): InputStream =
            if (item.name in unreadable) throw IOException("gone") else content.getValue(item).inputStream()
    }

    private class Memory : Ledger {
        val entries = HashMap<String, Entry>()
        val hashes = HashSet<String>()
        override fun all() = entries.toMap()
        override fun hasContent(sha1: String) = sha1 in hashes
        override fun done(item: MediaItem, sha1: String, remotePath: String?) {
            entries[item.path] = Entry(item.path, item.size, item.modifiedSec, true)
            hashes += sha1
        }
        override fun failed(item: MediaItem, error: ErrorKind) {
            val attempts = entries[item.path]?.attempts ?: 0
            entries[item.path] = Entry(item.path, item.size, item.modifiedSec, false, attempts + 1, error)
        }
    }

    private val server = FakePhotoPrism()
    private val phone = Phone()
    private val ledger = Memory()
    private val progress = mutableListOf<Progress>()

    @After fun stop() = server.web.shutdown()

    private val options = SyncOptions(false, setOf("DCIM/Camera/"), true, 0, listOf("Pixel"), false)

    private fun run(options: SyncOptions = this.options, password: String = server.password) = runBlocking {
        val client = WebDavClient(RemotePaths.parseServer(server.address)!!, server.user, password)
        SyncEngine(phone, ledger, client, options) { progress += it }.run()
    }

    private fun text(path: String) = server.files[path]?.bytes?.decodeToString()

    @Test fun `uploads unchanged bytes with original time and only once`() {
        val item = phone.add("IMG_1.jpg")
        assertEquals(1, run().uploaded)
        val stored = server.files.getValue("Pixel/DCIM/Camera/IMG_1.jpg")
        assertArrayEquals(phone.content[item], stored.bytes)
        assertEquals(1_700_000_000, stored.modified)
        assertEquals("only the finished file remains", 1, server.files.size)
        assertEquals(item.size, progress.last().sentBytes)

        server.log.clear()
        assertEquals(0, run().uploaded)
        assertTrue("nothing to ask the server", server.log.isEmpty())
    }

    @Test fun `files removed or moved on the server are not sent again`() {
        phone.add("a.jpg"); run()
        server.files.clear()
        phone.add("copy.jpg", "content of a.jpg")
        assertEquals(0, run().uploaded)
        assertTrue(server.files.isEmpty())
    }

    @Test fun `never deletes and never overwrites`() {
        phone.add("same.jpg", "new photo")
        server.folders += listOf("Pixel", "Pixel/DCIM", "Pixel/DCIM/Camera")
        server.files["Pixel/DCIM/Camera/same.jpg"] = FakePhotoPrism.Stored("old photo".toByteArray(), 5)
        run()
        assertEquals("old photo", text("Pixel/DCIM/Camera/same.jpg"))
        val other = server.files.keys.single { it != "Pixel/DCIM/Camera/same.jpg" }
        assertTrue(other, other.matches(Regex("Pixel/DCIM/Camera/same_[0-9a-f]{8}\\.jpg")))
        assertEquals("new photo", text(other))
        assertFalse(server.log.any { it.startsWith("DELETE") })
        assertTrue("PUT only ever writes to temporary names", server.writes.all { it.contains("/.up-") })
    }

    @Test fun `a name taken during the upload is not overwritten`() {
        phone.add("race.jpg", "mine")
        server.intercept = { request ->
            if (request.method == "MOVE" && server.files.keys.none { it.endsWith("race.jpg") }) {
                server.files["Pixel/DCIM/Camera/race.jpg"] = FakePhotoPrism.Stored("theirs".toByteArray(), 5)
            }
            null
        }
        assertEquals(1, run().uploaded)
        assertEquals("theirs", text("Pixel/DCIM/Camera/race.jpg"))
        assertEquals("one upload is enough", 1, server.writes.size)
    }

    @Test fun `recognises a file that another program uploaded`() {
        phone.add("known.jpg")
        server.folders += listOf("Pixel", "Pixel/DCIM", "Pixel/DCIM/Camera")
        server.files["Pixel/DCIM/Camera/known.jpg"] = FakePhotoPrism.Stored("content of known.jpg".toByteArray(), 5)
        val result = run()
        assertEquals(0, result.uploaded)
        assertEquals(1, result.alreadyThere)
    }

    @Test fun `asks the index and stops asking after a refusal`() {
        phone.add("one.jpg"); phone.add("two.jpg"); phone.add("three.jpg")
        server.indexed += "content of one.jpg".toByteArray().inputStream().sha1().first
        server.apiAllowed = true
        assertEquals(2, run(options.copy(askIndex = true)).uploaded)

        ledger.entries.clear(); ledger.hashes.clear(); server.files.clear(); server.log.clear()
        server.apiAllowed = false
        assertEquals(3, run(options.copy(askIndex = true)).uploaded)
        assertEquals(1, server.log.count { it.contains("api/v1") })
    }

    @Test fun `the account password works and is never sent as a token`() {
        val simple = FakePhotoPrism(password = "Kürzel 1")
        phone.add("a.jpg")
        runBlocking {
            val client = WebDavClient(RemotePaths.parseServer(simple.address)!!, simple.user, simple.password)
            assertEquals(1, SyncEngine(phone, ledger, client, options.copy(askIndex = true)).run().uploaded)
        }
        assertTrue(simple.log.none { it.contains("api/") })
        simple.web.shutdown()
    }

    @Test fun `an interrupted upload leaves no broken photo and is repeated`() {
        phone.add("big.jpg")
        server.intercept = { if (it.method == "PUT") FakePhotoPrism.cut() else null }
        val broken = run()
        assertEquals(ErrorKind.UNREACHABLE, broken.stoppedBy?.kind)
        assertTrue(server.files.isEmpty())
        server.intercept = { null }
        assertEquals(1, run().uploaded)
    }

    @Test fun `a shortened file on the server is not accepted`() {
        phone.add("short.jpg")
        server.intercept = { request ->
            if (request.method == "PUT") {
                val name = request.requestUrl!!.pathSegments.drop(1).joinToString("/")
                server.files[name] = FakePhotoPrism.Stored("half".toByteArray(), 5)
                FakePhotoPrism.code(201)
            } else null
        }
        assertEquals(1, run().failed)
        assertTrue(server.files.keys.none { it.endsWith("short.jpg") })
    }

    @Test fun `wrong password stops at once and is not hammered`() {
        repeat(5) { phone.add("$it.jpg") }
        assertEquals(ErrorKind.AUTH, run(password = "wrong").stoppedBy?.kind)
        assertEquals(1, server.log.size)
    }

    @Test fun `one bad file does not block the others`() {
        phone.add("bad.jpg"); phone.add("huge.mp4", video = true); phone.add("good.jpg")
        phone.unreadable += "bad.jpg"
        val huge = "content of huge.mp4".toByteArray().inputStream().sha1().first
        server.intercept = { if (it.method == "PUT" && it.path!!.contains(huge)) FakePhotoPrism.code(413) else null }
        val result = run()
        assertEquals(1, result.uploaded)
        assertEquals(2, result.failed)
        // Too large: not tried again by itself. Unreadable: tried again a few times.
        server.log.clear()
        repeat(10) { run() }
        assertTrue(server.log.isEmpty())
        assertEquals(5, ledger.entries["DCIM/Camera/bad.jpg"]!!.attempts)
        assertEquals(1, ledger.entries["DCIM/Camera/huge.mp4"]!!.attempts)
    }

    @Test fun `server states are told apart`() {
        phone.add("x.jpg")
        val expected = mapOf(
            403 to ErrorKind.FORBIDDEN, 405 to ErrorKind.READ_ONLY, 507 to ErrorKind.NO_SPACE,
            429 to ErrorKind.BUSY, 503 to ErrorKind.BUSY,
        )
        for ((code, kind) in expected) {
            server.intercept = { if (it.method == "PUT") FakePhotoPrism.code(code) else null }
            assertEquals("HTTP $code", kind, run().stoppedBy?.kind)
        }
        server.intercept = { FakePhotoPrism.code(302).setHeader("Location", "https://elsewhere.test/") }
        assertEquals(ErrorKind.REDIRECT, run().stoppedBy?.kind)
    }

    @Test fun `difficult names arrive in a form PhotoPrism indexes`() {
        phone.add("PXL_2024~2.jpg", folder = "Pictures/Täg #1 & 50%/")
        phone.add(".hidden+ö?.jpg", folder = "Pictures/Täg #1 & 50%/")
        run(options.copy(allFolders = true))
        assertEquals(
            setOf("Pixel/Pictures/Täg #1 & 50_/PXL_2024_2.jpg", "Pixel/Pictures/Täg #1 & 50_/x.hidden+ö_.jpg"),
            server.files.keys.toSet(),
        )
    }

    @Test fun `respects folders, videos and start time`() {
        phone.add("cam.jpg"); phone.add("old.jpg", added = 10)
        phone.add("clip.mp4", video = true); phone.add("wa.jpg", folder = "WhatsApp/")
        run(options.copy(includeVideos = false, sinceSec = 1000))
        assertEquals(setOf("Pixel/DCIM/Camera/cam.jpg"), server.files.keys.toSet())
    }

    @Test fun `overview shows the result of every chosen folder`() {
        phone.add("a.jpg"); phone.add("old.jpg", added = 10); phone.add("bad.jpg")
        phone.add("w.jpg", folder = "WhatsApp/"); phone.add("x.jpg", folder = "Other/")
        phone.unreadable += "bad.jpg"
        val chosen = options.copy(folders = setOf("DCIM/Camera/", "WhatsApp/", "Empty/"), sinceSec = 1000)
        repeat(5) { run(chosen) }
        val folders = folderOverview(phone.scan(), ledger.all(), chosen)
        assertEquals(
            listOf(
                FolderSync("DCIM/Camera/", done = 1, failed = 1, older = 1, error = ErrorKind.FILE_UNREADABLE),
                FolderSync("Empty/"), FolderSync("WhatsApp/", done = 1),
            ),
            folders,
        )
        assertEquals("WhatsApp/", progress.last { it.name == "w.jpg" }.folder)
    }

    @Test fun `connection check finds common mistakes`() = runBlocking {
        fun check(address: String, password: String = server.password): ErrorKind? = runBlocking {
            try {
                WebDavClient(RemotePaths.parseServer(address)!!, server.user, password).check()
                null
            } catch (e: RemoteException) { e.kind }
        }
        assertEquals(null, check(server.address + "library/browse"))
        assertEquals(ErrorKind.AUTH, check(server.address, "wrong"))
        assertEquals(ErrorKind.NOT_FOUND, check(server.address + "photos"))

        // https on a port that only speaks http: PhotoPrism answers the handshake with plain text.
        java.net.ServerSocket(0).use { plain ->
            kotlin.concurrent.thread(isDaemon = true) {
                runCatching {
                    while (true) plain.accept().use {
                        it.getInputStream().read(ByteArray(2048))
                        it.getOutputStream().write("HTTP/1.0 400 Bad Request\r\n\r\n".toByteArray())
                    }
                }
            }
            assertEquals(ErrorKind.CERTIFICATE, check("https://127.0.0.1:${plain.localPort}"))
        }
        val certificate = okhttp3.tls.HeldCertificate.Builder().addSubjectAlternativeName("127.0.0.1").build()
        okhttp3.mockwebserver.MockWebServer().use { selfSigned ->
            selfSigned.useHttps(
                okhttp3.tls.HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false,
            )
            assertEquals(ErrorKind.CERTIFICATE, check("https://127.0.0.1:${selfSigned.port}"))
        }
        assertEquals(ErrorKind.HOST_UNKNOWN, check("https://does-not-exist.invalid"))
        val port = java.net.ServerSocket(0).use { it.localPort }
        assertEquals(ErrorKind.UNREACHABLE, check("http://127.0.0.1:$port"))
    }

    @Test fun `lists only the subfolders of a server folder`() = runBlocking {
        server.folders += listOf("Zoo", "Über & uns #1", "Über & uns #1/2024 100%", "Über & uns #1/2024 100%/tief", ".trash", "@eaDir", "alt")
        server.files["bild.jpg"] = FakePhotoPrism.Stored(byteArrayOf(1), 5)
        val client = WebDavClient(RemotePaths.parseServer(server.address)!!, server.user, server.password)
        assertEquals(listOf("alt", "Zoo", "Über & uns #1"), client.listFolders(emptyList()))
        assertEquals(listOf("2024 100%"), client.listFolders(listOf("Über & uns #1")))
        assertEquals(emptyList<String>(), client.listFolders(listOf("alt")))
    }

    @Test fun `understands pasted addresses`() {
        fun parse(text: String) = RemotePaths.parseServer(text)?.toString()
        assertEquals("http://192.168.1.20:2342/", parse(" 192.168.1.20:2342 "))
        assertEquals("https://photos.example.com/", parse("photos.example.com"))
        assertEquals("https://example.com/pp", parse("https://me:secret@example.com/pp/library/login?x=1"))
        assertEquals("http://nas:2342/", parse("nas:2342/originals/"))
        assertEquals("http://192.168.1.20:2342/", parse("http://admin@192.168.1.20:2342/originals/"))
        assertEquals("admin", RemotePaths.userIn("http://admin@192.168.1.20:2342/originals/"))
        assertEquals(null, RemotePaths.userIn("http://192.168.1.20:2342/a@b"))
        assertEquals(null, parse("https://"))
        assertThrows(NullPointerException::class.java) { parse("")!! }
    }
}
