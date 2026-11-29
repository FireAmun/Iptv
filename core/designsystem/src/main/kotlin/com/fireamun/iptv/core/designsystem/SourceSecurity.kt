package com.fireamun.iptv.core.designsystem

/**
 * True when a typed playlist link or server address uses plain http://, which is not encrypted on the network.
 * The forms show [R.string.http_notice_typing] while this is true; the app still accepts the address.
 */
fun isUnencryptedAddress(text: String): Boolean = text.trim().startsWith("http://", ignoreCase = true)
