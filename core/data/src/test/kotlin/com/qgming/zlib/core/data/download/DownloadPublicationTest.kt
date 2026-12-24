package com.qgming.zlib.core.data.download

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest

class DownloadPublicationTest {
    private val content = "test book bytes"
    private val part = "part"
    private val pending = PendingDownloadPublication(
        "123:sample", 123, "tree", part, "Title.epub", content.length.toLong(), downloadSha256(content),
    )

    @Test
    fun `rename already completed before its journal update can be recovered without a new write`() = runTest {
        val files = MemoryFiles()
        files.add(part, pending.targetName, content)
        val recovered = DownloadPublication(files) {}.recover(pending)
        assertEquals(part, assertNotNull(recovered).targetUri)
        assertEquals(PublicationStep.Complete, recovered.step)
        assertEquals(0, files.writes)
    }

    @Test
    fun `partial copy stays pending and resumes with the same recorded target`() = runTest {
        val files = MemoryFiles()
        files.add(part, DownloadFileNames.partName(pending.taskId), content, rename = false)
        var durable = pending
        val publisher = DownloadPublication(files) { durable = it }
        files.beforeWrite = { assertEquals(it, durable.targetUri) }
        files.interruptWrite = true
        assertFailsWith<CancellationException> { publisher.publish(pending) }
        assertEquals(PublicationStep.Copy, durable.step)
        assertNull(publisher.recover(durable))
        assertTrue(files.data(part).isNotEmpty())

        files.interruptWrite = false
        val completed = publisher.publish(durable)
        assertEquals(1, files.created)
        assertContentEquals(content.toByteArray(), files.data(assertNotNull(completed.targetUri)))
        assertEquals(PublicationStep.Complete, durable.step)
        assertEquals(durable, publisher.recover(completed))
    }

    @Test
    fun `copy refuses to overwrite a target that no longer has the expected bytes`() = runTest {
        val files = MemoryFiles()
        files.add(part, DownloadFileNames.partName(pending.taskId), content)
        files.add("target", pending.targetName, "user's file")
        val publisher = DownloadPublication(files) {}
        val copy = pending.copy(step = PublicationStep.Copy, targetUri = "target")
        assertFailsWith<IOException> { publisher.publish(copy) }
        assertEquals(0, files.writes)
        assertContentEquals("user's file".toByteArray(), files.data("target"))
    }

    @Test
    fun `copy recovers a completely written target without overwriting it`() = runTest {
        val files = MemoryFiles()
        files.add("different-id", pending.targetName, content)
        val recovered = DownloadPublication(files) {}.recover(pending.copy(step = PublicationStep.Copy, targetUri = "different-id"))
        assertEquals("different-id", recovered?.targetUri)
        assertEquals(0, files.writes)
    }

    @Test
    fun `copy picks a unique final name when target already exists in the folder`() = runTest {
        val files = MemoryFiles()
        files.add(part, DownloadFileNames.partName(pending.taskId), content, rename = false)
        files.add("existing", pending.targetName, "existing book")
        var durable = pending
        val completed = DownloadPublication(files) { durable = it }.publish(pending)
        assertEquals("Title (2).epub", completed.targetName)
        assertEquals(PublicationStep.Complete, durable.step)
        assertContentEquals("existing book".toByteArray(), files.data("existing"))
        assertContentEquals(content.toByteArray(), files.data(assertNotNull(completed.targetUri)))
    }

    @Test
    fun `abandon cleans up a partial copy target without touching an unrelated file`() = runTest {
        val files = MemoryFiles()
        files.add(part, DownloadFileNames.partName(pending.taskId), content, rename = false)
        files.add("partial", pending.targetName, "tes")
        val partialCopy = pending.copy(step = PublicationStep.Copy, targetUri = "partial")
        assertTrue(DownloadPublication(files) {}.abandon(partialCopy))
        assertTrue(files.children().none { it.uri == "partial" })

        files.add("unrelated", pending.targetName, "user's file")
        val unrelated = pending.copy(step = PublicationStep.Copy, targetUri = "unrelated")
        assertFalse(DownloadPublication(files) {}.abandon(unrelated))
        assertTrue(files.children().any { it.uri == "unrelated" })
    }

    @Test
    fun `verified rename skips redundant saf re-read when stat size matches`() = runTest {
        val files = MemoryFiles().apply { reportSize = true }
        files.add(part, DownloadFileNames.partName(pending.taskId), content, rename = true)
        var durable = pending
        val completed = DownloadPublication(files) { durable = it }.publish(pending, sourceVerified = true)

        assertEquals(PublicationStep.Complete, completed.step)
        assertEquals(PublicationStep.Complete, durable.step)
        assertEquals(0, files.reads)
    }

    @Test
    fun `copy fallback still verifies target bytes even when sourceVerified is true`() = runTest {
        val files = MemoryFiles().apply { reportSize = true }
        files.add(part, DownloadFileNames.partName(pending.taskId), content, rename = false)
        val completed = DownloadPublication(files) {}.publish(pending, sourceVerified = true)

        assertEquals(PublicationStep.Complete, completed.step)
        assertTrue(files.reads >= 2, "Expected source read plus target SHA-256 verification read")
    }

    private class MemoryFiles : DownloadPublicationFiles {
        private data class Document(val name: String, val bytes: ByteArray, val rename: Boolean)

        private val documents = mutableMapOf<String, Document>()
        var interruptWrite = false
        var reportSize = false
        var beforeWrite: (String) -> Unit = {}
        var created = 0
            private set
        var writes = 0
            private set
        var reads = 0
            private set

        fun add(uri: String, name: String, value: String, rename: Boolean = true) {
            documents[uri] = Document(name, value.toByteArray(), rename)
        }

        fun data(uri: String): ByteArray = documents.getValue(uri).bytes

        override fun children(): List<DownloadDocument> = documents.map { (uri, file) -> DownloadDocument(uri, file.name, file.rename) }

        override fun rename(part: DownloadDocument, name: String): String = part.uri.also {
            documents[it] = documents.getValue(it).copy(name = name)
        }

        override fun create(name: String): String = "created-${++created}".also { add(it, name, "") }

        override fun read(uri: String) = data(uri).inputStream().also { reads++ }

        override fun sizeOf(uri: String): Long? = if (reportSize) documents[uri]?.bytes?.size?.toLong() else null

        override fun write(uri: String): OutputStream {
            beforeWrite(uri)
            writes++
            return object : ByteArrayOutputStream() {
                override fun write(buffer: ByteArray, offset: Int, count: Int) {
                    super.write(buffer, offset, if (interruptWrite) 3 else count)
                    if (interruptWrite) throw CancellationException("copy interrupted")
                }

                override fun close() {
                    documents[uri] = documents.getValue(uri).copy(bytes = toByteArray())
                }
            }
        }

        override fun delete(uri: String): Boolean = documents.remove(uri) != null
    }
}
