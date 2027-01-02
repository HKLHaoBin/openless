package com.openless.app.mainui.screens

import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

/** Immutable screen DTOs decoded by NativeRuntime workers, never View construction. */
data class NativeMainCapabilities(val commands: Set<String>, val voice: Boolean, val overlay: Boolean,
                                  val readyForDistribution: Boolean)
data class NativeHistoryRecord(val id: String, val createdAt: String, val raw: String, val finalText: String,
                               val hasAudio: Boolean?)
data class NativeVocabulary(val id: String, val phrase: String, val note: String, val enabled: Boolean)
data class NativeStyle(val id: String, val name: String, val description: String, val enabled: Boolean,
                       val active: Boolean = false)
data class NativeActivityDay(val date: String, val count: Long, val chars: Long, val durationMs: Long)
data class NativeChannel(val id: String, val name: String, val provider: String, val enabled: Boolean)
enum class NativeChannelAction { PREFER, TOGGLE_ENABLED, RENAME, DELETE }
data class NativeChannelCommand(val command:String,val args:JSONObject)
data class NativeSettings(val theme: String, val retentionDays: Int, val debugAudio: Boolean)
data class NativeSettingsSnapshot(val preferences:NativeSettings,val revision:Long)
data class NativeCredentialsStatus(val activeAsrProvider:String,val activeLlmProvider:String,val pipelineMode:String,val asrConfigured:Boolean,val llmConfigured:Boolean,val omniConfigured:Boolean)
data class NativeListPage<T>(val total: Int, val items: List<T>)
enum class NativeEnhancementCapabilityState { AVAILABLE, ABSENT, DISABLED, UNAVAILABLE, REJECTED, APPLIED, NOT_PROVEN }
enum class NativeEnhancementMutationStatus { APPLIED, FAILED, UNSUPPORTED, CANCELLED, CONFLICT, REJECTED }
private val enhancementProcessingStages = setOf(
    "acousticEchoCancellation", "noiseReduction", "dereverb", "equalizer", "amplifier", "agc", "vad",
)
private val enhancementAecModes = setOf("off", "light", "model")
private val enhancementNoiseReductionModes = setOf("off", "rnnoise", "purevox", "spectral")
private val enhancementDspKeys = setOf(
    "aecMode", "noiseReduction", "noiseStrength", "gainDb", "agcEnabled", "agcTarget", "agcAttack",
    "agcDecay", "vadEnabled", "vadThresholdDb", "dereverbLevel", "equalizerEnabled", "equalizerPreampDb",
    "equalizerBandsDb", "processingOrder", "androidAecEnabled", "androidNoiseSuppressionEnabled",
    "androidAgcEnabled",
)
private fun frozenEqualizerBands(values:List<Int>):List<Int> {
    val copy=Collections.unmodifiableList(values.toList())
    require(copy.size==10){"Enhancement EQ must have ten bands"}
    require(copy.all { it in -15..15 }){"Invalid EQ band"}
    return copy
}
private fun frozenProcessingOrder(values:List<String>):List<String> {
    val copy=Collections.unmodifiableList(values.toList())
    require(copy.size==7 && copy.toSet()==enhancementProcessingStages){"Invalid processing order"}
    return copy
}
class NativeEnhancementDsp(
    val aecMode:String,
    val noiseReduction:String,
    val noiseStrength:Int,
    val gainDb:Int,
    val agcEnabled:Boolean,
    val agcTarget:Int,
    val agcAttack:Int,
    val agcDecay:Int,
    val vadEnabled:Boolean,
    val vadThresholdDb:Int,
    val dereverbLevel:Int,
    val equalizerEnabled:Boolean,
    val equalizerPreampDb:Int,
    equalizerBandsDb:List<Int>,
    processingOrder:List<String>,
    val androidAecEnabled:Boolean,
    val androidNoiseSuppressionEnabled:Boolean,
    val androidAgcEnabled:Boolean,
) {
    val equalizerBandsDb:List<Int> = frozenEqualizerBands(equalizerBandsDb)
    val processingOrder:List<String> = frozenProcessingOrder(processingOrder)

    init {
        require(aecMode in enhancementAecModes){"Invalid AEC mode"}
        require(noiseReduction in enhancementNoiseReductionModes){"Invalid noise reduction"}
        require(noiseStrength in 0..100){"Invalid noise strength"}
        require(gainDb in -50..50){"Invalid gain"}
        require(agcTarget in 0..100){"Invalid AGC target"}
        require(agcAttack in 1..100){"Invalid AGC attack"}
        require(agcDecay in 1..100){"Invalid AGC decay"}
        require(vadThresholdDb in -100..0){"Invalid VAD threshold"}
        require(dereverbLevel in 0..100){"Invalid dereverb level"}
        require(equalizerPreampDb in -20..20){"Invalid EQ preamp"}
    }

    override fun equals(other:Any?):Boolean {
        if (this===other) return true
        if (other !is NativeEnhancementDsp) return false
        return aecMode==other.aecMode && noiseReduction==other.noiseReduction && noiseStrength==other.noiseStrength &&
            gainDb==other.gainDb && agcEnabled==other.agcEnabled && agcTarget==other.agcTarget &&
            agcAttack==other.agcAttack && agcDecay==other.agcDecay && vadEnabled==other.vadEnabled &&
            vadThresholdDb==other.vadThresholdDb && dereverbLevel==other.dereverbLevel &&
            equalizerEnabled==other.equalizerEnabled && equalizerPreampDb==other.equalizerPreampDb &&
            equalizerBandsDb==other.equalizerBandsDb && processingOrder==other.processingOrder &&
            androidAecEnabled==other.androidAecEnabled && androidNoiseSuppressionEnabled==other.androidNoiseSuppressionEnabled &&
            androidAgcEnabled==other.androidAgcEnabled
    }

    override fun hashCode():Int {
        var result=aecMode.hashCode()
        result=31*result+noiseReduction.hashCode();result=31*result+noiseStrength
        result=31*result+gainDb;result=31*result+(if(agcEnabled)1 else 0);result=31*result+agcTarget
        result=31*result+agcAttack;result=31*result+agcDecay;result=31*result+(if(vadEnabled)1 else 0)
        result=31*result+vadThresholdDb;result=31*result+dereverbLevel
        result=31*result+(if(equalizerEnabled)1 else 0);result=31*result+equalizerPreampDb
        result=31*result+equalizerBandsDb.hashCode();result=31*result+processingOrder.hashCode()
        result=31*result+(if(androidAecEnabled)1 else 0);result=31*result+(if(androidNoiseSuppressionEnabled)1 else 0)
        return 31*result+(if(androidAgcEnabled)1 else 0)
    }
}
data class NativeEnhancementConfig(val enabled:Boolean, val echoCancellationEnabled:Boolean, val dsp:NativeEnhancementDsp)
data class NativeEnhancementHardwareEffect(
    val requested:Boolean,
    val state:NativeEnhancementCapabilityState,
    val effectiveFrom:String,
    val evidence:String,
)
class NativeEnhancementSnapshot(
    val schemaVersion:Int,
    val revision:Long,
    val current:NativeEnhancementConfig,
    val defaults:NativeEnhancementConfig,
    val effectiveFrom:String,
    val softwareDsp:NativeEnhancementCapabilityState,
    hardwareEffects:Map<String,NativeEnhancementHardwareEffect>,
    val softwareDspEvidence:String = "",
) {
    val hardwareEffects:Map<String,NativeEnhancementHardwareEffect> =
        Collections.unmodifiableMap(hardwareEffects.toMap())

    override fun equals(other:Any?):Boolean {
        if (this===other) return true
        if (other !is NativeEnhancementSnapshot) return false
        return schemaVersion==other.schemaVersion && revision==other.revision && current==other.current &&
            defaults==other.defaults && effectiveFrom==other.effectiveFrom && softwareDsp==other.softwareDsp &&
            softwareDspEvidence==other.softwareDspEvidence &&
            hardwareEffects==other.hardwareEffects
    }

    override fun hashCode():Int {
        var result=schemaVersion
        result=31*result+revision.hashCode();result=31*result+current.hashCode();result=31*result+defaults.hashCode()
        result=31*result+effectiveFrom.hashCode();result=31*result+softwareDsp.hashCode()
        result=31*result+softwareDspEvidence.hashCode()
        return 31*result+hardwareEffects.hashCode()
    }
}
data class NativeEnhancementEdits(
    val enabled:Boolean? = null,
    val echoCancellationEnabled:Boolean? = null,
    val dsp:NativeEnhancementDsp? = null,
)
data class NativeEnhancementMutation(
    val status:NativeEnhancementMutationStatus,
    val snapshot:NativeEnhancementSnapshot?,
    val reason:String?,
    val revision:Long?,
)

object NativeScreenData {
    private fun integer(value:Any,key:String):Int {
        return when(value){
            is Int -> value
            is Long -> value.toInt().also { check(it.toLong()==value){"Invalid integer: $key"} }
            else -> error("Invalid integer: $key")
        }
    }
    private fun integer(o:JSONObject,key:String):Int = integer(o.get(key),key)
    private fun boolean(o:JSONObject,key:String):Boolean = o.get(key) as? Boolean
        ?: error("Invalid boolean: $key")
    private fun exactKeys(o:JSONObject,expected:Set<String>,label:String) {
        val actual=mutableSetOf<String>()
        val keys=o.keys()
        while(keys.hasNext()) actual += keys.next()
        check(actual==expected){"Invalid $label keys"}
    }
    private fun revision(o:JSONObject):Long {
        val value=o.get("revision")
        return when(value){
            is Int -> value.toLong()
            is Long -> value
            else -> error("Enhancement revision must be an integer")
        }.also { check(it>=0){"Invalid enhancement revision"} }
    }
    private fun capabilityState(value:String):NativeEnhancementCapabilityState = when(value){
        "available" -> NativeEnhancementCapabilityState.AVAILABLE
        "absent" -> NativeEnhancementCapabilityState.ABSENT
        "disabled" -> NativeEnhancementCapabilityState.DISABLED
        "unavailable" -> NativeEnhancementCapabilityState.UNAVAILABLE
        "rejected" -> NativeEnhancementCapabilityState.REJECTED
        "applied" -> NativeEnhancementCapabilityState.APPLIED
        "notProven" -> NativeEnhancementCapabilityState.NOT_PROVEN
        else -> error("Unknown enhancement capability state")
    }
    private fun enhancementDsp(o:JSONObject):NativeEnhancementDsp {
        exactKeys(o,enhancementDspKeys,"enhancement DSP")
        val bands=o.getJSONArray("equalizerBandsDb")
        check(bands.length()==10){"Enhancement EQ must have ten bands"}
        val order=o.getJSONArray("processingOrder")
        check(order.length()==7){"Enhancement processing order must have seven stages"}
        val aecMode=o.getString("aecMode")
        val noiseReduction=o.getString("noiseReduction")
        val noiseStrength=integer(o,"noiseStrength")
        val gainDb=integer(o,"gainDb")
        val agcTarget=integer(o,"agcTarget")
        val agcAttack=integer(o,"agcAttack")
        val agcDecay=integer(o,"agcDecay")
        val vadThresholdDb=integer(o,"vadThresholdDb")
        val dereverbLevel=integer(o,"dereverbLevel")
        val equalizerPreampDb=integer(o,"equalizerPreampDb")
        val bandsDb=(0 until bands.length()).map { integer(bands.get(it),"equalizerBandsDb[$it]") }
        val orderValues=(0 until order.length()).map { order.getString(it) }
        return NativeEnhancementDsp(
            aecMode, noiseReduction, noiseStrength, gainDb, boolean(o,"agcEnabled"), agcTarget,
            agcAttack, agcDecay, boolean(o,"vadEnabled"), vadThresholdDb, dereverbLevel,
            boolean(o,"equalizerEnabled"), equalizerPreampDb, bandsDb, orderValues, boolean(o,"androidAecEnabled"),
            boolean(o,"androidNoiseSuppressionEnabled"), boolean(o,"androidAgcEnabled"),
        )
    }
    private fun enhancementConfig(o:JSONObject):NativeEnhancementConfig = NativeEnhancementConfig(
        boolean(o,"enabled"), boolean(o,"echoCancellationEnabled"), enhancementDsp(o.getJSONObject("dsp")),
    )
    private fun enhancementDspJson(dsp:NativeEnhancementDsp):JSONObject = JSONObject()
        .put("aecMode",dsp.aecMode).put("noiseReduction",dsp.noiseReduction)
        .put("noiseStrength",dsp.noiseStrength).put("gainDb",dsp.gainDb)
        .put("agcEnabled",dsp.agcEnabled).put("agcTarget",dsp.agcTarget)
        .put("agcAttack",dsp.agcAttack).put("agcDecay",dsp.agcDecay)
        .put("vadEnabled",dsp.vadEnabled).put("vadThresholdDb",dsp.vadThresholdDb)
        .put("dereverbLevel",dsp.dereverbLevel).put("equalizerEnabled",dsp.equalizerEnabled)
        .put("equalizerPreampDb",dsp.equalizerPreampDb)
        .put("equalizerBandsDb",JSONArray(dsp.equalizerBandsDb))
        .put("processingOrder",JSONArray(dsp.processingOrder))
        .put("androidAecEnabled",dsp.androidAecEnabled)
        .put("androidNoiseSuppressionEnabled",dsp.androidNoiseSuppressionEnabled)
        .put("androidAgcEnabled",dsp.androidAgcEnabled)
    fun enhancementSnapshot(value:Any):NativeEnhancementSnapshot {
        val o=value as? JSONObject?:error("Invalid enhancement snapshot")
        val schemaVersion=integer(o,"schemaVersion")
        check(schemaVersion==1){"Unsupported enhancement snapshot"}
        val hardware=o.getJSONObject("hardwareEffects")
        val software=o.getJSONObject("softwareDsp")
        val effects=listOf("aec","noiseSuppression","agc").associateWith { key ->
            val effect=hardware.getJSONObject(key)
            key to NativeEnhancementHardwareEffect(
                boolean(effect,"requested"), capabilityState(effect.getString("state")),
                effect.getString("effectiveFrom"), effect.getString("evidence"),
            )
        }
        return NativeEnhancementSnapshot(
            schemaVersion, revision(o), enhancementConfig(o.getJSONObject("current")),
            enhancementConfig(o.getJSONObject("defaults")), o.getString("effectiveFrom"),
            capabilityState(software.getString("state")), effects, software.optString("evidence", ""),
        )
    }
    fun enhancementPatch(snapshot:NativeEnhancementSnapshot, edits:NativeEnhancementEdits):JSONObject {
        val patch=JSONObject()
        edits.enabled?.let { patch.put("enabled",it) }
        edits.echoCancellationEnabled?.let { patch.put("echoCancellationEnabled",it) }
        edits.dsp?.let { patch.put("dsp",enhancementDspJson(it)) }
        require(patch.length()>0){"Enhancement edit set cannot be empty"}
        return JSONObject().put("expectedRevision",snapshot.revision).put("edits",patch)
    }
    fun enhancementReset(snapshot:NativeEnhancementSnapshot):JSONObject =
        JSONObject().put("expectedRevision",snapshot.revision)
    fun enhancementMutation(value:Any):NativeEnhancementMutation {
        val o=value as? JSONObject?:error("Invalid enhancement mutation")
        val status=when(o.getString("status")){
            "applied" -> NativeEnhancementMutationStatus.APPLIED
            "failed" -> NativeEnhancementMutationStatus.FAILED
            "unsupported" -> NativeEnhancementMutationStatus.UNSUPPORTED
            "cancelled" -> NativeEnhancementMutationStatus.CANCELLED
            "conflict" -> NativeEnhancementMutationStatus.CONFLICT
            "rejected" -> NativeEnhancementMutationStatus.REJECTED
            else -> error("Unknown enhancement mutation status")
        }
        val snapshot=if(status==NativeEnhancementMutationStatus.APPLIED)
            enhancementSnapshot(o.getJSONObject("snapshot")) else null
        val revision=if(status==NativeEnhancementMutationStatus.CONFLICT) revision(o) else null
        return NativeEnhancementMutation(status,snapshot,if(o.isNull("reason"))null else o.optString("reason",null),revision)
    }
    fun capabilities(value: Any): NativeMainCapabilities {
        val o = value as? JSONObject ?: error("Invalid native capabilities")
        check(o.getString("contractVersion") == "2.0.0") { "Unsupported capability contract" }
        val commands = o.getJSONArray("supportedCommands")
        val platform = o.getJSONObject("platform")
        val status = o.getJSONObject("portStatus")
        return NativeMainCapabilities((0 until commands.length()).map { commands.getString(it) }.toSet(),
            platform.optBoolean("supportsInAppDictation", false), platform.optBoolean("supportsOverlay", false),
            status.optBoolean("readyForDistribution", false))
    }
    /** Bounded display only; never split a UTF-16 surrogate pair or alter stored text. */
    fun preview(text: String, maxCodePoints: Int = 200): String {
        require(maxCodePoints >= 0)
        val count = text.codePointCount(0, text.length)
        return if (count <= maxCodePoints) text else text.substring(0, text.offsetByCodePoints(0, maxCodePoints))
    }
    fun retainedCount(value: Any): Long {
        val n = value as? Number ?: error("Invalid retained history count")
        check(n.toLong() >= 0) { "Invalid retained history count" }; return n.toLong()
    }
    private fun <T> rows(value: Any, decode: (JSONObject) -> T): List<T> {
        val array = value as? JSONArray ?: error("Invalid native list")
        return (0 until array.length()).map { decode(array.getJSONObject(it)) }
    }
    private fun <T> bounded(value: Any, decode: (JSONObject) -> T): NativeListPage<T> {
        val array = value as? JSONArray ?: error("Invalid native list")
        return NativeListPage(array.length(), (0 until minOf(array.length(), 100)).map { decode(array.getJSONObject(it)) })
    }
    private fun optional(o: JSONObject, key: String): String = if (o.isNull(key)) "" else o.optString(key, "")
    fun history(value: Any): NativeListPage<NativeHistoryRecord> = bounded(value) { o ->
        NativeHistoryRecord(o.getString("id"), o.getString("createdAt"), o.getString("rawTranscript"),
            o.getString("finalText"), if (o.isNull("hasAudioRecording")) null else o.getBoolean("hasAudioRecording"))
    }
    fun historyPage(value: Any): NativeListPage<NativeHistoryRecord> {
        val o=value as? JSONObject ?: error("Invalid native history page")
        val total=o.getInt("total");check(total>=0){"Invalid history total"}
        val items=history(o.getJSONArray("items"))
        check(items.items.size<=100 && items.items.size<=total){"Invalid history page size"}
        return NativeListPage(total,items.items)
    }
    fun vocabulary(value: Any): NativeListPage<NativeVocabulary> = bounded(value) { o ->
        NativeVocabulary(o.getString("id"), o.getString("phrase"), optional(o, "note"), o.getBoolean("enabled"))
    }
    fun styles(value: Any): NativeListPage<NativeStyle> = bounded(value) { o ->
        NativeStyle(o.getString("id"), o.getString("name"), o.getString("description"), o.getBoolean("enabled"),
            // Core reports the active pack on every row of list_style_packs; absent means not active.
            o.optBoolean("active", false))
    }
    fun activity(value: Any): List<NativeActivityDay> = rows(value) { o ->
        NativeActivityDay(o.getString("date"), o.getLong("count"), o.getLong("chars"), o.getLong("durationMs"))
    }
    fun channels(value: Any): NativeListPage<NativeChannel> = bounded(value) { o ->
        NativeChannel(o.getString("id"), o.getString("name"), o.getString("providerType"), o.getBoolean("enabled"))
    }
    fun channelCommand(kind:String,channel:NativeChannel,action:NativeChannelAction,name:String?=null):NativeChannelCommand {
        require(kind in setOf("asr","llm")){"Unsupported channel kind"}
        require(channel.id.isNotBlank()){ "Missing channel identity" }
        check(channel.provider!="chatgpt_siwc"){"Login-bound channel actions are not connected"}
        val args=JSONObject().put("kind",kind).put("id",channel.id)
        return when(action){
            NativeChannelAction.PREFER->{
                check(channel.enabled){"Enable a channel before selecting it"}
                // Core reorders this known ID first and appends ALL other current
                // IDs. Never replace the list from a bounded/stale screen preview.
                NativeChannelCommand("reorder_channels",JSONObject().put("kind",kind).put("ids",JSONArray().put(channel.id)))
            }
            NativeChannelAction.TOGGLE_ENABLED->NativeChannelCommand("set_channel_enabled",args.put("enabled",!channel.enabled))
            NativeChannelAction.RENAME->{val value=name?.trim().orEmpty();require(value.isNotEmpty());NativeChannelCommand("rename_channel",args.put("name",value))}
            NativeChannelAction.DELETE->NativeChannelCommand("delete_channel",args)
        }
    }
    fun settings(value: Any): NativeSettings {
        val o = value as? JSONObject ?: error("Invalid preferences")
        return NativeSettings(o.getString("themeMode"), o.getInt("historyRetentionDays"), o.getBoolean("recordAudioForDebug"))
    }
    fun credentials(value: Any): NativeCredentialsStatus {
        val o=value as? JSONObject ?: error("Invalid credentials status")
        return NativeCredentialsStatus(o.getString("activeAsrProvider"),o.getString("activeLlmProvider"),o.getString("pipelineMode"),o.getBoolean("asrConfigured"),o.getBoolean("llmConfigured"),o.getBoolean("omniConfigured"))
    }
    fun settingsSnapshot(value:Any):NativeSettingsSnapshot {
        val o=value as? JSONObject?:error("Invalid settings snapshot")
        val revision=o.opt("revision")
        check(revision is Long || revision is Int){"Settings revision must be an integer"}
        val version=(revision as Number).toLong();check(version>=0){"Invalid settings revision"}
        val preferences=settings(o.getJSONObject("preferences"))
        check(preferences.retentionDays>=0){"Invalid history retention"}
        return NativeSettingsSnapshot(preferences,version)
    }
    fun retentionPatch(snapshot:NativeSettingsSnapshot,days:Int,debugAudio:Boolean):JSONObject {
        require(days>=0)
        val edits=JSONObject()
        if(days!=snapshot.preferences.retentionDays)edits.put("/historyRetentionDays",days)
        if(debugAudio!=snapshot.preferences.debugAudio)edits.put("/recordAudioForDebug",debugAudio)
        return JSONObject().put("edits",edits).put("expectedRevision",snapshot.revision)
    }
    fun completedMutation(value: Any): Boolean {
        check(value === JSONObject.NULL) { "Unexpected mutation reply" }; return true
    }
    fun createdVocabulary(value: Any): NativeVocabulary {
        val o = value as? JSONObject ?: error("Invalid created vocabulary")
        return NativeVocabulary(o.getString("id"), o.getString("phrase"), optional(o, "note"), o.getBoolean("enabled"))
    }
}

class MainUiCopy {
    private val chinese = java.util.Locale.getDefault().language.startsWith("zh")
    fun text(zh: String, en: String): String = if (chinese) zh else en
}
