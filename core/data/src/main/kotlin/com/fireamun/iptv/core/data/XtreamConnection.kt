package com.fireamun.iptv.core.data

import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.MediaAddress
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Never put this object or its generated URLs in logs, saved state, storage or telemetry. */
class XtreamConnection private constructor(private val server: HttpUrl, private val username: String, private val password: String) {
    val address: MediaAddress get() = MediaAddress.parse(server.toString())!!
    override fun toString(): String = "[protected server login]"
    internal fun writeTo(output: java.io.DataOutput) { output.writeUTF(server.toString()); output.writeUTF(username); output.writeUTF(password) }
    /** Server and account name (never the password): the same login on two devices gives the same value. */
    internal fun accountIdentity(): String = "$server\u0000$username"

    internal fun apiUrl(action: String? = null, seriesId: Long? = null): HttpUrl = server.newBuilder()
        .addPathSegment("player_api.php").addQueryParameter("username", username).addQueryParameter("password", password)
        .apply { if (action != null) addQueryParameter("action", action); if (seriesId != null) addQueryParameter("series_id", seriesId.toString()) }.build()

    /** The account's XMLTV guide; carries the login, so it is protected like every other generated URL. */
    fun guideAddress(): MediaAddress? = MediaAddress.parse(server.newBuilder().addPathSegment("xmltv.php")
        .addQueryParameter("username", username).addQueryParameter("password", password).build().toString())

    /**
     * The account and server item number of one of this account's own stream links, as the server login names it
     * ("LIVE:<id>", "MOVIE:<id>" or "EPISODE:<id>"); see [itemOf].
     */
    internal fun itemOf(address: MediaAddress): StreamItem? = itemOf(address, username to password)

    /** The account name for sync: the same account gives the same value whatever address its server was reached by. */
    internal fun accountName(): String = username

    internal fun playbackAddress(kind: ContentKind, id: Long, extension: String): MediaAddress? {
        if (id <= 0 || !extension.matches(Regex("[A-Za-z0-9]{1,12}"))) return null
        val path = when (kind) { ContentKind.LIVE -> "live"; ContentKind.MOVIE -> "movie"; ContentKind.EPISODE -> "series"; else -> return null }
        return MediaAddress.parse(server.newBuilder().addPathSegment(path).addPathSegment(username).addPathSegment(password).addPathSegment("$id.$extension").build().toString())
    }
    /** An item of an account, found in a stream link: [account] is the account's user name, [key] e.g. "MOVIE:42". */
    internal data class StreamItem(val account: String, val key: String) {
        override fun toString(): String = "[protected stream item]"
    }

    companion object {
        private val NUMBER = Regex("[1-9][0-9]{0,18}")

        /**
         * The account and item number in an Xtream stream link: "/live|movie|series/<user>/<pass>/<id>.<ext>" gives
         * "LIVE:<id>", "MOVIE:<id>" or "EPISODE:<id>" for <user>. The older channel link "/<user>/<pass>/<id>" says
         * nothing about being one, so it counts only when [known] is that account's user name and password. The
         * server's address is not part of it: exports stream from other hosts, and a login may name the same server
         * with another scheme, port or domain.
         */
        internal fun itemOf(address: MediaAddress, known: Pair<String, String>?): StreamItem? {
            val url = address.reveal().toHttpUrlOrNull() ?: return null
            val segments = url.pathSegments
            if (segments.size < 3) return null
            val id = segments.last().substringBefore('.').takeIf { NUMBER.matches(it) }?.toLongOrNull()?.takeIf { it > 0 } ?: return null
            val user = segments[segments.size - 3]; val pass = segments[segments.size - 2]
            if (user.isEmpty() || pass.isEmpty()) return null
            val kind = when (segments.getOrNull(segments.size - 4)) {
                "live" -> ContentKind.LIVE
                "movie" -> ContentKind.MOVIE
                "series" -> ContentKind.EPISODE
                null -> if (known != null && known.first == user && known.second == pass) ContentKind.LIVE else return null
                else -> return null
            }
            return StreamItem(user, "${kind.name}:$id")
        }

        /** The user name and password in an account's playlist link (".../get.php?username=..&password=.."), loosely read. */
        internal fun credentialsOf(address: MediaAddress): Pair<String, String>? {
            val url = address.reveal().toHttpUrlOrNull() ?: return null
            val user = url.queryParameter("username")?.takeIf { it.isNotEmpty() } ?: return null
            val pass = url.queryParameter("password")?.takeIf { it.isNotEmpty() } ?: return null
            return user to pass
        }

        /** Recognize only unambiguous, unfiltered account exports. Never guess from arbitrary URLs. */
        fun fromPlaylistUrl(address: MediaAddress): XtreamConnection? {
            val url = address.reveal().toHttpUrlOrNull() ?: return null
            if (url.pathSegments.lastOrNull() != "get.php" || url.fragment != null || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
            val allowed = setOf("username", "password", "type", "output")
            if (url.queryParameterNames.any { it !in allowed || url.queryParameterValues(it).size != 1 }) return null
            if (url.queryParameter("type") !in setOf("m3u", "m3u_plus") || url.queryParameter("output") !in setOf(null, "ts", "m3u8")) return null
            val username = url.queryParameter("username") ?: return null
            val password = url.queryParameter("password") ?: return null
            val base = url.newBuilder().removePathSegment(url.pathSegments.lastIndex).query(null).build()
            return create(base.toString(), username, password)
        }

        fun create(serverUrl: String, username: String, password: String): XtreamConnection? {
            fun validCredential(value: String) = value.isNotEmpty() && value !in setOf(".", "..") && value.length <= 512 && value.codePoints().noneMatch { Character.isISOControl(it) || it in 0xD800..0xDFFF }
            if (serverUrl.length > 2048 || !validCredential(username) || !validCredential(password)) return null
            val parsed = serverUrl.trim().toHttpUrlOrNull() ?: return null
            if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty() || parsed.query != null || parsed.fragment != null) return null
            val base = parsed.newBuilder().encodedPath(parsed.encodedPath.trimEnd('/') + "/").build()
            val connection = XtreamConnection(base, username, password)
            return connection.takeIf { it.apiUrl().toString().length <= 4096 && MediaAddress.parse(base.toString()) != null }
        }
    }
}
