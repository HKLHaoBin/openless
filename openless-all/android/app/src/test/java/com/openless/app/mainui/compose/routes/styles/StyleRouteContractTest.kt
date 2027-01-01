package com.openless.app.mainui.compose.routes.styles

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleRouteContractTest {
    @Test
    fun staleLoadCannotReplaceTheCurrentStyleRouteGeneration() {
        val initial = StyleRouteState.initial()
        val started = reduceStyleRoute(initial, StyleRouteIntent.Refresh)
        val current = started.state.requestGeneration
        val stale = reduceStyleRoute(
            started.state,
            StyleRouteIntent.LoadSucceeded(0L, page("stale")),
        )
        assertEquals(started.state, stale.state)

        val ready = reduceStyleRoute(
            started.state,
            StyleRouteIntent.LoadSucceeded(current, page("clean")),
        ).state
        assertEquals("clean", (ready.content as StyleRouteContent.Ready).page.items.single().id)
    }

    @Test
    fun neitherBuiltInNorUserStyleRemovalMayReachAnEffect() {
        val state = StyleRouteState(
            content = StyleRouteContent.Ready(
                StyleRoutePage(2, listOf(item("builtin.raw", removable = false), item("clean"))),
            ),
            editMode = true,
        )
        assertEquals(StyleRouteReduction(state), reduceStyleRoute(state, StyleRouteIntent.RequestRemoveStyle("builtin.raw")))
        val rejected = reduceStyleRoute(state, StyleRouteIntent.RequestRemoveStyle("clean"))
        assertNull(rejected.effect)
        assertEquals(STYLE_ROUTE_REMOVAL_UNAVAILABLE, rejected.state.selectionNotice)
        assertEquals(state.content, rejected.state.content)
    }

    private fun row(id: String, kind: String = "imported", active: Boolean = false) = JSONObject()
        .put("id", id).put("name", "Name").put("description", "description").put("enabled", true)
        .put("kind", kind).put("active", active)

    @Test
    fun nativeBuiltInStyleIdsRemainProtectedWithoutProtectingUserStyles() {
        listOf(
            "builtin.raw",
            "builtin.light",
            "builtin.structured",
            "builtin.formal",
            "openless.intent-reconstruction",
        ).forEach { id ->
            assertFalse(StyleReadProjection.decode(JSONArray().put(row(id, "builtin"))).items.single().removable)
        }
        val page = StyleReadProjection.decode(JSONArray().put(row("builtin.custom")).put(row("new", "builtin")))
        assertTrue(page.items.first().removable)
        assertFalse(page.items.last().removable)
    }

    @Test
    fun nativeStyleIdentityIsPreservedBeyondDisplayTextLimit() {
        val id = "style-${"x".repeat(STYLE_ROUTE_MAX_ERROR_LENGTH + 1)}"

        assertEquals(id, StyleReadProjection.decode(JSONArray().put(row(id))).items.single().id)
    }

    @Test
    fun routeSourceUsesOwnedSearchAndReservesDockTailWithoutPlatformAccess() {
        val source = locateRouteRoot().resolve("styles/StyleRoute.kt").readText()
        assertTrue(source.contains("OpenLessSearchField"))
        assertTrue(source.contains("dockClearance"))
        assertTrue(source.contains("StyleRouteSemantics.DOCK_CLEARANCE"))
        assertTrue(!source.contains("android.content.Context"))
        assertTrue(!source.contains("JNI"))
    }

    @Test
    fun nativeActiveFlagOwnsTheActiveStyleIdentity() {
        val payload = JSONArray().put(row("builtin.raw", "builtin", true)).put(row("custom.one"))
        val page = StyleReadProjection.decode(payload)

        assertEquals(listOf(true, false), page.items.map { it.active })
        val loaded = reduceStyleRoute(
            StyleRouteState.initial(),
            StyleRouteIntent.LoadSucceeded(0L, page),
        ).state
        assertEquals("builtin.raw", loaded.activeStyleId)
        val restore = StyleRouteIntent.Restore("", true, "custom.one")
        assertNull(reduceStyleRoute(StyleRouteState.initial(), restore).state.activeStyleId)
        assertEquals("builtin.raw", reduceStyleRoute(loaded, restore).state.activeStyleId)
    }

    @Test
    fun missingNativeActiveFlagNeverClaimsAnActiveStyle() {
        val payload = JSONArray().put(row("builtin.raw", "builtin").apply { remove("active") })
        val intent = StyleReadProjection.result(0L, runCatching { StyleReadProjection.decode(payload) })
        val failed = reduceStyleRoute(StyleRouteState.initial(), intent).state
        assertEquals(StyleRouteContent.Error(StyleReadFailure.MISSING), failed.content)
        assertNull(failed.activeStyleId)
    }

    @Test
    fun selectingAStyleFailsClosedWithoutAnActivationPort() {
        val page = StyleRoutePage(
            2,
            listOf(
                StyleRouteItem(id = "builtin.raw", name = "Raw", description = "", enabled = true, active = true),
                StyleRouteItem(id = "custom.one", name = "Custom", description = "", enabled = true),
            ),
        )
        val loaded = reduceStyleRoute(
            StyleRouteState.initial(),
            StyleRouteIntent.LoadSucceeded(0L, page),
        ).state

        val rejected = reduceStyleRoute(loaded, StyleRouteIntent.SelectStyle("custom.one"))
        assertEquals("builtin.raw", rejected.state.activeStyleId)
        assertEquals(STYLE_ROUTE_SELECTION_UNAVAILABLE, rejected.state.selectionNotice)
        assertNull(rejected.effect)

        // A direct attempt to deactivate the current pack is also rejected.
        assertEquals(rejected, reduceStyleRoute(loaded, StyleRouteIntent.SelectStyle("builtin.raw")))
        // Unknown identities stay silent no-ops.
        assertEquals(loaded, reduceStyleRoute(loaded, StyleRouteIntent.SelectStyle("missing")).state)
    }

    @Test
    fun routeRendersTheFailClosedSelectionNotice() {
        val source = locateRouteRoot().resolve("styles/StyleRoute.kt").readText()
        assertTrue(source.contains("state.selectionNotice?.let"))
        assertTrue(source.contains("StyleRouteSemantics.NOTICE"))
    }

    @Test
    fun unavailableRemovalPreservesTheLoadedPageAndUsesNoticeFeedback() {
        val page = StyleRoutePage(2, listOf(item("builtin.raw"), item("clean")))
        val loaded = reduceStyleRoute(
            StyleRouteState.initial(),
            StyleRouteIntent.LoadSucceeded(0L, page),
        ).state
        assertEquals(StyleRouteContent.Ready(page), loaded.content)

        val rejected = reduceStyleRoute(loaded, StyleRouteIntent.RemovalUnavailable("clean"))
        assertEquals(loaded.content, rejected.state.content)
        assertEquals(loaded.activeStyleId, rejected.state.activeStyleId)
        assertEquals(STYLE_ROUTE_REMOVAL_UNAVAILABLE, rejected.state.selectionNotice)
        assertNull(rejected.effect)
        assertTrue(rejected.state.content !is StyleRouteContent.Error)
    }

    @Test
    fun importRequestPreservesReadyAndEmptyStateWithoutAnEffect() {
        val readyPage = StyleRoutePage(
            2,
            listOf(
                StyleRouteItem("active.one", "Active", "", enabled = true, active = true),
                StyleRouteItem("custom.one", "Custom", "", enabled = true),
            ),
        )
        val ready = reduceStyleRoute(
            StyleRouteState.initial(),
            StyleRouteIntent.LoadSucceeded(0L, readyPage),
        ).state
        val rejectedReady = reduceStyleRoute(ready, StyleRouteIntent.RequestImport)
        assertEquals(ready.content, rejectedReady.state.content)
        assertEquals(ready.activeStyleId, rejectedReady.state.activeStyleId)
        assertEquals(STYLE_ROUTE_IMPORT_UNAVAILABLE, rejectedReady.state.selectionNotice)
        assertNull(rejectedReady.effect)

        val empty = StyleRouteState(content = StyleRouteContent.Empty(2))
        val rejectedEmpty = reduceStyleRoute(empty, StyleRouteIntent.RequestImport)
        assertEquals(empty.content, rejectedEmpty.state.content)
        assertEquals(STYLE_ROUTE_IMPORT_UNAVAILABLE, rejectedEmpty.state.selectionNotice)
        assertNull(rejectedEmpty.effect)
    }

    @Test fun editingOnlyRejectsVisibleUserRowsAndNeverChangesTheNativeSnapshot() {
        val page = StyleReadProjection.decode(JSONArray()
            .put(row("builtin.raw", kind = "imported", active = true))
            .put(row("system", kind = "builtin"))
            .put(row("builtin.custom")))
        val loaded = StyleRouteState(content = StyleRouteContent.Ready(page), query = "Name")
        val notice = reduceStyleRoute(loaded, StyleRouteIntent.RequestImport).state
        val editing = reduceStyleRoute(notice, StyleRouteIntent.ToggleEdit)
        assertEquals(StyleRouteReduction(loaded.copy(editMode = true)), editing)
        for (intent in listOf(
            StyleRouteIntent.RequestImport, StyleRouteIntent.SelectStyle("builtin.custom"),
            StyleRouteIntent.RequestRemoveStyle("builtin.raw"), StyleRouteIntent.RequestRemoveStyle("system"),
            StyleRouteIntent.RequestRemoveStyle("missing"), StyleRouteIntent.RemovalUnavailable("system"),
        )) assertEquals(editing, reduceStyleRoute(editing.state, intent))

        val remove = StyleRouteIntent.RequestRemoveStyle("builtin.custom")
        val filtered = editing.state.copy(query = "no match")
        assertEquals(StyleRouteReduction(filtered), reduceStyleRoute(filtered, remove))
        assertEquals(StyleRouteReduction(loaded), reduceStyleRoute(loaded, remove))
        val rejected = reduceStyleRoute(editing.state, remove)
        assertEquals(StyleRouteReduction(editing.state.copy(selectionNotice = STYLE_ROUTE_REMOVAL_UNAVAILABLE)), rejected)
        assertEquals("builtin.raw", rejected.state.activeStyleId)
        assertEquals(StyleRouteReduction(loaded), reduceStyleRoute(rejected.state, StyleRouteIntent.ToggleEdit))
    }

    @Test fun coveredOrUnloadedToolbarCannotEnterEditOrPublishImportFeedback() {
        val loaded = StyleRouteState(content = StyleRouteContent.Ready(page("one")))
        val covered = reduceStyleRoute(loaded, StyleRouteIntent.Open("one", loaded.requestGeneration)).state
        assertEquals("one", covered.detail?.id)
        for (state in listOf(covered, StyleRouteState.initial(),
            StyleRouteState(content = StyleRouteContent.Error(StyleReadFailure.TRANSPORT)))) {
            assertEquals(StyleRouteReduction(state), reduceStyleRoute(state, StyleRouteIntent.ToggleEdit))
            assertEquals(StyleRouteReduction(state), reduceStyleRoute(state, StyleRouteIntent.RequestImport))
        }
        val restored = StyleRouteState(editMode = true)
        assertEquals(StyleRouteReduction(StyleRouteState.initial()), reduceStyleRoute(restored, StyleRouteIntent.ToggleEdit))
    }

    @Test fun hostBackClosesReaderWhileCoveredToolbarStaysGated() {
        val editing = StyleRouteState(editMode = true, content = StyleRouteContent.Ready(page("one")))
        val covered = reduceStyleRoute(editing, StyleRouteIntent.Open("one", editing.requestGeneration)).state
        val session = checkNotNull(covered.reader).session
        assertEquals(StyleRouteReduction(editing), reduceStyleRoute(covered, StyleRouteIntent.Close(session)))
        assertEquals(StyleRouteReduction(covered), reduceStyleRoute(covered, StyleRouteIntent.ToggleEdit))

        val assembly = locateRouteRoot().parent.resolve("assembly/PrimaryAssembly.kt").readText()
        val back = assembly.substringAfter("val dismiss = when {").substringBefore("if (dismiss != null)")
        assertTrue(back.indexOf("state.style.reader != null") < back.indexOf("state.style.editMode"))
        assertTrue(back.contains("StyleRouteIntent.Close(state.style.reader.session)"))
        assertTrue(back.contains("StyleRouteIntent.ToggleEdit"))
    }

    @Test fun sliceNoticesAndLoadFailuresResolveByEffectiveLanguage() {
        assertEquals(
            "当前原生切片无法切换活动风格；未做任何更改。",
            styleRouteNoticeCopy(STYLE_ROUTE_SELECTION_UNAVAILABLE, true),
        )
        assertEquals(
            STYLE_ROUTE_SELECTION_UNAVAILABLE,
            styleRouteNoticeCopy(STYLE_ROUTE_SELECTION_UNAVAILABLE, false),
        )
        assertEquals(
            "当前原生切片无法移除风格；未做任何更改。",
            styleRouteNoticeCopy(STYLE_ROUTE_REMOVAL_UNAVAILABLE, true),
        )
        assertEquals(
            STYLE_ROUTE_REMOVAL_UNAVAILABLE,
            styleRouteNoticeCopy(STYLE_ROUTE_REMOVAL_UNAVAILABLE, false),
        )
        assertEquals("当前原生切片无法导入风格包；未做任何更改。", styleRouteNoticeCopy(STYLE_ROUTE_IMPORT_UNAVAILABLE, true))
        assertEquals(STYLE_ROUTE_IMPORT_UNAVAILABLE, styleRouteNoticeCopy(STYLE_ROUTE_IMPORT_UNAVAILABLE, false))
        assertNull(styleRouteNoticeCopy(null, true))
        // Unknown notices and reasons keep their verbatim diagnostic text.
        assertEquals("unknown slice detail", styleRouteNoticeCopy("unknown slice detail", true))

        assertEquals("风格响应无效。", styleRouteReasonCopy("Invalid style response", true))
        assertEquals("Invalid style response", styleRouteReasonCopy("Invalid style response", false))
        assertEquals("Invalid style response", styleRouteReasonCopy("Invalid style response.", false))
        assertEquals("风格响应无效。", styleRouteReasonCopy("Invalid style response.", true))
        // An unrecognized engineering diagnostic falls back to a generic localized
        // failure body instead of leaking the raw native detail into the notice.
        assertEquals("本地操作失败。", styleRouteReasonCopy("native detail", true))
        assertEquals("A local operation failed.", styleRouteReasonCopy("native detail", false))
        assertEquals("风格响应无效。", styleRouteReasonCopy("", true))
        assertEquals("Invalid style response", styleRouteReasonCopy("", false))
        assertEquals("本地列表数据无效。", styleRouteReasonCopy("Invalid native list", true))
        assertEquals("The local list data is invalid.", styleRouteReasonCopy("Invalid native list", false))
        assertEquals("本地设置快照无效。", styleRouteReasonCopy("Invalid settings snapshot", true))
        assertEquals("The local settings snapshot is invalid.", styleRouteReasonCopy("Invalid settings snapshot", false))
    }

    @Test
    fun productionRouteReadsTheFullArrayAndSubmitsCopiesOnlyThroughTheActivity() {
        val compose = locateRouteRoot().parent
        val shell = compose.resolve("host/ComposeMochiShell.kt").readText()
        assertTrue(shell.substringAfter("private fun PrimaryContent(").contains("StyleRoute("))
        val activity = compose.parent.parent.resolve("MainActivity.kt").readText()
            .substringAfter("private fun dispatchComposeStyleEffect(").substringBefore("private fun dispatchComposeSettingsEffect(")
        assertTrue(activity.contains("\"list_style_packs\", decode = StyleReadProjection::decode"))
        assertTrue(activity.contains("StyleReadProjection.result(effect.generation, result)"))
        assertTrue(activity.contains("submitStyleCopy(host.state.style, effect)"))
        assertEquals(1, activity.split("clipboard.setPrimaryClip(").size - 1)
        assertFalse(activity.contains("getPrimaryClip"))
        val route = compose.resolve("routes/styles/StyleRoute.kt").readText()
        assertTrue(route.contains("OpenLessStyleCard("))
        assertTrue(route.contains("StyleRouteIntent.Open(item.id, state.requestGeneration)"))
        assertFalse(route.contains("StyleRouteIntent.SelectStyle("))
        assertFalse(route.contains("StyleRouteIntent.RequestRemoveStyle("))
    }

    private fun item(id: String, removable: Boolean = true) = StyleRouteItem(
        id = id,
        name = id,
        description = "description",
        enabled = true,
        removable = removable,
    )

    private fun page(id: String) = StyleRoutePage(1, listOf(item(id)))

    private fun locateRouteRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/routes") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate route source root from $cwd")
    }
}
