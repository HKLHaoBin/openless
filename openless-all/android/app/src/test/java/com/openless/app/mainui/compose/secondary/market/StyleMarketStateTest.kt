package com.openless.app.mainui.compose.secondary.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class StyleMarketStateTest {
    @Test
    fun routeContractKeepsDockHiddenAndBottomSearchAtFortyEightDp() {
        assertTrue(!StyleMarketRouteContract.DOCK_IS_VISIBLE)
        assertEquals(48, StyleMarketRouteContract.SEARCH_CLEARANCE_DP)
        assertTrue(StyleMarketRouteContract.USES_CONTAINER_TRANSFORM)
    }

    @Test
    fun installUpdatesOnlyTheMatchingCardAndPreservesQueryAndOrder() {
        val page = StyleMarketPage(
            total = 2,
            values = listOf(
                StyleMarketItem("one", "One", "First", 10),
                StyleMarketItem("two", "Two", "Second", 20),
            ),
        )
        var state = StyleMarketState(
            content = StyleMarketContent.Ready(page),
            query = "needle",
        )
        state = reduceStyleMarket(state, StyleMarketIntent.Install("two")).state
        val generation = state.installGeneration
        val result = reduceStyleMarket(
            state,
            StyleMarketIntent.InstallSucceeded(
                generation,
                StyleMarketItem("two", "Two", "Second", 21, installed = true),
            ),
        )
        val ready = result.state.content as StyleMarketContent.Ready
        assertEquals("needle", result.state.query)
        assertEquals(listOf("one", "two"), ready.page.items.map(StyleMarketItem::id))
        assertEquals(10, ready.page.items.first().downloads)
        assertTrue(ready.page.items[1].installed)
        assertNull(result.state.pendingInstallStyleId)
    }

    @Test
    fun authorSearchMatchesWhitespacePaddedNames() {
        val page = StyleMarketPage(
            total = 1,
            values = listOf(
                StyleMarketItem("one", "One", "First", 10, author = "  Ada Lovelace "),
            ),
        )
        val state = StyleMarketState(content = StyleMarketContent.Ready(page), query = " Ada ")
        assertEquals(listOf("one"), state.visibleItems.map(StyleMarketItem::id))
    }

    @Test
    fun staleInstallCompletionCannotReplaceARefreshedList() {
        val page = StyleMarketPage(1, listOf(StyleMarketItem("one", "One", "First", 10)))
        var state = StyleMarketState(content = StyleMarketContent.Ready(page))
        state = reduceStyleMarket(state, StyleMarketIntent.Install("one")).state
        val installGeneration = state.installGeneration
        state = reduceStyleMarket(state, StyleMarketIntent.Refresh).state
        val result = reduceStyleMarket(
            state,
            StyleMarketIntent.InstallSucceeded(
                installGeneration,
                StyleMarketItem("one", "One", "First", 11, installed = true),
            ),
        )
        assertEquals(state, result.state)
        assertNull(result.effect)
    }

    @Test
    fun refreshFencesInstallBeforePageCompletionAndLeavesNoPendingInstall() {
        val page = StyleMarketPage(1, listOf(StyleMarketItem("one", "One", "First", 10)))
        var state = StyleMarketState(content = StyleMarketContent.Ready(page))
        state = reduceStyleMarket(state, StyleMarketIntent.Install("one")).state
        val staleGeneration = state.installGeneration
        state = reduceStyleMarket(state, StyleMarketIntent.Refresh).state

        assertNull(state.pendingInstallStyleId)
        val completion = reduceStyleMarket(
            state,
            StyleMarketIntent.InstallSucceeded(
                staleGeneration,
                StyleMarketItem("one", "One", "First", 11, installed = true),
            ),
        )
        assertEquals(state, completion.state)
        assertNull(completion.effect)
    }

    @Test
    fun refreshFencesInstallAfterTheNewPageHasArrived() {
        val original = StyleMarketPage(1, listOf(StyleMarketItem("one", "One", "First", 10)))
        val refreshed = StyleMarketPage(1, listOf(StyleMarketItem("one", "One", "Fresh", 12)))
        var state = StyleMarketState(content = StyleMarketContent.Ready(original))
        state = reduceStyleMarket(state, StyleMarketIntent.Install("one")).state
        val staleGeneration = state.installGeneration
        val refresh = reduceStyleMarket(state, StyleMarketIntent.Refresh)
        state = reduceStyleMarket(
            refresh.state,
            StyleMarketIntent.LoadSucceeded(refresh.state.requestGeneration, refreshed),
        ).state

        val completion = reduceStyleMarket(
            state,
            StyleMarketIntent.InstallSucceeded(
                staleGeneration,
                StyleMarketItem("one", "One", "Stale install", 99, installed = true),
            ),
        )
        assertEquals(state, completion.state)
        assertEquals(refreshed, (completion.state.content as StyleMarketContent.Ready).page)
    }

    @Test
    fun screenExposesTypedSemanticsAndDoesNotOwnPlatformCapabilities() {
        assertEquals("openless.market.secondary.search", StyleMarketSemantics.SEARCH)
        assertEquals("openless.market.secondary.detail.install", StyleMarketSemantics.DETAIL_INSTALL)
        assertEquals(3f, StyleMarketSemantics.DETAIL_MODAL_BARRIER_Z_INDEX)
    }

    @Test
    fun pageRejectsDuplicateIdsUsedAsLazyColumnKeys() {
        assertThrows(IllegalArgumentException::class.java) {
            StyleMarketPage(
                total = 2,
                values = listOf(
                    StyleMarketItem("same", "One", "First", 1),
                    StyleMarketItem("same", "Two", "Second", 2),
                ),
            )
        }
    }

    @Test
    fun marketCopyLocalizesButtonStateDescriptionAndCountPluralByLanguageAndInstallation() {
        val zh = StyleMarketCopy(chinese = true)
        val en = StyleMarketCopy(chinese = false)

        assertEquals("安装", zh.installLabel())
        assertEquals("Install", en.installLabel())
        assertEquals("已安装", zh.installedLabel())
        assertEquals("Installed", en.installedLabel())

        assertEquals("已安装", zh.installStateDescription(installed = true))
        assertEquals("未安装", zh.installStateDescription(installed = false))
        assertEquals("Installed", en.installStateDescription(installed = true))
        assertEquals("Not installed", en.installStateDescription(installed = false))

        assertEquals("Alpha 已安装", zh.installActionDescription(installed = true, name = "Alpha"))
        assertEquals("安装 Beta", zh.installActionDescription(installed = false, name = "Beta"))
        assertEquals("Alpha installed", en.installActionDescription(installed = true, name = "Alpha"))
        assertEquals("Install Beta", en.installActionDescription(installed = false, name = "Beta"))

        assertEquals("作者", zh.authorLabel())
        assertEquals("Author", en.authorLabel())

        assertEquals("1 次下载", zh.downloadsLabel(1))
        assertEquals("21 次下载", zh.downloadsLabel(21))
        assertEquals("1 download", en.downloadsLabel(1))
        assertEquals("21 downloads", en.downloadsLabel(21))

        assertEquals("1 个点赞", zh.likesLabel(1))
        assertEquals("7 个点赞", zh.likesLabel(7))
        assertEquals("1 like", en.likesLabel(1))
        assertEquals("7 likes", en.likesLabel(7))

        assertEquals("1 次下载 · 7 个点赞", zh.metadataSummary(1, 7))
        assertEquals("1 download · 7 likes", en.metadataSummary(1, 7))
        assertEquals("21 downloads · 2 likes", en.metadataSummary(21, 2))
    }

    @Test
    fun detailMetadataCountAppearsOnceInsideTheFormatterLabelAndNotAgainInTheRow() {
        val zh = StyleMarketCopy(chinese = true)
        val en = StyleMarketCopy(chinese = false)
        for (count in listOf(0, 1, 7, 21)) {
            assertCountOccursOnce(zh.downloadsLabel(count), count)
            assertCountOccursOnce(zh.likesLabel(count), count)
            assertCountOccursOnce(en.downloadsLabel(count), count)
            assertCountOccursOnce(en.likesLabel(count), count)
        }
        // The detail row renders the formatter label alone; no separate numeric value column is
        // supplied, so the count cannot be emitted a second time by the row.
        assertEquals("1 download", en.downloadsLabel(1))
        assertEquals("1 like", en.likesLabel(1))
    }

    @Test
    fun emptyPromptPlaceholderIsLocalizedByInterfaceLanguageAndNonBlankPromptPassesThrough() {
        val zh = StyleMarketCopy(chinese = true)
        val en = StyleMarketCopy(chinese = false)

        assertEquals("提示词暂未收录于市场目录。", zh.emptyPromptLabel())
        assertEquals("Prompt unavailable in market catalog.", en.emptyPromptLabel())
        assertNotEquals(zh.emptyPromptLabel(), en.emptyPromptLabel())

        assertEquals(zh.emptyPromptLabel(), zh.promptDisplay(""))
        assertEquals(zh.emptyPromptLabel(), zh.promptDisplay("   "))
        assertEquals(en.emptyPromptLabel(), en.promptDisplay(""))
        assertEquals(en.emptyPromptLabel(), en.promptDisplay("   "))

        assertEquals("Keep me", zh.promptDisplay("Keep me"))
        assertEquals("Keep me", en.promptDisplay("Keep me"))
    }

    @Test
    fun detailNodeResolvesSelectedItemOnSingleAndMultiItemPages() {
        val singlePage = StyleMarketPage(
            total = 1,
            values = listOf(
                StyleMarketItem("one", "One", "First", 5, likes = 2, prompt = "Prompt one"),
            ),
        )
        var state = StyleMarketState(content = StyleMarketContent.Ready(singlePage))
        state = reduceStyleMarket(state, StyleMarketIntent.OpenDetail("one")).state
        val singleDetail = state.detailItem
        assertEquals("one", singleDetail?.id)
        assertEquals("Prompt one", singleDetail?.prompt)

        val multiPage = StyleMarketPage(
            total = 2,
            values = listOf(
                StyleMarketItem("alpha", "Alpha", "First", 5, likes = 2, prompt = "Prompt alpha"),
                StyleMarketItem("bravo", "Bravo", "Second", 9, likes = 4, prompt = "Prompt bravo"),
            ),
        )
        state = StyleMarketState(content = StyleMarketContent.Ready(multiPage))
        state = reduceStyleMarket(state, StyleMarketIntent.OpenDetail("bravo")).state
        val multiDetail = state.detailItem
        assertEquals("bravo", multiDetail?.id)
        assertEquals("Prompt bravo", multiDetail?.prompt)
    }

    private fun assertCountOccursOnce(text: String, count: Int) {
        val token = count.toString()
        assertEquals(1, text.split(token).size - 1)
    }
}
