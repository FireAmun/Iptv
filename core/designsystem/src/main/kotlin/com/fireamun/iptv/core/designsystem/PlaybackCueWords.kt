package com.fireamun.iptv.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.fireamun.iptv.core.model.PlaybackCue
import com.fireamun.iptv.core.model.PlaybackProblem

/** [cue] in words on Android, with the platform's Try again button in [action] when the cue offers one. */
@Composable
fun PlaybackCueCard(cue: PlaybackCue, modifier: Modifier = Modifier, large: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val title = stringResource(when (cue) {
        PlaybackCue.Opening -> R.string.cue_opening
        PlaybackCue.Loading -> R.string.cue_loading
        PlaybackCue.Slow -> R.string.cue_slow
        is PlaybackCue.Reconnecting -> R.string.cue_reconnecting
        is PlaybackCue.Failed -> R.string.cue_failed
    })
    val detail = when (cue) {
        PlaybackCue.Slow -> stringResource(R.string.cue_slow_detail)
        is PlaybackCue.Reconnecting -> stringResource(R.string.cue_reconnect_try, cue.attempt, cue.of)
        is PlaybackCue.Failed -> stringResource(when (cue.problem) {
            PlaybackProblem.NO_INTERNET -> R.string.cue_no_internet
            PlaybackProblem.UNREACHABLE -> R.string.cue_unreachable
            PlaybackProblem.REFUSED -> R.string.cue_refused
            PlaybackProblem.NOT_FOUND -> R.string.cue_not_found
            PlaybackProblem.SERVER_ERROR -> R.string.cue_server_error
            PlaybackProblem.UNSUPPORTED -> R.string.cue_unsupported
            PlaybackProblem.UNKNOWN -> R.string.cue_unknown
        })
        else -> null
    }
    PlaybackCueCard(title, detail, cue.waiting, modifier, large, action.takeIf { cue.offersRetry })
}
