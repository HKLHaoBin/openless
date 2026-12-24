package com.openless.app.mainui.compose.routes.about

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.screens.MainUiCopy

/**
 * Destinations under the "Help & about" group of the settings root (Issue #74).
 *
 * The Compose candidate presents these as typed in-app pages. External platform
 * actions (system settings, mail composition, third-party listings) stay with
 * native owners; this enum only names the presentation destination.
 */
enum class AboutSettingsEntry(
    /** Visible Chinese destination title shown on the button and in the search row. */
    val titleZh: String,
    /** Visible English destination title; shown instead of [titleZh] when the UI language is English. */
    val titleEn: String,
    /** English identity retained so English-language search terms still match the destination. */
    val englishTitle: String,
    val routeKey: String,
) {
    Help("帮助中心", "Help center", "Help center", "help"),
    ReleaseNotes("发布日志", "Release notes", "Release notes", "release-notes"),
    Privacy("权限与数据", "Privacy & data", "Privacy & data", "privacy"),
    Licenses("开源许可", "Open source licenses", "Open source licenses", "licenses");

    /** Resolves the visible title and semantics label for the effective UI language. */
    val title: String
        get() = MainUiCopy().text(titleZh, titleEn)

    companion object {
        fun fromRouteKey(value: String): AboutSettingsEntry? =
            entries.firstOrNull { it.routeKey.equals(value.trim(), ignoreCase = true) }
    }
}

/**
 * Static copy for a help card. Titles and bodies mirror the approved wireframe
 * (`renderHelpScreen`); this file holds presentation data only, no capability.
 * Both Chinese and English strings are stored per card so the visible title/body
 * and the accessibility description follow the effective UI language together.
 */
@Immutable
data class HelpTopic(
    val id: String,
    val titleZh: String,
    val titleEn: String,
    val bodyZh: String,
    val bodyEn: String,
) {
    init {
        require(id.isNotBlank()) { "Help topic id must not be blank" }
        require(titleZh.isNotBlank() && titleEn.isNotBlank()) { "Help topic title must not be blank" }
        require(bodyZh.isNotBlank() && bodyEn.isNotBlank()) { "Help topic body must not be blank" }
    }

    /** Visible title and semantics label resolved for the effective UI language. */
    val title: String
        get() = MainUiCopy().text(titleZh, titleEn)

    /** Visible body and semantics description resolved for the effective UI language. */
    val body: String
        get() = MainUiCopy().text(bodyZh, bodyEn)

    companion object {
        /** Three help cards: keyboard enable, style & translation, history & dictionary. */
        val topics: List<HelpTopic> = listOf(
            HelpTopic(
                id = "keyboard",
                titleZh = "键盘启用与默认输入法",
                titleEn = "Enabling the keyboard and setting it as default",
                bodyZh = "在系统设置的「语言与输入法」中启用 OpenLess 键盘；返回任意输入框后，在输入法选择列表中将 OpenLess 选为当前默认键盘。Android 输入法不存在 iOS 的「完全访问」开关，普通打字、候选词与本机词典共享不需要额外授权；语音、联网翻译等能力所需的麦克风等权限在系统权限面板中单独授予。",
                bodyEn = "Enable the OpenLess keyboard in system settings under “Languages & input”; after returning to any text field, select OpenLess as the current default keyboard from the input-method list. Android input methods have no iOS-style “Full Access” switch, so ordinary typing, candidate words and the on-device dictionary need no extra authorization; permissions such as the microphone required for voice and online translation are granted separately in the system permission panel.",
            ),
            HelpTopic(
                id = "style-and-translation",
                titleZh = "风格、翻译与帮写",
                titleEn = "Styles, translation and writing assistance",
                bodyZh = "在风格库查看、导入或安装市场风格，从详情选择使用。翻译和帮写需要先配置支持的文字模型；帮写结果预览后确认插入。",
                bodyEn = "Browse, import or install marketplace styles in the style library and choose one from its detail screen. Translation and writing assistance require a supported text model to be configured first; confirm insertion after previewing the assisted result.",
            ),
            HelpTopic(
                id = "history-and-dictionary",
                titleZh = "历史与词典",
                titleEn = "History and dictionary",
                bodyZh = "历史可查看、复制原文和处理结果；配置文字模型后可重新润色预览。已确认并启用的词条保存在本机词典；共享给其他输入场景时按系统应用间数据共享规则处理，不依赖输入法的额外开关授权。",
                bodyEn = "History lets you view and copy the original text and processed results; after a text model is configured, a polished preview can be regenerated. Confirmed and enabled entries are saved in the on-device dictionary; sharing them with other input scenarios follows the system's inter-app data-sharing rules and does not rely on an extra input-method switch.",
            ),
        )
    }
}

/** A third-party acknowledgment entry shown on the licenses page. */
@Immutable
data class LicenseAcknowledgment(
    val name: String,
    /** Verifiable license identifier declared by the packaged third-party notice (e.g. "MIT"). */
    val license: String,
) {
    init {
        require(name.isNotBlank()) { "License acknowledgment name must not be blank" }
        require(license.isNotBlank()) { "License acknowledgment license must not be blank" }
    }
}

/**
 * Sentinel license type reserved for third-party components whose packaged notice does not declare
 * an identifier the Compose seam can verify. It is an attribution-only marker, NOT a license
 * identifier: it must never be rendered as a "License: …" detail field. The detail pane shows the
 * localized attribution notice for such entries instead.
 */
internal const val UNDECLARED_LICENSE_TYPE = "undeclared"

/**
 * Static license attribution list. Contents follow the approved wireframe
 * (`renderLicenseScreen`). Real license texts and dependency notices live in
 * the app's packaged NOTICE / LICENSE resources; this contract only publishes
 * names and license identifiers for the attribution list.
 */
@Immutable
data class LicenseAttributions(
    val acknowledgments: List<LicenseAcknowledgment>,
    val libraries: List<String>,
) {
    init {
        require(acknowledgments.all { it.name.isNotBlank() && it.license.isNotBlank() }) {
            "Every acknowledgment needs a name and license"
        }
        require(libraries.all { it.isNotBlank() }) { "Library names must not be blank" }
    }

    val allNonEmpty: Boolean
        get() = acknowledgments.isNotEmpty() && libraries.isNotEmpty()

    /**
     * Clickable detail targets for the license/protocol entries; text fetch stays native-owned.
     * Acknowledgments carry the verified packaged license identifier. Library rows carry a
     * declared identifier only when the packaged NOTICE/LICENSE notice verifies one; otherwise
     * they use [UNDECLARED_LICENSE_TYPE] instead of a fabricated English notice string, and the
     * detail resolver renders a localized attribution notice for those rows rather than treating
     * the marker as a license identifier (review 6444747813 item 2; review 6448271822 item 2).
     */
    val details: List<LicenseDetail>
        get() = acknowledgments.map { LicenseDetail(it.name, it.license) } +
            libraries.map { name -> LicenseDetail(name, declaredLibraryLicense(name)) }

    /**
     * Verified packaged-declared license identifiers for third-party library rows.
     *
     * MaterialKolor material-color-utilities 4.1.1 declares MIT: `NOTICE.txt` line 17 references
     * `LICENSE-MaterialKolor.txt`, whose first line is the MIT License header. Rows without a
     * verifiable packaged declaration keep [UNDECLARED_LICENSE_TYPE] as an attribution-only marker
     * until the native NOTICE seam ships their clauses; identifiers are never synthesized here.
     */
    internal val declaredLibraryLicenses: Map<String, String> = mapOf(
        "MaterialKolor" to "MIT",
    )

    private fun declaredLibraryLicense(name: String): String =
        declaredLibraryLicenses[name] ?: UNDECLARED_LICENSE_TYPE

    companion object {
        val current: LicenseAttributions = LicenseAttributions(
            acknowledgments = listOf(
                LicenseAcknowledgment("Dictus iOS", "MIT"),
                LicenseAcknowledgment("ios-keyboard-dictation", "MIT"),
            ),
            libraries = listOf(
                "sherpa-onnx", "onnxruntime", "librime", "rime-ice",
                "SymSpell", "pinyin-simp", "marisa-trie",
                "yaml-cpp", "leveldb", "opencc", "rapidjson",
                "MaterialKolor",
            ),
        )
    }
}

/** A selectable license/protocol entry shown on the detail pane (#74). */
@Immutable
data class LicenseDetail(
    val name: String,
    val license: String,
) {
    init {
        require(name.isNotBlank()) { "License detail name must not be blank" }
        require(license.isNotBlank()) { "License detail license must not be blank" }
    }

    val textKey: String get() = name.trim().lowercase()
}

/** Load state for the license detail pane. Text arrives through the packaged NOTICE/LICENSE seam. */
@Immutable
sealed interface LicenseDetailLoad {
    data object Loading : LicenseDetailLoad

    data class Ready(val text: String) : LicenseDetailLoad {
        init {
            require(text.isNotBlank()) { "License detail text must not be blank" }
        }
    }

    data class Failed(val message: String, val retryable: Boolean = true) : LicenseDetailLoad {
        init {
            require(message.isNotBlank()) { "License failure message must not be blank" }
        }
    }

    /**
     * Reads the packaged NOTICE/LICENSE body for a recorded attribution target, or the packaged
     * privacy policy body for the policy target. The reader seam returns the resolved text or null
     * when the packaged resource is missing, blank or cannot be opened; Compose never synthesizes
     * license clauses or policy wording from the attribution record alone.
     *
     * Declared as a direct nested member of [LicenseDetailLoad] so production and test code can
     * resolve the same qualified path `LicenseDetailLoad.LicenseTextReader`.
     */
    fun interface LicenseTextReader {
        fun read(target: LicenseDetail): String?
    }

    companion object {
        /** Stable target representing the packaged privacy policy page (not a license attribution). */
        val PrivacyPolicyTarget: LicenseDetail = LicenseDetail("Privacy policy", "Data-handling policy")

        /**
         * Resolves a selectable license/protocol target against the attribution records already
         * published in this repository. A recorded target reaches [Ready] only after the supplied
         * [reader] returns a non-blank body. A recorded attribution with no packaged source seam
         * reaches [Failed] marked non-retryable: no retry can recover a source that the native
         * NOTICE/LICENSE seam has not shipped. A reader that opens a real packaged source but
         * returns a blank or unopenable body reaches [Failed] marked retryable, so a transient
         * read failure still offers retry.
         *
         * Full dependency license clauses and packaged NOTICE/LICENSE body text remain owned by the
         * native packaging seam; this resolver does not fetch over the network and does not invent
         * missing license terms.
         */
        fun resolve(
            target: LicenseDetail,
            attributions: LicenseAttributions,
            reader: LicenseTextReader,
            packagedSource: (LicenseDetail) -> Boolean,
        ): LicenseDetailLoad {
            val recorded = attributions.details.firstOrNull {
                it.name.equals(target.name, ignoreCase = true) &&
                    it.license.equals(target.license, ignoreCase = true)
            }
            if (recorded == null) {
                return Failed(
                    MainUiCopy().text(
                        "未在归属说明中登记 ${target.name} 的许可；条款由打包的 NOTICE/LICENSE 文件提供，当前无法加载。请重试或检查打包的第三方声明。",
                        "The license notice for ${target.name} is not listed in the acknowledgments; its clauses are supplied by the packaged NOTICE/LICENSE files and could not be loaded. Retry, or check the packaged third-party notices.",
                    ),
                )
            }
            if (!packagedSource(recorded)) {
                // This attribution has no shipped packaged source; the entry stays listed with its real
                // ownership, but a retry button cannot recover an absent seam, so failure is non-retryable.
                return Failed(
                    MainUiCopy().text(
                        "本版本未打包 ${recorded.name} 的许可声明；其条款在打包的 NOTICE/LICENSE 文件可用时由打包层提供。",
                        "No packaged license notice for ${recorded.name} ships in this build; its clauses are supplied by the packaged NOTICE/LICENSE files when available.",
                    ),
                    retryable = false,
                )
            }
            val body = reader.read(recorded)?.trim().orEmpty()
            return if (body.isBlank()) {
                Failed(
                    MainUiCopy().text(
                        "打包的 ${recorded.name} 许可声明无法读取。请重试或检查打包的第三方声明。",
                        "The packaged license notice for ${recorded.name} could not be read. Retry, or check the packaged third-party notices.",
                    ),
                )
            } else {
                // Only acknowledgments with a packaged-declared identifier render a "License:"
                // field. Undeclared-type rows are attribution-only: show the localized attribution
                // notice instead of inserting the marker as a license label (review item 2).
                if (recorded.license == UNDECLARED_LICENSE_TYPE) {
                    val attributionLabel = MainUiCopy().text("归属说明", "Acknowledgments")
                    Ready("${recorded.name}\n$attributionLabel\n\n$body")
                } else {
                    val licenseLabel = MainUiCopy().text("许可", "License")
                    Ready("${recorded.name}\n$licenseLabel: ${recorded.license}\n\n$body")
                }
            }
        }

        /**
         * Resolves the privacy policy body through its own packaged policy reader. Unlike license
         * targets the policy page is not an attribution record, so it must not be gated by the
         * third-party attribution table: a packaged non-blank body reaches [Ready]; a missing,
         * blank or unopenable body reaches [Failed] marked non-retryable. No packaged policy source
         * ships yet, so a retry would keep re-invoking an empty reader and cannot recover; the UI
         * therefore shows the unavailable notice without an invalid retry button.
         */
        fun resolvePrivacy(reader: LicenseTextReader): LicenseDetailLoad {
            val body = reader.read(PrivacyPolicyTarget)?.trim().orEmpty()
            return if (body.isBlank()) {
                Failed(
                    MainUiCopy().text(
                        "隐私政策正文尚未打包到本版本；当前版本不提供政策协议正文。",
                        "The privacy policy body has not been packaged in this build; this version does not ship the policy text.",
                    ),
                    retryable = false,
                )
            } else {
                val policyLabel = MainUiCopy().text("隐私政策", "Privacy policy")
                Ready("$policyLabel\n\n$body")
            }
        }
    }
}

/**
 * Version display value for the About page.
 *
 * Production source-of-truth: the packaged `versionName` from `app/build.gradle.kts`,
 * which resolves the `openlessVersionName` Gradle property and otherwise falls back
 * to `app/package.json` `version` (currently `2.0.3-Beta.4`). That Gradle value is
 * only available at build time, so this contract keeps a guarded placeholder for the
 * Compose candidate instead of inventing a release version. `OpenLessBuildInfo.VERSION`
 * (`kotlin/OpenLessBuildInfo.kt`, `"1.79"`) is the debug-build bump marker documented
 * in its own KDoc; it is NOT the app release version and must not be promoted here.
 */
@Immutable
data class AboutVersionInfo(
    val versionLabel: String,
    val source: String,
) {
    init {
        require(versionLabel.isNotBlank()) { "Version label must not be blank" }
        require(source.isNotBlank()) { "Version source must not be blank" }
    }

    companion object {
        const val VERSION_SOURCE_GRADLE_VERSION_NAME =
            "Packaged versionName from app/build.gradle.kts (openlessVersionName property, " +
                "else app/package.json version)"

        /**
         * Unavailable-state label resolved for the current UI language. A missing or blank packaged
         * `versionName` falls back to this notice; a real release string keeps its raw value
         * unchanged, including internal spaces, and no version number is fabricated.
         */
        fun unavailableLabel(): String =
            MainUiCopy().text("版本不可用", "Version unavailable")

        /**
         * Placeholder instance used by the Compose candidate until a build-time Gradle adapter
         * supplies the packaged `versionName`. Kept explicit so the UI can distinguish
         * "no version resolved yet" from a real release string; its label follows the active locale.
         */
        fun unresolved(): AboutVersionInfo = AboutVersionInfo(
            versionLabel = unavailableLabel(),
            source = VERSION_SOURCE_GRADLE_VERSION_NAME,
        )

        /**
         * Testable raw-string normalization seam shared with [fromBuildConfig]: an empty or
         * whitespace-only packaged versionName resolves to the localized [unresolved] fallback,
         * while a real release string keeps its raw label verbatim.
         */
        internal fun fromRawVersionName(raw: String?): AboutVersionInfo =
            if (raw.isNullOrBlank()) unresolved() else AboutVersionInfo(
                versionLabel = raw,
                source = VERSION_SOURCE_GRADLE_VERSION_NAME,
            )

        /**
         * Real packaged version bound at the assembly layer from the generated `BuildConfig.VERSION_NAME`;
         * the release notes page and the root entry list share this single value so they cannot drift.
         *
         * A missing property already falls back to `package.json` in `app/build.gradle.kts`, but an
         * explicitly provided pure-whitespace `openlessVersionName` reaches `BuildConfig.VERSION_NAME`
         * as blank. Such a value cannot satisfy the [AboutVersionInfo] non-blank `require`, so the
         * factory normalizes an empty or whitespace-only string to the [unresolved] fallback
         * instead of throwing at assembly time.
         */
        fun fromBuildConfig(): AboutVersionInfo =
            fromRawVersionName(com.openless.app.BuildConfig.VERSION_NAME)
    }
}
