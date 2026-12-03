package com.fireamun.iptv.desktop

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import java.security.GeneralSecurityException

/** Seals small secrets (the library key) so only this Windows account on this computer can open them. */
interface SecretProtector {
    fun seal(plain: ByteArray, context: String): ByteArray
    fun open(sealed: ByteArray, context: String): ByteArray
}

/**
 * Windows DPAPI (CryptProtectData) for the current user, in place of the Android Keystore. [context] goes in as DPAPI's
 * extra entropy, so a blob sealed for one purpose cannot be opened for another.
 */
object Dpapi : SecretProtector {
    @Suppress("FunctionName")
    private interface Crypt32 : Library {
        fun CryptProtectData(input: Blob, description: WString?, entropy: Blob?, reserved: Pointer?, prompt: Pointer?, flags: Int, output: Blob): Boolean
        fun CryptUnprotectData(input: Blob, description: Pointer?, entropy: Blob?, reserved: Pointer?, prompt: Pointer?, flags: Int, output: Blob): Boolean
    }

    @Suppress("FunctionName")
    private interface Kernel32 : Library {
        fun LocalFree(memory: Pointer): Pointer?
    }

    /** DATA_BLOB: a byte count and a pointer. Input blobs keep their [Memory] referenced until the call returns. */
    @Structure.FieldOrder("cbData", "pbData")
    class Blob() : Structure() {
        @JvmField var cbData: Int = 0
        @JvmField var pbData: Pointer? = null

        constructor(bytes: ByteArray) : this() {
            val memory = Memory(bytes.size.coerceAtLeast(1).toLong())
            memory.write(0, bytes, 0, bytes.size)
            pbData = memory
            cbData = bytes.size
        }
    }

    /** No prompts: the app never asks the user anything here. */
    private const val CRYPTPROTECT_UI_FORBIDDEN = 0x1

    private val crypt32 by lazy { Native.load("Crypt32", Crypt32::class.java) }
    private val kernel32 by lazy { Native.load("Kernel32", Kernel32::class.java) }

    override fun seal(plain: ByteArray, context: String): ByteArray = call(plain, context) { input, entropy, output ->
        crypt32.CryptProtectData(input, WString("Amar Iptv"), entropy, null, null, CRYPTPROTECT_UI_FORBIDDEN, output)
    }

    override fun open(sealed: ByteArray, context: String): ByteArray = call(sealed, context) { input, entropy, output ->
        crypt32.CryptUnprotectData(input, null, entropy, null, null, CRYPTPROTECT_UI_FORBIDDEN, output)
    }

    private fun call(bytes: ByteArray, context: String, action: (Blob, Blob, Blob) -> Boolean): ByteArray {
        val output = Blob()
        if (!action(Blob(bytes), Blob(context.toByteArray(Charsets.UTF_8)), output)) throw GeneralSecurityException("Protected storage unavailable")
        val pointer = output.pbData ?: throw GeneralSecurityException("Protected storage unavailable")
        try {
            return pointer.getByteArray(0, output.cbData)
        } finally {
            // DPAPI allocates the result with LocalAlloc; clear it before freeing.
            pointer.clear(output.cbData.toLong())
            kernel32.LocalFree(pointer)
        }
    }
}
