package com.yosikou.hagemashi

import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONArray
import org.json.JSONObject

internal data class Persona(val id: String, val name: String, val prompt: String, val defaultContent: Boolean? = null)
internal val builtInPersonaIds = setOf("friend", "numbers", "companion")
internal enum class NoticeSlot { MORNING, EVENING }
internal data class SlotSetting(val enabled: Boolean, val time: LocalTime)
internal data class AppSettings(val goal: String? = null, val goalDate: LocalDate? = null, val maintaining: Boolean = false,
    val modelId: String? = null, val personas: List<Persona>, val personaId: String = "friend", val supplement: String = "",
    val morning: SlotSetting = SlotSetting(false, LocalTime.of(9,0)), val evening: SlotSetting = SlotSetting(false, LocalTime.of(20,0)),
    val automaticGeneration: Boolean = false, val testAnswerId: String? = null, val reservationVersion: Long = 0,
    val morningVersion: Long = 0, val eveningVersion: Long = 0, val goalCycle: Long = 0, val weightUnit: WeightUnit = WeightUnit.KG, val language: AppLanguage = AppLanguage.SYSTEM, val resumeRequired:Boolean=false, val resumeMorning:Boolean=false, val resumeEvening:Boolean=false, val resumeAutomatic:Boolean=false, val consentControlsVersion:Int=0, val consentShownVersion:Int=0, val consentAcceptedVersion:Int=0,
    val goalDirection: GoalDirection? = null, val milestoneStep: MilestoneStep = MilestoneStep.ONE, val theme: AppTheme = AppTheme.SOFT,
    val provider: AiProvider = AiProvider.CHATGPT, val apiModel: String? = null, val consentProvider: AiProvider? = null) {
    fun persona(): Persona = personas.single { it.id == personaId }
    fun slot(slot: NoticeSlot): SlotSetting = if(slot == NoticeSlot.MORNING) morning else evening
    fun version(slot: NoticeSlot): Long = if(slot == NoticeSlot.MORNING) morningVersion else eveningVersion
    fun withSlot(slot: NoticeSlot, value: SlotSetting): AppSettings = if(slot == NoticeSlot.MORNING) copy(morning=value) else copy(evening=value)
    fun validTimes(): Boolean = !morning.enabled || !evening.enabled || morning.time < evening.time
    fun deletePersona(id: String): AppSettings {
        require(id !in builtInPersonaIds)
        return copy(personas = personas.filterNot { it.id == id }, personaId = if (personaId == id) "friend" else personaId)
    }
}
internal fun goalNeedsReset(cfg: AppSettings, today: LocalDate): Boolean = cfg.goal != null && !cfg.maintaining && cfg.goalDate?.isBefore(today) == true
internal fun nextSettings(old: AppSettings, changed: AppSettings, today: LocalDate = LocalDate.now()): AppSettings {
    require(changed.validTimes())
    val targetChanged = old.testAnswerId != changed.testAnswerId || old.automaticGeneration != changed.automaticGeneration
    val resetChanged = goalNeedsReset(old,today) != goalNeedsReset(changed,today)
    val m = old.morning != changed.morning || targetChanged || resetChanged
    val e = old.evening != changed.evening || targetChanged || resetChanged
    return changed.copy(reservationVersion = old.reservationVersion + if(m || e) 1 else 0,
        morningVersion = old.morningVersion + if(m) 1 else 0, eveningVersion = old.eveningVersion + if(e) 1 else 0,
        goalCycle = old.goalCycle + if(goalNeedsReset(old,today) && !goalNeedsReset(changed,today)) 1 else 0)
}
internal fun encodeSettings(value: AppSettings): JSONObject = JSONObject().put("schema", 2)
    .put("goal", value.goal ?: JSONObject.NULL).put("goalDate", value.goalDate?.toString() ?: JSONObject.NULL)
    .put("consentControlsVersion",value.consentControlsVersion).put("consentShownVersion",value.consentShownVersion).put("consentAcceptedVersion",value.consentAcceptedVersion)
    .put("resumeRequired",value.resumeRequired).put("resumeMorning",value.resumeMorning).put("resumeEvening",value.resumeEvening).put("resumeAutomatic",value.resumeAutomatic)
    .put("language", value.language.name).put("weightUnit", value.weightUnit.name).put("maintaining", value.maintaining).put("modelId", value.modelId ?: JSONObject.NULL)
    .put("personas", JSONArray().also { a -> value.personas.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("prompt", it.prompt).put("defaultContent", it.defaultContent ?: JSONObject.NULL)) } })
    .put("personaId", value.personaId).put("supplement", value.supplement)
    .put("morningEnabled", value.morning.enabled).put("morningTime", value.morning.time.toString())
    .put("eveningEnabled", value.evening.enabled).put("eveningTime", value.evening.time.toString())
    .put("morningVersion", value.morningVersion).put("eveningVersion", value.eveningVersion).put("goalCycle", value.goalCycle).put("testAnswerId", value.testAnswerId ?: JSONObject.NULL)
    .put("automaticGeneration",value.automaticGeneration).put("reservationVersion", value.reservationVersion)
    .put("goalDirection", value.goalDirection?.name ?: JSONObject.NULL).put("milestoneStep", value.milestoneStep.name).put("theme", value.theme.name)
    .put("provider", value.provider.name).put("apiModel", value.apiModel ?: JSONObject.NULL).put("consentProvider", value.consentProvider?.name ?: JSONObject.NULL)
internal fun decodeSettings(json: JSONObject, defaults: List<Persona>): AppSettings {
    if (!json.has("schema")) { require(json.keys().asSequence().toSet() == setOf("host")); return AppSettings(personas = defaults) }
    require(json.getInt("schema") in 1..2)
    val array = json.getJSONArray("personas")
    val personas = (0 until array.length()).map { i -> array.getJSONObject(i).let { Persona(it.getString("id"), it.getString("name"), it.getString("prompt"), if(it.isNull("defaultContent"))null else it.getBoolean("defaultContent")) } }
    require(personas.map { it.id }.distinct().size == personas.size && personas.map { it.id }.containsAll(builtInPersonaIds))
    require(personas.all { it.name.isNotBlank() && it.prompt.isNotBlank() })
    val selected = json.getString("personaId"); require(personas.any { it.id == selected })
    val goal = json.optString("goal").takeUnless { json.isNull("goal") || it.isEmpty() }
    require(goal == null || canonicalGoal(goal) == goal)
    val legacy = json.getInt("schema") == 1
    val morning = if(legacy) SlotSetting(json.optBoolean("notificationEnabled"), LocalTime.parse(json.getString("notificationTime")))
        else SlotSetting(json.getBoolean("morningEnabled"), LocalTime.parse(json.getString("morningTime")))
    val evening = if(legacy) SlotSetting(false, LocalTime.of(20,0))
        else SlotSetting(json.getBoolean("eveningEnabled"), LocalTime.parse(json.getString("eveningTime")))
    return AppSettings(consentControlsVersion=consentVersion(json,"consentControlsVersion"),consentShownVersion=consentVersion(json,"consentShownVersion"),consentAcceptedVersion=consentVersion(json,"consentAcceptedVersion"),resumeRequired=json.optBoolean("resumeRequired"),resumeMorning=json.optBoolean("resumeMorning"),resumeEvening=json.optBoolean("resumeEvening"),resumeAutomatic=json.optBoolean("resumeAutomatic"),language=runCatching { AppLanguage.valueOf(json.optString("language", "SYSTEM")) }.getOrDefault(AppLanguage.SYSTEM), weightUnit=runCatching { WeightUnit.valueOf(json.optString("weightUnit", "KG")) }.getOrDefault(WeightUnit.KG), goal=goal, goalDate=json.optString("goalDate").takeUnless { json.isNull("goalDate") || it.isEmpty() }?.let(LocalDate::parse),
        maintaining=json.optBoolean("maintaining"), modelId=json.optString("modelId").takeUnless { json.isNull("modelId") || it.isEmpty() },
        personas=personas, personaId=selected, supplement=json.optString("supplement"), morning=morning, evening=evening,
        automaticGeneration=json.optBoolean("automaticGeneration"), testAnswerId=json.optString("testAnswerId").takeUnless { json.isNull("testAnswerId") || it.isEmpty() }?.also { require(isAnswerId(it)) },
        reservationVersion=json.optLong("reservationVersion"), morningVersion=if(legacy) json.optLong("reservationVersion") else json.optLong("morningVersion"),
        eveningVersion=json.optLong("eveningVersion"), goalCycle=json.optLong("goalCycle"),
        goalDirection=json.optString("goalDirection").takeUnless { json.isNull("goalDirection") || it.isEmpty() }?.let { v -> runCatching { GoalDirection.valueOf(v) }.getOrNull() },
        milestoneStep=runCatching { MilestoneStep.valueOf(json.optString("milestoneStep", "ONE")) }.getOrDefault(MilestoneStep.ONE),
        theme=runCatching { AppTheme.valueOf(json.optString("theme", "SOFT")) }.getOrDefault(AppTheme.SOFT),
        // While API-key destinations are hidden, a stored API destination falls back to the ChatGPT account (its consent does not carry over).
        provider=runCatching { AiProvider.valueOf(json.optString("provider", "CHATGPT")) }.getOrDefault(AiProvider.CHATGPT).takeIf { API_PROVIDERS_ENABLED } ?: AiProvider.CHATGPT,
        apiModel=json.optString("apiModel").takeUnless { json.isNull("apiModel") || it.isEmpty() }?.takeIf(::validApiModel),
        consentProvider=json.optString("consentProvider").takeUnless { json.isNull("consentProvider") || it.isEmpty() }?.let { v -> runCatching { AiProvider.valueOf(v) }.getOrNull() }).also { require(it.validTimes()) }

}
internal enum class HomeAction { SET_GOAL, RESET_GOAL, CONNECT, SELECT_AGENT, GENERATE }
// The model used by the chosen destination: the ChatGPT account's model, or the API key's model.
internal fun activeModel(settings: AppSettings): String? = if (settings.provider == AiProvider.CHATGPT) settings.modelId else settings.apiModel
internal fun homeAction(settings: AppSettings, connected: Boolean, modelUnavailable: Boolean, today: LocalDate): HomeAction = when {
    settings.goal == null -> HomeAction.SET_GOAL
    !settings.maintaining && settings.goalDate?.isBefore(today) == true -> HomeAction.RESET_GOAL
    !connected -> HomeAction.CONNECT
    activeModel(settings) == null || modelUnavailable -> HomeAction.SELECT_AGENT
    else -> HomeAction.GENERATE
}

// Update only untouched built-ins. An edited name, whitespace or prompt preserves the whole persona.
internal fun upgradeDefaultPersonas(settings:AppSettings,previous:List<Persona>,current:List<Persona>):AppSettings {
    val updated=settings.personas.map{saved->
        val old=previous.find{it.id==saved.id}
        if(saved.id in builtInPersonaIds && old==saved)current.find{it.id==saved.id} ?: saved else saved
    }
    return if(updated==settings.personas)settings else settings.copy(personas=updated)
}

private fun consentVersion(json:JSONObject,key:String):Int {
    val raw=json.opt(key) ?: return 0
    return if(raw is Number && raw.toString().matches(Regex("[0-9]+")))raw.toString().toIntOrNull() ?: 0 else 0
}
