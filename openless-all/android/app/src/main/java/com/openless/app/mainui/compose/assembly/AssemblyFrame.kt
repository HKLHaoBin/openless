package com.openless.app.mainui.compose.assembly

import android.Manifest
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import com.openless.app.mainui.compose.designsystem.*
import java.util.UUID

@Composable
internal fun rememberMicrophoneRequest(report: (PreviewStatus) -> Unit): () -> Unit {
    val owner = LocalView.current.findViewTreeOnBackPressedDispatcherOwner() as? ActivityResultRegistryOwner
    val key = rememberSaveable { "openless.voice.${UUID.randomUUID()}" }
    val result by rememberUpdatedState(report)
    var launch by remember { mutableStateOf<(() -> Unit)?>(null) }
    DisposableEffect(owner, key) {
        val launcher = owner?.activityResultRegistry?.register(key, ActivityResultContracts.RequestPermission()) {
            result(if (it) PreviewStatus.PermissionGranted else PreviewStatus.PermissionDenied)
        }
        launch = launcher?.let { request -> { request.launch(Manifest.permission.RECORD_AUDIO) } }
        onDispose { launcher?.unregister() }
    }
    return {
        try {
            launch?.invoke() ?: report(PreviewStatus.PermissionUnavailable)
        } catch (_: RuntimeException) {
            report(PreviewStatus.PermissionUnavailable)
        }
    }
}

@Composable
internal fun Feedback(message: String) {
    val tokens = OpenLessTheme.tokens
    BasicText(message, Modifier.padding(horizontal = tokens.spacing.page).semantics {
        liveRegion = LiveRegionMode.Polite
    }, style = tokens.typography.footnote.copy(color = tokens.colors.contentPrimary))
}

// Normally a page exits via the Activity (null). A locally owned page can instead
// publish its exact exit callback. Its other handlers, including a modal delegate
// or a pending-write guard, must not be mistaken for that exit.
internal val LocalPageExit = compositionLocalOf<(() -> Unit)?> { null }

/** Each page contributes one decision, never an independent dispatcher or edge listener. */
@Composable
internal fun ChildPage(
    onBack: (() -> Unit)? = null,
    popsPage: Boolean = onBack === LocalPageExit.current,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val dispatcher = LocalView.current.findViewTreeOnBackPressedDispatcherOwner()?.onBackPressedDispatcher
    LocalBack(enabled = true, pop = popsPage, action = onBack)
    // Only the foreground layer draws its back toolbar: a retained source layer covered by a
    // detail layer must not render a second back button, and its back handler is registered only
    // while it is front (review 6449927345 item 2).
    val front = LocalFront.current
    val tokens = OpenLessTheme.tokens
    Column(Modifier.fillMaxSize()) {
        // The toolbar row stays composed and measured on the covered source layer so the list
        // viewport keeps its original height. Omitting the row while covered would grow the list
        // viewport, clamp the retained scroll offset to a smaller maximum and lose that offset on
        // return (review 6451976601 item 1). While behind the detail layer the row draws no
        // button, takes no pointer/keyboard focus and exposes no semantics entry: the foreground
        // detail layer remains the single back owner; the spacer reserves the same touch-target
        // height the foreground button would occupy.
        Row(
            Modifier.fillMaxWidth().then(
                if (front) Modifier else Modifier.clearAndSetSemantics { },
            ),
        ) {
            if (front) {
                OpenLessBackButton { if (dispatcher != null) dispatcher.onBackPressed() else onBack?.invoke() }
                actions()
            } else {
                Spacer(Modifier.defaultMinSize(minHeight = tokens.spacing.touchTarget))
            }
        }
        content()
    }
}
