package com.fireamun.iptv.desktop

import com.fireamun.iptv.core.remote.RemoteActions
import com.fireamun.iptv.core.remote.RemoteKey
import com.fireamun.iptv.core.remote.RemoteRefusal
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.StandardProtocolFamily
import java.net.StandardSocketOptions
import java.nio.channels.DatagramChannel
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/** The PC announces its phone remote on the network as the Android TV does, so the phone app's search lists it. */
class RemoteAnnouncerTest {
    @get:Rule val temporary = TemporaryFolder()
    private val hosts = mutableListOf<DesktopRemoteHost>()

    @After fun tearDown() { hosts.forEach { it.close() } }

    private class Recording : RemoteAnnouncer {
        val records = CopyOnWriteArrayList<RemoteRecord?>()
        @Volatile var current: RemoteRecord? = null
        override fun announce(record: RemoteRecord) { if (current != record) { current = record; records += record } }
        override fun stop() { if (current != null) { current = null; records += null } }
    }

    private object Idle : RemoteActions {
        override suspend fun perform(key: RemoteKey): RemoteRefusal? = null
    }

    private fun eventually(what: String, check: () -> Boolean) = runBlocking {
        runCatching { withTimeout(10_000) { while (!check()) delay(20) } }.onFailure { throw AssertionError("Never happened: $what") }
    }

    @Test fun namesStaySafeForTheNetworkAndThePhone() {
        val record = RemoteRecord("DESKTOP-AB12", "192.168.1.20", 45_000, "a".repeat(64))
        assertEquals("DESKTOP-AB12._amariptv._tcp.local", record.instance)
        assertEquals("DESKTOP-AB12.local", record.host)
        // Windows answers only for the computer's own name, so it is kept as it is.
        assertEquals("Amar_PC.local", record.copy(hostName = "Amar_PC").host)
        assertTrue(RemoteRecord.localHostName().isNotBlank())
        // A dot would split the instance name, a backslash escape it; direction marks never reach the phone's list.
        assertEquals("Livingroom PC", RemoteRecord.instanceLabel("Living.room \u202EPC\\"))
        assertEquals("Windows PC", RemoteRecord.instanceLabel(" .\u0007 "))
        assertEquals("pc", RemoteRecord.hostLabel("..."))
        assertEquals(40, RemoteRecord.instanceLabel("x".repeat(90)).length)
    }

    @Test fun thePcIsAnnouncedOnlyWhileItListensAndAgainWhenItsAddressChanges() {
        val recording = Recording()
        val address = AtomicReference<String?>("192.168.50.7")
        val host = DesktopRemoteHost(temporary.root, TestProtector, preferredPort = 0, computerName = { "Test PC" },
            localAddress = { address.get() }, announcer = recording, hostName = { "test-pc" }, addressCheckMs = 100).also { hosts += it }
        host.attach(Idle)
        // Nothing paired and no code on screen: the PC does not listen, so it is not announced.
        Thread.sleep(300)
        assertTrue(recording.records.isEmpty())

        assertTrue(host.startPairing())
        eventually("announced") { recording.current != null }
        val server = host.state.value.server
        assertEquals(RemoteRecord("Test PC", "192.168.50.7", server.port!!, server.offer!!.link.fingerprint, 0, "test-pc"), recording.current)

        // The router hands out a new address: the phone must find the PC there.
        address.set("192.168.50.9")
        eventually("announced at the new address") { recording.current?.address == "192.168.50.9" }

        // Off the network: nothing to announce until it is back.
        address.set(null)
        eventually("withdrawn") { recording.current == null }
        address.set("192.168.50.9")
        eventually("back") { recording.current != null }

        // Closing the code with no phone paired stops listening and announcing.
        host.stopPairing()
        eventually("withdrawn when not listening") { recording.current == null }
        host.close()
        Thread.sleep(300)
        assertNull(recording.current)
    }

    /**
     * Windows' own responder announces the PC and answers a phone's search on the network. Opt in with
     * -Ddesktop.mdns=true: it announces a test record on this computer's home network for a few seconds.
     */
    @Test fun windowsAnswersAPhonesSearchAndSaysGoodbye() {
        assumeTrue("Announces on the real network; opt in with -Ddesktop.mdns=true", System.getProperty("desktop.mdns") == "true")
        val address = checkNotNull(DesktopRemoteHost.localAddress()) { "This computer has no home network address" }
        val adapter = checkNotNull(NetworkInterface.getByInetAddress(InetAddress.getByName(address)))
        val fingerprint = Random.nextBytes(32).joinToString("") { "%02x".format(it) }
        val record = RemoteRecord("Amar Iptv test ${fingerprint.take(6)}", address, 45_123, fingerprint, adapter.index, RemoteRecord.localHostName())
        val announcer = WindowsDnsSd()
        MdnsListener(adapter).use { network ->
            try {
                announcer.announce(record)
                // What Windows announces by itself, then its answers to the questions a phone asks: the address comes from
                // Windows' own answer for the computer's name.
                val heard = network.collect(2_000) + network.ask(RemoteRecord.SERVICE, PTR) + network.ask(record.instance, SRV) +
                    network.ask(record.instance, TXT) + network.ask(record.host, A)
                assertTrue("listed: $heard", heard.any { it.type == PTR && it.name == RemoteRecord.SERVICE && it.text == record.instance })
                val srv = heard.found("SRV") { it.type == SRV && it.name == record.instance }
                assertEquals(45_123, srv.port)
                // DNS names ignore case.
                assertEquals(record.host.lowercase(), srv.text?.lowercase())
                // The phone accepts only protocol version 1 and a 64-character fingerprint (RemoteDiscovery.toFoundTv).
                assertEquals(listOf("v=1", "f=$fingerprint"), heard.found("TXT") { it.type == TXT && it.name == record.instance }.strings)
                assertEquals(address, heard.found("A") { it.type == A && it.name.equals(record.host, ignoreCase = true) }.text)
                network.collect(200)
            } finally {
                announcer.stop()
            }
            // Goodbye: the records again with no time to live, so phones drop the PC from their list at once.
            val goodbye = network.collect(2_000)
            assertTrue("goodbye: $goodbye", goodbye.any { it.type == PTR && it.text == record.instance && it.ttl == 0L })
        }
    }

    private fun List<Answer>.found(what: String, match: (Answer) -> Boolean) = firstOrNull(match) ?: throw AssertionError("No $what in $this")

    private class Answer(val name: String, val type: Int, val ttl: Long, val text: String? = null, val port: Int? = null, val strings: List<String> = emptyList()) {
        override fun toString() = "$name $type ttl=$ttl $text $port $strings"
    }

    /** Listens to the mDNS group on the home network; Windows answers there rather than to the asking port. */
    private inner class MdnsListener(adapter: NetworkInterface) : AutoCloseable {
        private val group = InetSocketAddress(InetAddress.getByName("224.0.0.251"), 5353)
        private val channel = DatagramChannel.open(StandardProtocolFamily.INET).apply {
            setOption(StandardSocketOptions.SO_REUSEADDR, true)
            bind(InetSocketAddress(5353))
            setOption(StandardSocketOptions.IP_MULTICAST_IF, adapter)
            join(group.address, adapter)
            configureBlocking(false)
        }

        fun ask(name: String, type: Int): List<Answer> {
            val question = ByteArrayOutputStream().apply {
                write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
                name.split('.').filter { it.isNotEmpty() }.forEach { label -> val bytes = label.toByteArray(); write(bytes.size); write(bytes) }
                write(byteArrayOf(0, 0, type.toByte(), 0, 1))
            }.toByteArray()
            channel.send(ByteBuffer.wrap(question), group)
            return collect(1_000)
        }

        /** Every answer heard for [ms], from anyone on the network. */
        fun collect(ms: Long): List<Answer> {
            val answers = mutableListOf<Answer>()
            val buffer = ByteBuffer.allocate(9_000)
            val until = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < until) {
                buffer.clear()
                if (channel.receive(buffer) == null) { Thread.sleep(20); continue }
                val message = buffer.array().copyOf(buffer.position())
                if (message.size > 12 && message[2].toInt() and 0x80 != 0) answers += parse(message)
            }
            return answers
        }

        override fun close() = channel.close()
    }

    private fun parse(message: ByteArray): List<Answer> {
        val data = ByteBuffer.wrap(message)
        fun nameAt(start: Int): Pair<String, Int> {
            val labels = mutableListOf<String>(); var at = start; var end = -1
            while (true) {
                val length = message[at].toInt() and 0xff
                when {
                    length == 0 -> { if (end < 0) end = at + 1; break }
                    length and 0xc0 == 0xc0 -> { if (end < 0) end = at + 2; at = ((length and 0x3f) shl 8) or (message[at + 1].toInt() and 0xff) }
                    else -> { labels += String(message, at + 1, length); at += length + 1 }
                }
            }
            return labels.joinToString(".") to end
        }
        val questions = data.getShort(4).toInt(); val records = data.getShort(6) + data.getShort(8) + data.getShort(10)
        var at = 12
        repeat(questions) { at = nameAt(at).second + 4 }
        return (0 until records).map {
            val (name, end) = nameAt(at)
            val type = data.getShort(end).toInt() and 0xffff
            val ttl = data.getInt(end + 4).toLong() and 0xffffffffL
            val length = data.getShort(end + 8).toInt() and 0xffff
            val body = end + 10
            at = body + length
            when (type) {
                PTR -> Answer(name, type, ttl, nameAt(body).first)
                SRV -> Answer(name, type, ttl, nameAt(body + 6).first, port = data.getShort(body + 4).toInt() and 0xffff)
                A -> Answer(name, type, ttl, (0 until 4).joinToString(".") { (message[body + it].toInt() and 0xff).toString() })
                TXT -> Answer(name, type, ttl, strings = buildList { var p = body; while (p < body + length) { val n = message[p].toInt() and 0xff; add(String(message, p + 1, n)); p += n + 1 } })
                else -> Answer(name, type, ttl)
            }
        }
    }

    private companion object {
        const val A = 1
        const val PTR = 12
        const val TXT = 16
        const val SRV = 33
    }
}
