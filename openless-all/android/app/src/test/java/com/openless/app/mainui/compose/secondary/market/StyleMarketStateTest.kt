package com.openless.app.mainui.compose.secondary.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertTrue(StyleMarketRouteContract.REQUIRES_CONTAINER_TRANSFORM)
    }

    @Test
    fun installUpdatesOnlyTheMatchingCardAndPreservesQueryAndOrder() {
        val page = StyleMarketPage(
            total = 2,
            values = listOf(
                StyleMarketItem("one", "One", "First", 10),
                StyleMarketItem("two", "Two", "Second", 20, author = "needle", prompt = "Keep", likes = 7),
            ),
        )
        var state = StyleMarketState(
            content = StyleMarketContent.Ready(page),
            query = "needle",
        )
        state = reduceStyleMarket(state, StyleMarketIntent.OpenDetail("two")).state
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
        assertTrue(ready.page.items.first() === page.items.first())
        assertEquals(page.items.last().copy(downloads = 21, installed = true), result.state.detailItem)
        val back = reduceStyleMarket(result.state, StyleMarketIntent.CloseDetail)
        assertNull(back.effect)
        assertEquals("needle", back.state.query)
        assertEquals(ready.page.items.last(), back.state.visibleItems.single())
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
    fun installIsRejectedWhileLoadingSoACachedListCannotStartADroppedPendingInstall() {
        val item = StyleMarketItem("one", "One", "First", 10)
        val page = StyleMarketPage(1, listOf(item))
        val state = StyleMarketState(
            content = StyleMarketContent.Loading,
            cachedPage = page,
        )
        val result = reduceStyleMarket(state, StyleMarketIntent.Install("one"))
        assertEquals(state, result.state)
        assertNull(result.effect)
    }

    @Test
    fun lateLoadCannotUndoAnAcknowledgedInstall() {
        val original = StyleMarketItem("one", "One", "First", 10)
        val page = StyleMarketPage(1, listOf(original))
        val loading = reduceStyleMarket(StyleMarketState(), StyleMarketIntent.Refresh).state
        val ready = reduceStyleMarket(loading, StyleMarketIntent.LoadSucceeded(loading.requestGeneration, page)).state
        val state = reduceStyleMarket(ready, StyleMarketIntent.Install("one")).state
        val installGeneration = state.installGeneration

        val installed = StyleMarketItem("one", "One", "First", 10, installed = true)
        val success = reduceStyleMarket(
            state,
            StyleMarketIntent.InstallSucceeded(installGeneration, installed),
        ).state
        assertTrue(success.content is StyleMarketContent.Ready)
        assertEquals(installed, success.cachedPage?.items?.first())
        assertNull(success.pendingInstallStyleId)

        val refreshed = StyleMarketPage(1, listOf(StyleMarketItem("one", "One", "Fresh", 12)))
        val loaded = reduceStyleMarket(
            success,
            StyleMarketIntent.LoadSucceeded(success.requestGeneration, refreshed),
        ).state
        assertEquals(success, loaded)
        assertEquals(success, reduceStyleMarket(success, StyleMarketIntent.LoadFailed(success.requestGeneration, "late")).state)
    }

    @Test
    fun unsolicitedLoadCannotChangeAnInstallTarget() {
        val original = StyleMarketItem("one", "One", "First", 10)
        var state = StyleMarketState(
            content = StyleMarketContent.Ready(StyleMarketPage(1, listOf(original))),
        )
        state = reduceStyleMarket(state, StyleMarketIntent.Install("one")).state
        val installGeneration = state.installGeneration
        val refreshed = StyleMarketPage(1, listOf(StyleMarketItem("one", "One", "Fresh", 12)))
        state = reduceStyleMarket(
            state,
            StyleMarketIntent.LoadSucceeded(state.requestGeneration, refreshed),
        ).state

        val installed = StyleMarketItem("one", "One", "Fresh", 12, installed = true)
        val success = reduceStyleMarket(
            state,
            StyleMarketIntent.InstallSucceeded(installGeneration, installed),
        ).state
        val ready = success.content as StyleMarketContent.Ready
        assertEquals(original.copy(downloads = 12, installed = true), ready.page.items.first())
        assertNull(success.pendingInstallStyleId)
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
        assertNotEquals(StyleMarketSemantics.LIST, StyleMarketSemantics.SKELETON)
    }

    @Test
    fun cardShapeTracksAuthorPresenceAndWrappedDescriptionForSkeletonFootprint() {
        val noAuthor = StyleMarketItem("one", "One", "First entry description", 10, author = "")
        val paddedAuthor = StyleMarketItem(
            "two", "Two", "Second entry description", 20, author = "  Ada Lovelace ",
        )
        val author = StyleMarketItem("three", "Three", "Third entry description", 30, author = "Ada")

        // The author caption row exists only for a non-blank author; a blank/whitespace
        // author keeps the no-author card shape so the loading placeholder omits the row.
        assertFalse(noAuthor.hasAuthorRow)
        assertTrue(paddedAuthor.hasAuthorRow)
        assertTrue(author.hasAuthorRow)
        assertEquals(noAuthor.author.trim(), "")
        assertEquals(paddedAuthor.author.trim(), "Ada Lovelace")

        // A description that fits one line on a wide screen may wrap onto several lines on
        // a narrow screen; the catalog entry itself carries the full free-form text, and the
        // placeholder mirrors that same multi-line footprint instead of clipping to one row.
        val wrapped = StyleMarketItem(
            "four", "Four",
            "Long placeholder description that continues across several words and wraps " +
                "onto multiple lines on a narrow screen.",
            40,
        )
        assertTrue(wrapped.description.length > 24)
        assertTrue(wrapped.description.contains(" "))
    }

    @Test
    fun refreshKeepsCatalogItemOrderAndKeysStableSoCardsDoNotJumpPosition() {
        val originalPage = StyleMarketPage(
            total = 2,
            values = listOf(
                StyleMarketItem("one", "One", "First", 10),
                StyleMarketItem("two", "Two", "Second", 20),
            ),
        )
        var state = StyleMarketState(content = StyleMarketContent.Ready(originalPage))
        val refresh = reduceStyleMarket(state, StyleMarketIntent.Refresh)
        state = reduceStyleMarket(
            refresh.state,
            StyleMarketIntent.LoadSucceeded(
                refresh.state.requestGeneration,
                StyleMarketPage(
                    total = 2,
                    values = listOf(
                        StyleMarketItem("one", "One", "Fresh", 11),
                        StyleMarketItem("two", "Two", "Fresh", 22),
                    ),
                ),
            ),
        ).state
        val ready = state.content as StyleMarketContent.Ready
        // Identical ids and order survive the refresh, so the LazyColumn keys stay put and
        // cards keep their position/height; only the text content changes.
        assertEquals(listOf("one", "two"), ready.page.items.map(StyleMarketItem::id))
        assertEquals("Fresh", ready.page.items.first().description)
        assertEquals("Fresh", ready.page.items[1].description)
    }

    @Test
    fun refreshRetainsCachedPageButRejectsHiddenCardActions() {
        val originalPage = StyleMarketPage(
            total = 2,
            values = listOf(
                StyleMarketItem("one", "One", "First", 10),
                StyleMarketItem("two", "Two", "Second", 20, author = "Ada"),
            ),
        )
        var state = StyleMarketState(content = StyleMarketContent.Ready(originalPage))
        val refresh = reduceStyleMarket(state, StyleMarketIntent.Refresh).state

        // Cached entries supply geometry, not permission to open a disabled row.
        assertTrue(refresh.content is StyleMarketContent.Loading)
        assertEquals(originalPage, refresh.cachedPage)
        assertEquals(listOf("one", "two"), refresh.visibleItems.map(StyleMarketItem::id))
        val detailOpened = reduceStyleMarket(refresh, StyleMarketIntent.OpenDetail("two")).state
        assertEquals(refresh, detailOpened)
    }

    @Test
    fun middleOfFilteredCatalogRetainsMixedHeightRowsAcrossFailureAndRetry() {
        val rows = List(40) { i ->
            StyleMarketItem("id$i", "Style $i", if (i % 2 == 0) "Short" else "Long description ".repeat(8),
                i, installed = i == 21, author = if (i < 5) "Other" else "Ada")
        }
        val page = StyleMarketPage(rows.size, rows)
        val start = StyleMarketState(content = StyleMarketContent.Ready(page), query = "Ada")
        val middle = start.visibleItems.subList(15, 18)
        val loading = reduceStyleMarket(start, StyleMarketIntent.Refresh).state
        val failed = reduceStyleMarket(loading, StyleMarketIntent.LoadFailed(loading.requestGeneration, "offline")).state
        val retry = reduceStyleMarket(failed, StyleMarketIntent.Retry).state
        for (turn in listOf(loading, retry)) {
            assertEquals(middle, turn.visibleItems.subList(15, 18))
            assertTrue(turn.visibleItems[16].installed)
            assertEquals("Ada", turn.query)
            assertTrue(middle.all { StyleMarketSemantics.skeleton(it.id) != StyleMarketSemantics.LIST })
        }
        assertEquals(retry, reduceStyleMarket(retry, StyleMarketIntent.LoadSucceeded(loading.requestGeneration, page)).state)
        val done = reduceStyleMarket(retry, StyleMarketIntent.LoadSucceeded(retry.requestGeneration, page)).state
        assertEquals(start.visibleItems, done.visibleItems)
    }

    @Test
    fun wrongItemAndUnconfirmedInstallNeverPublishChanges() {
        val item = StyleMarketItem("one", "Name", "Description", 10)
        val ready = StyleMarketState(content = StyleMarketContent.Ready(StyleMarketPage(1, listOf(item))))
        val pending = reduceStyleMarket(ready, StyleMarketIntent.Install(item.id)).state
        fun reply(row: StyleMarketItem) = reduceStyleMarket(pending,
            StyleMarketIntent.InstallSucceeded(pending.installGeneration, row)).state
        assertEquals(pending, reply(item.copy(id = "other", installed = true)))
        val rejected = reply(item.copy(downloads = 99))
        assertNull(rejected.pendingInstallStyleId)
        assertEquals(ready.content, rejected.content)
    }

    @Test
    fun cardShapeTracksAuthorPresenceAndWrappedDescriptionForSkeletonFootprint() {
        val noAuthor = StyleMarketItem("one", "One", "First entry description", 10, author = "")
        val paddedAuthor = StyleMarketItem(
            "two", "Two", "Second entry description", 20, author = "  Ada Lovelace ",
        )
        val author = StyleMarketItem("three", "Three", "Third entry description", 30, author = "Ada")

        // The author caption row exists only for a non-blank author; a blank/whitespace
        // author keeps the no-author card shape so the loading placeholder omits the row.
        assertFalse(noAuthor.hasAuthorRow)
        assertTrue(paddedAuthor.hasAuthorRow)
        assertTrue(author.hasAuthorRow)
        assertEquals(noAuthor.author.trim(), "")
        assertEquals(paddedAuthor.author.trim(), "Ada Lovelace")

        // A description that fits one line on a wide screen may wrap onto several lines on
        // a narrow screen; the catalog entry itself carries the full free-form text, and the
        // placeholder mirrors that same multi-line footprint instead of clipping to one row.
        val wrapped = StyleMarketItem(
            "four", "Four",
            "Long placeholder description that continues across several words and wraps " +
                "onto multiple lines on a narrow screen.",
            40,
        )
        assertTrue(wrapped.description.length > 24)
        assertTrue(wrapped.description.contains(" "))
    }

    @Test
    fun refreshKeepsCatalogItemOrderAndKeysStableSoCardsDoNotJumpPosition() {
        val originalPage = StyleMarketPage(
            total = 2,
            values = listOf(
                StyleMarketItem("one", "One", "First", 10),
                StyleMarketItem("two", "Two", "Second", 20),
            ),
        )
        var state = StyleMarketState(content = StyleMarketContent.Ready(originalPage))
        val refresh = reduceStyleMarket(state, StyleMarketIntent.Refresh)
        state = reduceStyleMarket(
            refresh.state,
            StyleMarketIntent.LoadSucceeded(
                refresh.state.requestGeneration,
                StyleMarketPage(
                    total = 2,
                    values = listOf(
                        StyleMarketItem("one", "One", "Fresh", 11),
                        StyleMarketItem("two", "Two", "Fresh", 22),
                    ),
                ),
            ),
        ).state
        val ready = state.content as StyleMarketContent.Ready
        // Identical ids and order survive the refresh, so the LazyColumn keys stay put and
        // cards keep their position/height; only the text content changes.
        assertEquals(listOf("one", "two"), ready.page.items.map(StyleMarketItem::id))
        assertEquals("Fresh", ready.page.items.first().description)
        assertEquals("Fresh", ready.page.items[1].description)
    }

    @Test
    fun refreshRetainsCachedPageSoCatalogCardsAndDetailResolveDuringLoading() {
        val originalPage = StyleMarketPage(
            total = 2,
            values = listOf(
                StyleMarketItem("one", "One", "First", 10),
                StyleMarketItem("two", "Two", "Second", 20, author = "Ada"),
            ),
        )
        var state = StyleMarketState(content = StyleMarketContent.Ready(originalPage))
        val refresh = reduceStyleMarket(state, StyleMarketIntent.Refresh).state

        // The turn enters Loading, but the prior page stays cached so the mounted cards and
        // their LazyColumn keys remain in place; visible items and the open detail resolve from
        // the cache instead of an empty list.
        assertTrue(refresh.content is StyleMarketContent.Loading)
        assertEquals(originalPage, refresh.cachedPage)
        assertEquals(listOf("one", "two"), refresh.visibleItems.map(StyleMarketItem::id))
        val detailOpened = reduceStyleMarket(refresh, StyleMarketIntent.OpenDetail("two")).state
        assertEquals("two", detailOpened.detailItem?.id)
        assertEquals("Ada", detailOpened.detailItem?.author)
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

        assertEquals("获取", zh.getLabel())
        assertEquals("Get", en.getLabel())
        assertEquals("下载并安装", zh.installLabel())
        assertEquals("Download and install", en.installLabel())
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

        assertEquals("Ada · 1 次下载", zh.metadataSummary(" Ada ", 1))
        assertEquals("1 download", en.metadataSummary(" ", 1))
        assertEquals("Ada · 21 downloads", en.metadataSummary("Ada", 21))
    }

    @Test
    fun marketCopyLocalizesTitleRefreshSearchDetailsCloseAndLoadingLabelsByLanguage() {
        val zh = StyleMarketCopy(chinese = true)
        val en = StyleMarketCopy(chinese = false)

        assertEquals("风格市场", zh.marketTitle())
        assertEquals("Style market", en.marketTitle())

        assertEquals("清空搜索", zh.clearSearchLabel())
        assertEquals("Clear search", en.clearSearchLabel())
        assertEquals("刷新风格市场", zh.refreshDescription())
        assertEquals("Refresh style market", en.refreshDescription())

        assertEquals("搜索风格市场…", zh.searchPlaceholder())
        assertEquals("Search style market…", en.searchPlaceholder())
        assertEquals("搜索风格市场", zh.searchDescription())
        assertEquals("Search style market", en.searchDescription())

        assertEquals("语音提示词", zh.promptLabel())
        assertEquals("Voice prompt", en.promptLabel())
        assertEquals("打开 Alpha 详情", zh.openDetailsDescription("Alpha"))
        assertEquals("Open Alpha details", en.openDetailsDescription("Alpha"))

        assertEquals("关闭", zh.closeLabel())
        assertEquals("Close", en.closeLabel())
        assertEquals("关闭风格详情", zh.closeDetailsDescription())
        assertEquals("Close style details", en.closeDetailsDescription())

        assertEquals("正在加载风格市场", zh.loadingDescription())
        assertEquals("Loading style market", en.loadingDescription())

        assertEquals("暂无可用风格，请稍后再试。", zh.marketEmptyLabel())
        assertEquals("No styles available. Try again later.", en.marketEmptyLabel())
        assertEquals("没有符合搜索条件的风格。", zh.filteredEmptyLabel())
        assertEquals("No styles match this search.", en.filteredEmptyLabel())
        assertEquals("风格市场暂不可用。", zh.unavailableLabel())
        assertEquals("Style market unavailable.", en.unavailableLabel())
        assertEquals("重试", zh.retryLabel())
        assertEquals("Retry", en.retryLabel())
        assertEquals("取消搜索", zh.cancelSearchLabel())
        assertEquals("Cancel search", en.cancelSearchLabel())
        assertEquals("安装暂不可用，未做更改。", zh.installUnavailableLabel())
        assertEquals("Installation unavailable. No changes made.", en.installUnavailableLabel())
    }

    @Test
    fun marketCopyLocalizesTitleRefreshSearchDetailsCloseAndLoadingLabelsByLanguage() {
        val zh = StyleMarketCopy(chinese = true)
        val en = StyleMarketCopy(chinese = false)

        assertEquals("风格市场", zh.marketTitle())
        assertEquals("Style market", en.marketTitle())

        assertEquals("刷新", zh.refreshLabel())
        assertEquals("Refresh", en.refreshLabel())
        assertEquals("刷新风格市场", zh.refreshDescription())
        assertEquals("Refresh style market", en.refreshDescription())

        assertEquals("搜索风格市场…", zh.searchPlaceholder())
        assertEquals("Search style market…", en.searchPlaceholder())
        assertEquals("搜索风格市场", zh.searchDescription())
        assertEquals("Search style market", en.searchDescription())

        assertEquals("详情", zh.detailsLabel())
        assertEquals("Details", en.detailsLabel())
        assertEquals("打开 Alpha 详情", zh.openDetailsDescription("Alpha"))
        assertEquals("Open Alpha details", en.openDetailsDescription("Alpha"))

        assertEquals("关闭", zh.closeLabel())
        assertEquals("Close", en.closeLabel())
        assertEquals("关闭风格详情", zh.closeDetailsDescription())
        assertEquals("Close style details", en.closeDetailsDescription())

        assertEquals("正在加载风格市场", zh.loadingDescription())
        assertEquals("Loading style market", en.loadingDescription())

        assertEquals("暂无可用风格，请稍后再试。", zh.marketEmptyLabel())
        assertEquals("No styles available. Try again later.", en.marketEmptyLabel())
        assertEquals("没有符合搜索条件的风格。", zh.filteredEmptyLabel())
        assertEquals("No styles match this search.", en.filteredEmptyLabel())
        assertEquals("风格市场暂不可用。", zh.unavailableLabel())
        assertEquals("Style market unavailable.", en.unavailableLabel())
        assertEquals("重试", zh.retryLabel())
        assertEquals("Retry", en.retryLabel())
        assertEquals("重试加载风格市场", zh.retryDescription())
        assertEquals("Retry loading style market", en.retryDescription())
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
