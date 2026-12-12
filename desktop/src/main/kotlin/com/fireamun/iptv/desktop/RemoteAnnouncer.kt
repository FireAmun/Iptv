package com.fireamun.iptv.desktop

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.net.Inet4Address
import java.net.InetAddress

/**
 * What the PC announces on the local network while its phone remote listens, as the Android TV does
 * (`RemoteAdvertiser`): the computer name, address, port and certificate fingerprint. These are public values that
 * grant nothing; a phone that finds the PC still pairs by code or reconnects with the certificate it pinned.
 */
data class RemoteRecord(
    val name: String,
    val address: String,
    val port: Int,
    val fingerprint: String,
    val interfaceIndex: Int = 0,
    /** This computer's own network name, which Windows already answers for on the local network with its address. */
    val hostName: String = name,
) {
    /** DNS-SD names: the instance is the name phones list; the host is the computer's own ".local" name. */
    val instance: String get() = "${instanceLabel(name)}.$SERVICE"
    // Windows publishes no address for a host name of the app's own, so a phone could not reach one.
    val host: String get() = "${hostLabel(hostName)}.local"

    companion object {
        /** The Android app's service type (`RemoteDiscovery`), with the ".local" domain Windows wants. */
        const val SERVICE = "_amariptv._tcp.local"

        // Dots and backslashes would split or escape the instance label; control and direction characters are dropped
        // as the phone drops them.
        internal fun instanceLabel(name: String) = name.filterNot { it == '.' || it == '\\' || it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
            .trim().take(40).ifEmpty { "Windows PC" }

        /**
         * The computer's DNS host name (not the 15-character NetBIOS name), the one Windows answers for as "name.local".
         * Read from Windows rather than looked up, so it never waits on the network.
         */
        fun localHostName(): String = runCatching {
            val buffer = CharArray(256)
            val size = IntByReference(buffer.size)
            if (Native.load("kernel32", Names::class.java).GetComputerNameExW(COMPUTER_NAME_DNS_HOSTNAME, buffer, size)) String(buffer, 0, size.value) else null
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() } ?: "pc"

        // Used as it is (DNS names ignore case), because Windows answers only for its own name; a dot would add a label.
        internal fun hostLabel(name: String) = name.filterNot { it == '.' || it.isWhitespace() || it.isISOControl() }.take(63).ifEmpty { "pc" }

        private const val COMPUTER_NAME_DNS_HOSTNAME = 1
    }

    @Suppress("FunctionName")
    private interface Names : StdCallLibrary {
        fun GetComputerNameExW(type: Int, buffer: CharArray, size: IntByReference): Boolean
    }
}

/** Announces [RemoteRecord]s; announcing again with the same record changes nothing. */
interface RemoteAnnouncer {
    fun announce(record: RemoteRecord)
    fun stop()
}

/**
 * Windows' own DNS-SD responder (DnsServiceRegister, Windows 10 version 1809 and later), so the app opens no network
 * port for it and needs no firewall rule beyond Windows' own for mDNS. Without it (older Windows, or a call that fails)
 * phones still pair by QR code or typed address.
 */
class WindowsDnsSd : RemoteAnnouncer {
    @Suppress("FunctionName")
    private interface DnsApi : StdCallLibrary {
        fun DnsServiceConstructInstance(
            name: WString, host: WString, ip4: Pointer?, ip6: Pointer?, port: Short, priority: Short, weight: Short,
            count: Int, keys: Array<WString>, values: Array<WString>,
        ): Pointer?
        fun DnsServiceFreeInstance(instance: Pointer)
        fun DnsServiceRegister(request: Request, cancel: Pointer?): Int
        fun DnsServiceDeRegister(request: Request, cancel: Pointer?): Int
    }

    /** DNS_SERVICE_REGISTER_COMPLETE; Windows calls it when a registration or its removal finishes. */
    fun interface Complete : StdCallLibrary.StdCallCallback {
        fun invoke(status: Int, context: Pointer?, instance: Pointer?)
    }

    /** DNS_SERVICE_REGISTER_REQUEST. Windows keeps using it until the removal finishes, so it stays referenced. */
    @Structure.FieldOrder("Version", "InterfaceIndex", "pServiceInstance", "pRegisterCompletionCallback", "pQueryContext", "hCredentials", "unicastEnabled")
    class Request : Structure() {
        @JvmField var Version: Int = 1
        @JvmField var InterfaceIndex: Int = 0
        @JvmField var pServiceInstance: Pointer? = null
        @JvmField var pRegisterCompletionCallback: Complete? = null
        @JvmField var pQueryContext: Pointer? = null
        @JvmField var hCredentials: Pointer? = null
        @JvmField var unicastEnabled: Int = 0
    }

    private class Registration(val record: RemoteRecord, val request: Request, val instance: Pointer, val address: Memory)

    private val api: DnsApi? by lazy { runCatching { Native.load("dnsapi", DnsApi::class.java) }.getOrNull() }
    private var current: Registration? = null
    // Removed registrations stay referenced until Windows says the removal finished, then their record is freed.
    private val leaving = mutableSetOf<Registration>()

    // One callback for every request: Windows hands back the instance it allocated for the result, which is freed here.
    private val complete = Complete { _, _, instance -> instance?.let { runCatching { api?.DnsServiceFreeInstance(it) } } }

    @Synchronized override fun announce(record: RemoteRecord) {
        if (current?.record == record) return
        stop()
        val dns = api ?: return
        // A loopback address (as in tests) is never announced: no phone could reach it.
        val ip = runCatching { InetAddress.getByName(record.address) }.getOrNull() as? Inet4Address ?: return
        if (ip.isLoopbackAddress || ip.isAnyLocalAddress) return
        runCatching {
            // IP4_ADDRESS is the address in network order, as its bytes are.
            val address = Memory(4).apply { write(0, ip.address, 0, 4) }
            val instance = dns.DnsServiceConstructInstance(
                WString(record.instance), WString(record.host), address, null, record.port.toShort(), 0, 0,
                2, arrayOf(WString("v"), WString("f")), arrayOf(WString("1"), WString(record.fingerprint)),
            ) ?: return
            val request = Request().apply {
                InterfaceIndex = record.interfaceIndex
                pServiceInstance = instance
                pRegisterCompletionCallback = complete
            }
            if (dns.DnsServiceRegister(request, null) == DNS_REQUEST_PENDING) current = Registration(record, request, instance, address)
            else dns.DnsServiceFreeInstance(instance)
        }
    }

    @Synchronized override fun stop() {
        val registration = current ?: return
        current = null
        val dns = api ?: return
        leaving += registration
        val done = Complete { _, _, instance ->
            instance?.let { runCatching { dns.DnsServiceFreeInstance(it) } }
            synchronized(this) { if (leaving.remove(registration)) runCatching { dns.DnsServiceFreeInstance(registration.instance) } }
        }
        registration.request.pRegisterCompletionCallback = done
        registration.request.write()
        // Windows says goodbye on the network, so phones drop the PC from their list at once.
        if (runCatching { dns.DnsServiceDeRegister(registration.request, null) }.getOrNull() != DNS_REQUEST_PENDING) {
            leaving.remove(registration)
        }
    }

    private companion object {
        const val DNS_REQUEST_PENDING = 9506
    }
}
