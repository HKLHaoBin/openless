package com.openless.app.mainui.compose.assembly

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.secondary.market.*
import com.openless.app.mainui.compose.secondary.translation.*
import java.util.Locale
import kotlinx.coroutines.flow.first

internal fun marketStep(state: StyleMarketState, intent: StyleMarketIntent): StyleMarketState {
    val step = reduceStyleMarket(state, intent)
    val reply = when (val effect = step.effect) {
        null -> return step.state
        // The native market load seam is still unconnected. Keep this fail-closed failure
        // instead of synthesizing a Ready catalog or a Loading control that has no service.
        is StyleMarketEffect.Load -> StyleMarketIntent.LoadFailed(effect.generation, "")
        is StyleMarketEffect.Install -> StyleMarketIntent.InstallFailed(effect.generation, "")
    }
    return reduceStyleMarket(step.state, reply).state
}

internal fun marketBackIntent(state: StyleMarketState): StyleMarketIntent? = when {
    state.detailItem != null -> StyleMarketIntent.CloseDetail
    state.query.isNotEmpty() -> StyleMarketIntent.SearchChanged("")
    else -> null
}

@Composable
internal fun MarketPage() {
    var query by rememberSaveable { mutableStateOf("") }
    var market by remember {
        mutableStateOf(marketStep(StyleMarketState(query = query), StyleMarketIntent.Refresh))
    }
    var searching by remember { mutableStateOf(false) }
    fun send(intent: StyleMarketIntent) {
        market = marketStep(market, intent)
        query = market.query
        if (market.detailItem != null) searching = false
    }
    val back: (() -> Unit)? = if (searching && market.detailItem == null) {
        { searching = false }
    } else {
        marketBackIntent(market)?.let { intent -> { send(intent) } }
    }
    ChildPage(onBack = back) {
        StyleMarketScreen(
            state = market,
            onIntent = ::send,
            modifier = Modifier.weight(1f),
            installAvailable = false, // list_style_packs is not a market install port.
            searchExpanded = searching,
            onSearchExpandedChange = { searching = it && market.detailItem == null },
            onPullRefresh = {
                send(StyleMarketIntent.Refresh)
                // Mochi releases the hold when its callback returns. Observe the owner,
                // not a pre-dispatch Composable snapshot. Unavailable settles immediately.
                val generation = market.requestGeneration
                snapshotFlow { market }.first {
                    it.requestGeneration != generation || it.content !is StyleMarketContent.Loading
                }
            },
        )
    }
}

/** Device locale names are choices for a local preview, not a list of supported engines. */
@Composable
internal fun TranslationPage(languageTag: String? = null) {
    var preview by remember { mutableStateOf(TranslationState.initial()) }
    var rejection by remember { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    fun send(intent: TranslationIntent) {
        rejection = null
        val step = reduceTranslation(preview, intent)
        preview = step.state
        when (val effect = step.effect) {
            null -> Unit
            TranslationEffect.RequestAddLanguage -> picking = true
            is TranslationEffect.DeleteLanguage -> {
                // Only the preview exists. No delete endpoint or authoritative acknowledgement.
                val failure = TranslationIntent.DeleteFailed(effect.languageId, "Target deletion unavailable. Reset the preview instead.")
                preview = reduceTranslation(preview, failure).state
                rejection = failure.message
            }
        }
    }
    val back: (() -> Unit)? = when {
        picking -> ({ picking = false })
        preview.menuOpen -> ({ send(TranslationIntent.ToggleOutputMenu) })
        // Collapse the expanded row through the reducer: an opened row publishes RowHidden for
        // its matching id; a row still being dragged cancels the swipe. The preview must not be
        // overwritten with a cleared swipe state directly, so Back and the screen reader keep
        // the row's expanded/collapsed state in one place.
        preview.swipe is TranslationSwipeState.Open -> ({
            send(TranslationIntent.RowHidden(preview.activeRowLanguageId!!))
        })
        preview.swipe is TranslationSwipeState.Dragging -> ({
            send(TranslationIntent.CancelSwipe(preview.activeRowLanguageId!!))
        })
        preview.query.isNotEmpty() -> ({ send(TranslationIntent.SearchChanged("")) })
        else -> null
    }
    ChildPage(onBack = back, actions = {
        if (!picking && !preview.menuOpen && preview.languages.size in 1 until TRANSLATION_MAX_LANGUAGES) {
            OpenLessSemanticButton(label = "Add language", onClick = { send(TranslationIntent.RequestAddLanguage) })
        }
        if (!picking && !preview.menuOpen && preview.languages.isNotEmpty()) {
            OpenLessSemanticButton(label = "Reset preview", onClick = {
                preview = TranslationState.initial()
                rejection = null
            })
        }
    }) {
        Feedback("Local preview only. Translation targets cannot be applied or saved.")
        rejection?.let { Feedback(it) }
        if (picking) {
            val choices = remember(preview.languages) {
                Locale.getISOLanguages().distinct().filterNot { code -> preview.languages.any { it.id == code } }
                    .map { code ->
                        val locale = Locale.forLanguageTag(code)
                        TranslationLanguage(code, locale.displayLanguage.ifBlank { code }, locale.getDisplayLanguage(locale))
                    }.sortedBy { it.name }
            }
            LazyColumn(Modifier.weight(1f)) {
                items(choices, key = { it.id }) { language ->
                    OpenLessSemanticButton(label = language.name, onClick = {
                        picking = false
                        send(TranslationIntent.SearchChanged(""))
                        send(TranslationIntent.LanguageAdded(language))
                    })
                }
            }
        } else {
            TranslationScreen(state = preview, onIntent = ::send, modifier = Modifier.weight(1f), languageTag = languageTag)
        }
    }
}
