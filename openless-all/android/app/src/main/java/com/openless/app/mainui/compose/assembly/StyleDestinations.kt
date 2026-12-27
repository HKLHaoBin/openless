package com.openless.app.mainui.compose.assembly

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.invisibleToUser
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

/** Local display names, not a catalog of languages supported by a translation engine. */
internal fun translationChoices(chinese: Boolean): List<TranslationLanguage> {
    val display = if (chinese) Locale.CHINESE else Locale.ENGLISH
    return Locale.getISOLanguages().map { code ->
        val locale = Locale.forLanguageTag(code)
        TranslationLanguage(locale.language.ifBlank { code }, locale.getDisplayLanguage(display).ifBlank { code },
            locale.getDisplayLanguage(locale))
    }.distinctBy { it.id }.sortedBy { it.name }
}

@Composable
internal fun TranslationPage(languageTag: String? = null, developer: @Composable (() -> Unit) -> Unit) {
    val labels = TranslationLabels(languageTag)
    var preview by remember { mutableStateOf(TranslationState.initial()) }
    var rejected by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var modelSettings by remember { mutableStateOf(false) }
    fun send(intent: TranslationIntent) {
        if (modelSettings || picking != (intent is TranslationIntent.LanguageAdded)) return
        if (preview.menuOpen && intent !is TranslationIntent.SelectDefaultOutput &&
            intent != TranslationIntent.DismissOutputMenu && intent != TranslationIntent.RequestAddLanguage) return
        if (intent is TranslationIntent.LanguageAdded) picking = false
        // A swipe action may arrive without an observable reveal. Report refusal, never infer Open.
        rejected = intent is TranslationIntent.DeleteLanguage
        val step = reduceTranslation(preview, intent)
        preview = step.state
        when (val effect = step.effect) {
            null -> Unit
            TranslationEffect.RequestAddLanguage -> picking = true
            TranslationEffect.RequestModelSettings -> modelSettings = true
            is TranslationEffect.DeleteLanguage -> {
                val failure = TranslationIntent.DeleteFailed(effect.languageId, labels.deleteUnavailable)
                preview = reduceTranslation(preview, failure).state
            }
        }
    }
    ShellLevel(open = modelSettings, push = true, source = {
        val front = LocalFront.current
        val covered = !front || picking || preview.menuOpen
        val back: (() -> Unit)? = if (picking) ({ picking = false }) else preview.backIntent?.let { intent ->
            { send(intent) }
        }
        val mask = if (covered) Modifier.clearAndSetSemantics { invisibleToUser() } else Modifier
        Box(mask.fillMaxSize()) {
            ChildPage(onBack = back, actions = {
                if (!covered && preview.languages.isNotEmpty()) {
                    OpenLessSemanticButton(label = labels.reset, onClick = {
                        if (!picking && !preview.menuOpen && !modelSettings) {
                            preview = TranslationState.initial()
                            rejected = false
                        }
                    })
                }
            }) {
                Feedback(labels.preview)
                if (rejected) Feedback(labels.deleteUnavailable)
                val choices = if (picking) remember(labels.chinese) { translationChoices(labels.chinese) } else null
                TranslationScreen(
                    state = preview, onIntent = ::send, languageTag = languageTag, foreground = front,
                    pickerChoices = choices, onDismissPicker = { picking = false },
                )
            }
        }
    }) {
        developer { modelSettings = false }
    }
}
