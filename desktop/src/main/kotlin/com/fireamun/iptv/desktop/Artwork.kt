package com.fireamun.iptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.AsyncImage
import coil3.fetch.Fetcher
import coil3.key.Keyer
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.Options
import coil3.toUri
import com.fireamun.iptv.core.data.PlaylistEntry
import com.fireamun.iptv.core.designsystem.CinemaIcon
import com.fireamun.iptv.core.designsystem.CinemaSymbol
import com.fireamun.iptv.core.designsystem.cinemaPalette
import com.fireamun.iptv.core.model.ContentKind
import com.fireamun.iptv.core.model.MediaAddress
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A logo or poster to load. Its address may hold a provider login, so it never prints. */
internal class EntryArtwork(val address: MediaAddress) {
    override fun equals(other: Any?) = other is EntryArtwork && other.address.reveal() == address.reveal()
    override fun hashCode() = address.reveal().hashCode()
    override fun toString() = "[protected artwork]"
}

/** Loads logos and posters by the Android app's rules: kept in memory only, nothing logged, short time limits. */
internal fun artworkLoader(): ImageLoader {
    val client = OkHttpClient.Builder().followSslRedirects(false).cache(null)
        .callTimeout(20, TimeUnit.SECONDS).connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    val network = OkHttpNetworkFetcherFactory(client)
    return ImageLoader.Builder(PlatformContext.INSTANCE).logger(null).diskCache(null).components {
        add(Keyer<EntryArtwork> { data, _ -> data.address.reveal() })
        add(object : Fetcher.Factory<EntryArtwork> {
            override fun create(data: EntryArtwork, options: Options, imageLoader: ImageLoader): Fetcher = Fetcher {
                try {
                    network.create(data.address.reveal().toUri(), options, imageLoader)?.fetch()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { throw IOException("Artwork unavailable") }
            }
        })
    }.build()
}

private val sharedLoader by lazy(::artworkLoader)

/** The window's image loader. */
internal val LocalArtworkLoader = staticCompositionLocalOf { sharedLoader }

/** [entry]'s logo or poster over the icon of its kind, which stays when there is no picture. Logos show whole; posters fill. */
@Composable
internal fun Artwork(entry: PlaylistEntry, modifier: Modifier = Modifier) {
    val p = cinemaPalette()
    val kind = entry.channel.kind
    val poster = kind == ContentKind.MOVIE || kind == ContentKind.SERIES
    Box(modifier.background(Brush.linearGradient(listOf(p.raised, p.panel, p.raised))), contentAlignment = Alignment.Center) {
        // See-through logos would show the icon behind them, so it goes once the picture is there.
        var loaded by remember(entry) { mutableStateOf(false) }
        if (!loaded) CinemaIcon(when (kind) {
            ContentKind.MOVIE -> CinemaSymbol.MOVIES
            ContentKind.SERIES, ContentKind.EPISODE -> CinemaSymbol.SERIES
            else -> CinemaSymbol.LIVE
        }, Modifier.size(28.dp), tint = p.focus)
        entry.artwork?.let { address ->
            AsyncImage(EntryArtwork(address), contentDescription = null, imageLoader = LocalArtworkLoader.current, onSuccess = { loaded = true },
                modifier = Modifier.fillMaxSize().padding(if (poster) 0.dp else 6.dp), contentScale = if (poster) ContentScale.Crop else ContentScale.Fit)
        }
    }
}
