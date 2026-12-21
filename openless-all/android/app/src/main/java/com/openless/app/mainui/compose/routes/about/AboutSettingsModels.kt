package com.openless.app.mainui.compose.routes.about

import androidx.compose.runtime.Immutable

/**
 * Destinations under the "Help & about" group of the settings root (Issue #74).
 *
 * The Compose candidate presents these as typed in-app pages. External platform
 * actions (system settings, mail composition, third-party listings) stay with
 * native owners; this enum only names the presentation destination.
 */
enum class AboutSettingsEntry(
    /** Visible localized destination title shown on the button and in the search row. */
    val title: String,
    /** English identity retained so English-language search terms still match the destination. */
    val englishTitle: String,
    val routeKey: String,
) {
    Help("帮助中心", "Help", "help"),
    ReleaseNotes("版本说明", "Release notes", "release-notes"),
    Privacy("隐私与数据", "Privacy", "privacy"),
    Licenses("开源许可", "Open source licenses", "licenses");

    companion object {
        fun fromRouteKey(value: String): AboutSettingsEntry? =
            entries.firstOrNull { it.routeKey.equals(value.trim(), ignoreCase = true) }
    }
}

/**
 * Static copy for a help card. Titles and bodies mirror the approved wireframe
 * (`renderHelpScreen`); this file holds presentation data only, no capability.
 */
@Immutable
data class HelpTopic(
    val id: String,
    val title: String,
    val body: String,
) {
    init {
        require(id.isNotBlank()) { "Help topic id must not be blank" }
        require(title.isNotBlank()) { "Help topic title must not be blank" }
        require(body.isNotBlank()) { "Help topic body must not be blank" }
    }

    companion object {
        /** Three help cards: keyboard enable, style & translation, history & dictionary. */
        val topics: List<HelpTopic> = listOf(
            HelpTopic(
                id = "keyboard",
                title = "键盘与完全访问",
                body = "在系统设置 → 通用 → 键盘中添加 OpenLess，然后在输入框长按地球键切换。基础中文和英文打字不需要完全访问；共享偏好和语音控制需要。",
            ),
            HelpTopic(
                id = "style-and-translation",
                title = "风格、翻译与帮写",
                body = "在风格库查看、导入或安装市场风格，从详情选择使用。翻译和帮写需要先配置支持的文字模型；帮写结果预览后确认插入。",
            ),
            HelpTopic(
                id = "history-and-dictionary",
                title = "历史与词典",
                body = "历史可查看、复制原文和处理结果；配置文字模型后可重新润色预览。已确认并启用的词条可在允许完全访问后共享给中文输入词典。",
            ),
        )
    }
}

/** A third-party acknowledgment entry shown on the licenses page. */
@Immutable
data class LicenseAcknowledgment(
    val name: String,
    val license: String,
) {
    init {
        require(name.isNotBlank()) { "License acknowledgment name must not be blank" }
        require(license.isNotBlank()) { "License acknowledgment license must not be blank" }
    }
}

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

    /** Clickable detail targets for the license/protocol entries; text fetch stays native-owned. */
    val details: List<LicenseDetail>
        get() = acknowledgments.map { LicenseDetail(it.name, it.license) } +
            libraries.map { LicenseDetail(it, "Open source notice") }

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
         * [reader] returns a non-blank body; a missing/blank body and an unrecorded target both
         * reach [Failed] with a retryable message. Retry re-invokes the reader instead of reusing
         * a constant placeholder.
         *
         * Full dependency license clauses and packaged NOTICE/LICENSE body text remain owned by the
         * native packaging seam; this resolver does not fetch over the network and does not invent
         * missing license terms.
         */
        fun resolve(
            target: LicenseDetail,
            attributions: LicenseAttributions,
            reader: LicenseTextReader,
        ): LicenseDetailLoad {
            val recorded = attributions.details.firstOrNull {
                it.name.equals(target.name, ignoreCase = true) &&
                    it.license.equals(target.license, ignoreCase = true)
            }
            if (recorded == null) {
                return Failed(
                    "License notice for ${target.name} is supplied by the packaged NOTICE/LICENSE seam " +
                        "and could not be loaded. Retry, or check the packaged third-party notices.",
                )
            }
            val body = reader.read(recorded)?.trim().orEmpty()
            return if (body.isBlank()) {
                Failed(
                    "Packaged license notice for ${recorded.name} is missing or blank. Retry, or check " +
                        "the packaged third-party notices.",
                )
            } else {
                Ready("${recorded.name}\nLicense: ${recorded.license}\n\n$body")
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
                    "隐私政策正文尚未打包到本版本；当前版本不提供政策协议正文。",
                    retryable = false,
                )
            } else {
                Ready("Privacy policy\n\n$body")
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
        /**
         * Placeholder used by the Compose candidate until a build-time Gradle adapter
         * supplies the packaged `versionName`. Kept explicit so the UI can distinguish
         * "no version resolved yet" from a real release string.
         */
        const val UNRESOLVED_VERSION = "Version unavailable"

        const val VERSION_SOURCE_GRADLE_VERSION_NAME =
            "Packaged versionName from app/build.gradle.kts (openlessVersionName property, " +
                "else app/package.json version)"

        val unresolved: AboutVersionInfo = AboutVersionInfo(
            versionLabel = UNRESOLVED_VERSION,
            source = VERSION_SOURCE_GRADLE_VERSION_NAME,
        )

        /**
         * Real packaged version bound at the assembly layer from the generated `BuildConfig.VERSION_NAME`;
         * the release notes page and the root entry list share this single value so they cannot drift.
         */
        fun fromBuildConfig(): AboutVersionInfo = AboutVersionInfo(
            versionLabel = com.openless.app.BuildConfig.VERSION_NAME,
            source = VERSION_SOURCE_GRADLE_VERSION_NAME,
        )
    }
}
