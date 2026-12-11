package com.fireamun.iptv.core.designsystem

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.isActive

/** A brief first-open welcome, retained only while local restore is still working. */
@Composable
fun AmarStartupScreen(onIntroFinished: () -> Unit, animationsEnabled: Boolean = ValueAnimator.areAnimatorsEnabled()) {
    val phase = remember { Animatable(0f) }
    val finished by rememberUpdatedState(onIntroFinished)
    LaunchedEffect(animationsEnabled) {
        if (!animationsEnabled) { finished(); return@LaunchedEffect }
        var reported = false
        while (isActive) {
            phase.snapTo(0f)
            phase.animateTo(1f, tween(900, easing = LinearEasing))
            if (!reported) { reported = true; finished() }
        }
    }
    AmarStartupArt(if (animationsEnabled) phase.value else 0f, stringResource(R.string.amar_welcome))
}
