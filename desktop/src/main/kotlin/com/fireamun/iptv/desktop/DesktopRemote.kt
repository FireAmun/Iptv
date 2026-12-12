package com.fireamun.iptv.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import com.fireamun.iptv.core.data.XtreamConnection
import com.fireamun.iptv.core.model.MediaAddress
import com.fireamun.iptv.core.model.normalizeSourceName
import com.fireamun.iptv.core.remote.REMOTE_DEFAULT_PORT
import com.fireamun.iptv.core.remote.RemoteActions
import com.fireamun.iptv.core.remote.RemoteIdentity
import com.fireamun.iptv.core.remote.RemoteKey
import com.fireamun.iptv.core.remote.RemoteRefusal
import com.fireamun.iptv.core.remote.RemoteServer
import com.fireamun.iptv.core.remote.RemoteServerState
import com.fireamun.iptv.core.remote.RemoteSync
import com.fireamun.iptv.core.remote.RemoteTrust
import com.fireamun.iptv.core.remote.SentSource
import com.fireamun.iptv.core.remote.SyncBatch
import com.fireamun.iptv.core.remote.TrustedPhone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import java.io.File
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.Properties

/** What Settings shows about the phone remote. */
data class RemoteHostUi(
    val enabled: Boolean = true,
    val server: RemoteServerState = RemoteServerState(),
    /** This PC has no local network address to put in a pairing code. */
    val noNetwork: Boolean = false,
    /** Windows could not seal the remote's key, so the PC cannot keep an identity. */
    val unavailable: Boolean = false,
    /** The address a phone types when it pairs with a code: "192.168.1.20", with ":port" when not the usual one. */
    val address: String? = null,
)

/**
 * This PC in the TV's place for the Android app's phone remote (docs/development/phone-remote.md), with the same TLS
 * server as the Android TV app. It listens only while the app is open with its library showing, the remote is allowed,
 * and either a phone is paired or a pairing code is on screen. Keys, typing and sent playlists go to the window that
 * [attach]ed. While it listens, it announces itself on the local network (DNS-SD) as the Android TV does, so phones list
 * it for code pairing and find it again after its address changes. The identity is sealed with DPAPI; the trusted
 * phones (names and secret hashes only) are kept in `remote.properties` next to the saved library.
 */
class DesktopRemoteHost(
    folder: File = SavedPlaylists.defaultFolder().parentFile,
    private val protector: SecretProtector = Dpapi,
    private val preferredPort: Int = REMOTE_DEFAULT_PORT,
    private val computerName: () -> String = ::computerName,
    private val localAddress: () -> String? = ::localAddress,
    private val announcer: RemoteAnnouncer = WindowsDnsSd(),
    private val hostName: () -> String = RemoteRecord::localHostName,
    private val addressCheckMs: Long = 30_000,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Announcing looks up the network address, so it runs off the caller's thread, one change at a time, newest last.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val announcing = Dispatchers.IO.limitedParallelism(1)
    private val announceLock = Any()
    @Volatile private var closed = false
    @Volatile private var fingerprint: String? = null
    private val store = RemoteStore(File(folder, "remote.properties"))
    private val mutable = MutableStateFlow(RemoteHostUi(enabled = store.enabled, server = RemoteServerState(phones = store.phones())))
    val state: StateFlow<RemoteHostUi> = mutable.asStateFlow()
    @Volatile private var actions: RemoteActions? = null
    @Volatile private var sync: RemoteSync? = null
    private var offering = false
    @Volatile private var server: RemoteServer? = null

    // A successful key returns null, so a missing window must be checked first rather than with ?:.
    private val forwarding = object : RemoteActions {
        override suspend fun perform(key: RemoteKey): RemoteRefusal? = actions.let { target -> if (target == null) RemoteRefusal.NOT_FOCUSED else target.perform(key) }
        override suspend fun type(erase: Int, text: String): RemoteRefusal? = actions.let { target -> if (target == null) RemoteRefusal.NOT_FOCUSED else target.type(erase, text) }
        override suspend fun receiveSource(phone: String, source: SentSource): RemoteRefusal? =
            actions.let { target -> if (target == null) RemoteRefusal.NOT_FOCUSED else target.receiveSource(phone, source) }
    }

    /** The library window shows and takes the phone's keys. */
    // Favourites and Continue Watching go through the library that is attached; the server only runs while one is.
    private val idle = MutableStateFlow(0L)
    private val forwardingSync = object : RemoteSync {
        override val changes: StateFlow<Long> get() = sync?.changes ?: idle
        override suspend fun changesAfter(cursor: Long): Pair<SyncBatch, Long> = sync?.changesAfter(cursor) ?: (SyncBatch() to cursor)
        override suspend fun receive(batch: SyncBatch) { sync?.receive(batch) }
    }

    /** The library's keys, typing and playlists; with [library], its favourites and Continue Watching are shared too. */
    @Synchronized fun attach(target: RemoteActions, library: RemoteSync? = null) { actions = target; sync = library; update() }
    @Synchronized fun detach(target: RemoteActions) { if (actions === target) { actions = null; sync = null; offering = false; update() } }

    @Synchronized fun setEnabled(on: Boolean) {
        store.enabled = on
        if (!on) offering = false
        mutable.update { it.copy(enabled = on) }
        update()
    }

    /** Shows a new pairing code; false when the PC has no local network address or the remote cannot start. */
    @Synchronized fun startPairing(): Boolean {
        val host = localAddress()
        mutable.update { it.copy(noNetwork = host == null) }
        if (host == null || !mutable.value.enabled || actions == null) return false
        val active = server() ?: return false
        offering = true
        val offered = runCatching { active.offer(host) }.onFailure { offering = false }.getOrNull()
        mutable.update { it.copy(address = offered?.let { offer -> if (offer.link.port == REMOTE_DEFAULT_PORT) host else "$host:${offer.link.port}" }) }
        update()
        return offered != null
    }

    @Synchronized fun stopPairing() { offering = false; server?.cancelOffer(); update() }
    @Synchronized fun approve() { server?.approve(); copyServer() }
    @Synchronized fun deny() { server?.deny(); copyServer() }
    @Synchronized fun revoke(phoneId: String) { server?.revoke(phoneId) ?: store.save(store.phones().filterNot { it.id == phoneId }); refreshPhones(); update() }
    @Synchronized fun revokeAll() { server?.revokeAll() ?: store.save(emptyList()); refreshPhones(); update() }

    /** Stops listening and announcing when the app closes; paired phones stay paired. */
    @Synchronized override fun close() {
        actions = null; offering = false; server?.stop(); scope.cancel()
        synchronized(announceLock) { closed = true; announcer.stop() }
    }

    init {
        // A new address from the router is announced, so a paired phone finds the PC again.
        scope.launch(announcing) { while (true) { delay(addressCheckMs); announce() } }
    }

    private fun refreshPhones() = mutable.update { it.copy(server = it.server.copy(phones = store.phones())) }

    private fun update() {
        val wanted = mutable.value.enabled && actions != null && (offering || store.phones().isNotEmpty())
        // Windows may ask once whether Amar Iptv may accept connections; listening waits for nothing else.
        if (wanted) runCatching { server()?.start() } else server?.stop()
        copyServer()
        if (!closed) scope.launch(announcing) { announce() }
    }

    /** Announces the PC while it listens and has a home network address, and stops otherwise. */
    private fun announce() = synchronized(announceLock) {
        if (closed) return
        val listening = server?.state?.value
        val port = listening?.port?.takeIf { listening.listening }
        val id = fingerprint
        val address = if (port != null && id != null) localAddress() else null
        if (port == null || id == null || address == null) { announcer.stop(); return }
        val index = runCatching { NetworkInterface.getByInetAddress(InetAddress.getByName(address))?.index }.getOrNull() ?: 0
        announcer.announce(RemoteRecord(computerName(), address, port, id, index, hostName()))
    }

    /** What the PC's own actions change shows at once; what phones change arrives through the collector. */
    private fun copyServer() { server?.let { active -> mutable.update { it.copy(server = active.state.value) } } }

    private fun server(): RemoteServer? {
        server?.let { return it }
        val identity = try { identity() } catch (_: Exception) { mutable.update { it.copy(unavailable = true) }; return null }
        fingerprint = identity.fingerprint
        return RemoteServer(identity, store, forwarding, computerName, scope, preferredPort = preferredPort, sync = forwardingSync).also { created ->
            server = created
            // The newest state is copied each time, so a late collector never puts back an older one.
            scope.launch { created.state.collect { mutable.update { it.copy(server = created.state.value) } } }
        }
    }

    /** The certificate and key are made once and kept sealed with DPAPI for this Windows account. */
    private fun identity(): RemoteIdentity {
        store.identity?.let { stored ->
            // An identity that can no longer be opened (another account, a restored file) is replaced below.
            runCatching {
                val opened = protector.open(Base64.getDecoder().decode(stored), IDENTITY_CONTEXT)
                try { RemoteIdentity.decode(String(opened, Charsets.UTF_8)) } finally { opened.fill(0) }
            }.getOrNull()?.let { return it }
        }
        val created = RemoteIdentity.generate()
        val plain = created.encode().toByteArray(Charsets.UTF_8)
        try { store.identity = Base64.getEncoder().encodeToString(protector.seal(plain, IDENTITY_CONTEXT)) } finally { plain.fill(0) }
        // Phones paired with an earlier identity cannot reconnect, so they are dropped.
        store.save(emptyList())
        return created
    }

    companion object {
        private const val IDENTITY_CONTEXT = "remote-identity"

        /** The name phones show for this PC: its Windows computer name. */
        fun computerName(): String = System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }
            ?: runCatching { InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Windows PC"

        /**
         * This PC's private IPv4 address on the home network: the one Windows uses for its default route (finding it
         * sends nothing), or else the first private address of a network adapter that is not virtual.
         */
        fun localAddress(): String? {
            fun usable(address: InetAddress?) = address is Inet4Address && address.isSiteLocalAddress && !address.isLoopbackAddress
            // A VPN or virtual machine adapter has a private address too, but a phone on the Wi-Fi cannot reach it.
            val virtual = Regex("virtual|vethernet|hyper-v|vmware|vbox|wsl|loopback|bluetooth|tap|tun|vpn|wireguard", RegexOption.IGNORE_CASE)
            fun home(adapter: NetworkInterface?) = adapter != null &&
                runCatching { adapter.isUp && !adapter.isLoopback && !adapter.isVirtual && !adapter.isPointToPoint }.getOrDefault(false) &&
                !virtual.containsMatchIn(adapter.displayName.orEmpty() + " " + adapter.name.orEmpty())
            runCatching { DatagramSocket().use { socket -> socket.connect(InetAddress.getByName("192.0.2.1"), 9); socket.localAddress } }.getOrNull()
                ?.takeIf { usable(it) && home(runCatching { NetworkInterface.getByInetAddress(it) }.getOrNull()) }?.let { return it.hostAddress }
            return runCatching { NetworkInterface.getNetworkInterfaces().toList() }.getOrDefault(emptyList())
                .filter(::home).flatMap { it.inetAddresses.toList() }.firstOrNull(::usable)?.hostAddress
        }
    }
}

/** Whether the remote is allowed, the sealed identity and the trusted phones. Phones keep only a hash of their secret. */
private class RemoteStore(private val file: File) : RemoteTrust {
    private val values = Properties().apply { runCatching { if (file.isFile) file.inputStream().use(::load) } }

    var enabled: Boolean
        get() = synchronized(values) { values.getProperty("enabled") != "false" }
        set(on) = synchronized(values) { values.setProperty("enabled", on.toString()); write() }

    var identity: String?
        get() = synchronized(values) { values.getProperty("identity") }
        set(sealed) = synchronized(values) { if (sealed == null) values.remove("identity") else values.setProperty("identity", sealed); write() }

    override fun phones(): List<TrustedPhone> = synchronized(values) {
        val count = values.getProperty("phones")?.toIntOrNull() ?: 0
        (0 until count.coerceIn(0, 64)).mapNotNull { index ->
            fun field(name: String) = values.getProperty("phone.$index.$name")
            TrustedPhone(field("id") ?: return@mapNotNull null, field("name").orEmpty(), field("hash") ?: return@mapNotNull null, field("paired")?.toLongOrNull() ?: 0L)
        }
    }

    override fun save(phones: List<TrustedPhone>) = synchronized(values) {
        values.stringPropertyNames().filter { it == "phones" || it.startsWith("phone.") }.forEach(values::remove)
        values.setProperty("phones", phones.size.toString())
        phones.forEachIndexed { index, phone ->
            values.setProperty("phone.$index.id", phone.id)
            values.setProperty("phone.$index.name", phone.name)
            values.setProperty("phone.$index.hash", phone.secretHash)
            values.setProperty("phone.$index.paired", phone.pairedAtMs.toString())
        }
        write()
    }

    /** Written next to the file and then moved over it, so a crash never leaves half a file. */
    private fun write() {
        try {
            file.parentFile?.mkdirs()
            val part = File(file.path + ".part")
            part.outputStream().use { values.store(it, "Amar Iptv phone remote") }
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            // Kept in memory for this run; the next change tries again.
        }
    }
}

/**
 * Where a paired phone's keys go, on the main thread. Each part of the app that can have the keyboard (the window's
 * library, each dialog) registers a [Root]; the one on top that has the keyboard takes the keys, as the TV's focused
 * window does on Android. Arrows move the selection, OK presses what is selected, Back goes back.
 */
internal object RemoteKeys {
    class Root(
        val focus: FocusManager,
        val focused: () -> Boolean,
        val back: () -> Unit,
        /** Keys the root takes itself before they move the selection (the player's); true when taken. */
        val keys: (RemoteKey) -> Boolean,
        /** Play or pause and channel up or down; only the library window has them. */
        val playback: ((RemoteKey) -> RemoteRefusal?)?,
    )

    private val roots = mutableListOf<Root>()

    /** Whether a window of this app is in front; keys never go to an app in the background. */
    internal var inFront: () -> Boolean = { activeWindow() != null }

    /** Windows' active window; Compose's UI tests have none. */
    internal var activeWindow: () -> java.awt.Window? = { KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow }

    /** Presses the selected control, as the Enter key does. */
    internal var press: () -> Boolean = ::pressEnter

    fun add(root: Root) { roots += root }
    fun remove(root: Root) { roots.remove(root) }

    suspend fun perform(key: RemoteKey): RemoteRefusal? = withContext(Dispatchers.Main) {
        // Pausing and changing channel reach the player even behind another app (the small player); they press nothing else.
        if (key == RemoteKey.PLAY_PAUSE || key == RemoteKey.CHANNEL_UP || key == RemoteKey.CHANNEL_DOWN)
            return@withContext roots.lastOrNull { it.playback != null }?.playback.let { handler -> if (handler == null) RemoteRefusal.NO_PLAYBACK else handler(key) }
        if (!inFront()) return@withContext RemoteRefusal.NOT_FOCUSED
        // A menu is a window of its own with no root; its own arrow, Enter and Esc keys work there.
        val root = target() ?: if (sendKey(key)) return@withContext null else return@withContext RemoteRefusal.NOT_FOCUSED
        if (root.keys(key)) return@withContext null
        when (key) {
            RemoteKey.BACK -> root.back()
            RemoteKey.OK -> press()
            // With nothing selected, an arrow selects the first control in its direction.
            RemoteKey.UP -> root.focus.moveFocus(FocusDirection.Up)
            RemoteKey.DOWN -> root.focus.moveFocus(FocusDirection.Down)
            RemoteKey.LEFT -> root.focus.moveFocus(FocusDirection.Left)
            RemoteKey.RIGHT -> root.focus.moveFocus(FocusDirection.Right)
            else -> Unit
        }
        null
    }

    /**
     * The root that has the keyboard. Compose's window focus does not follow its dialogs, which are windows of their own,
     * so Windows' active window decides: the app's frame is the library's; a dialog window is the newest dialog's, and
     * one without a dialog root is a menu.
     */
    private fun target(): Root? {
        val active = activeWindow()
        return when {
            // Compose's UI tests have no windows of their own.
            active == null -> roots.lastOrNull { it.focused() } ?: roots.lastOrNull()
            active is java.awt.Frame -> roots.lastOrNull { it.playback != null } ?: roots.lastOrNull()
            else -> roots.lastOrNull { it.playback == null }
        }
    }

    private fun pressEnter(): Boolean = send(KeyEvent.VK_ENTER, '\n')

    private fun sendKey(key: RemoteKey): Boolean = when (key) {
        RemoteKey.UP -> send(KeyEvent.VK_UP)
        RemoteKey.DOWN -> send(KeyEvent.VK_DOWN)
        RemoteKey.LEFT -> send(KeyEvent.VK_LEFT)
        RemoteKey.RIGHT -> send(KeyEvent.VK_RIGHT)
        RemoteKey.OK -> send(KeyEvent.VK_ENTER, '\n')
        RemoteKey.BACK -> send(KeyEvent.VK_ESCAPE, '\u001b')
        else -> false
    }

    /** A key press goes to the control that has the keyboard in this app's window in front, never to another app. */
    private fun send(code: Int, char: Char = KeyEvent.CHAR_UNDEFINED): Boolean {
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner ?: return false
        val time = System.currentTimeMillis()
        owner.dispatchEvent(KeyEvent(owner, KeyEvent.KEY_PRESSED, time, 0, code, char, KeyEvent.KEY_LOCATION_STANDARD))
        owner.dispatchEvent(KeyEvent(owner, KeyEvent.KEY_RELEASED, time, 0, code, char, KeyEvent.KEY_LOCATION_STANDARD))
        return true
    }
}

/** Registers this part of the app (the library or a dialog) for a paired phone's keys while it shows. */
@Composable
internal fun RemoteRoot(back: () -> Unit, keys: (RemoteKey) -> Boolean = { false }, playback: ((RemoteKey) -> RemoteRefusal?)? = null) {
    val focus = LocalFocusManager.current
    val window = LocalWindowInfo.current
    val currentBack by rememberUpdatedState(back)
    val currentKeys by rememberUpdatedState(keys)
    val currentPlayback by rememberUpdatedState(playback)
    val hasPlayback = playback != null
    DisposableEffect(focus, window, hasPlayback) {
        val root = RemoteKeys.Root(focus, { window.isWindowFocused }, { currentBack() }, { currentKeys(it) },
            // A key that worked returns null, so a missing handler is checked first rather than with ?:.
            if (hasPlayback) { key -> currentPlayback.let { handler -> if (handler == null) RemoteRefusal.NO_PLAYBACK else handler(key) } } else null)
        RemoteKeys.add(root)
        onDispose { RemoteKeys.remove(root) }
    }
}

/**
 * The site [source] points at, when this PC can use the link or login as sent (the same checks as typing it in);
 * null otherwise. Only this is shown on the PC, never the full link or the login.
 */
internal fun usableSourceHost(source: SentSource): String? {
    val address = when (source) {
        is SentSource.Playlist -> MediaAddress.parse(source.link)
        // The server address as the PC will use it (international names in their ASCII form).
        is SentSource.ServerLogin -> XtreamConnection.create(source.server, source.username, source.password)?.address
            ?.takeIf { normalizeSourceName(source.name) != null }
    } ?: return null
    val authority = address.reveal().substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
    val host = if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
    return host.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }.take(253).takeIf { it.isNotEmpty() }
}
