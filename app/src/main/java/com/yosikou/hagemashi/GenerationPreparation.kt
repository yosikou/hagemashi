package com.yosikou.hagemashi

import android.content.Context
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

internal data class PreparedGeneration(val review:ReviewedGeneration,val health:ReservationEvent)
internal suspend fun prepareGeneration(context:Context,settings:AppSettings,model:Model,kind:GenerationKind,
    now:Instant=Instant.now(),background:Boolean=false):PreparedGeneration {
    val app=languageContext(context,settings.language)
    val target=settings.goal?.let(::canonicalGoal) ?: throw Problem(Failure.POLICY)
    val zone=ZoneId.systemDefault()
    var status=ReservationEvent.HEALTH_READ
    val snapshot=try {
        if(Build.VERSION.SDK_INT<28 || HealthConnectClient.getSdkStatus(app)!=HealthConnectClient.SDK_AVAILABLE) {
            status=ReservationEvent.HEALTH_UNSUPPORTED
            emptyGenerationSnapshot(now,zone,kind,HealthReadStatus.ERROR)
        }else {
            val client=HealthConnectClient.getOrCreate(app)
            val supported=!background || client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND)==HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            val allowed=!background || HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in client.permissionController.getGrantedPermissions()
            if(!supported || !allowed) {
                status=if(supported)ReservationEvent.HEALTH_UNPERMITTED else ReservationEvent.HEALTH_UNSUPPORTED
                emptyGenerationSnapshot(now,zone,kind,if(supported)HealthReadStatus.PERMISSION_REQUIRED else HealthReadStatus.ERROR)
            }else HealthReader(HealthConnectSource(client)).read(now,zone,HealthReadPlan.GENERATION,kind).let {
                if(background && HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND !in client.permissionController.getGrantedPermissions()) {
                    status=ReservationEvent.HEALTH_UNPERMITTED
                    emptyGenerationSnapshot(now,zone,kind,HealthReadStatus.PERMISSION_REQUIRED)
                }else it
            }
        }
    }catch(e:CancellationException){throw e}catch(_:SecurityException){
        status=ReservationEvent.HEALTH_UNPERMITTED
        emptyGenerationSnapshot(now,zone,kind,HealthReadStatus.PERMISSION_REQUIRED)
    }catch(_:Exception){
        status=ReservationEvent.HEALTH_FAILED
        emptyGenerationSnapshot(now,zone,kind,HealthReadStatus.ERROR)
    }
    fun string(id: Int) = app.getString(id)
    val labels = HealthPromptLabels(
        string(R.string.manual_goal_format), string(R.string.manual_read_format), string(R.string.manual_period_format),
        string(R.string.manual_measurements), string(R.string.manual_steps), string(R.string.manual_sample_format),
        string(R.string.manual_day_format), string(R.string.manual_step_count), string(R.string.manual_missing_format), string(R.string.health_weight),
        string(R.string.health_body_fat), string(R.string.manual_kg), string(R.string.manual_percent),
        string(R.string.health_origin_unknown), string(R.string.manual_partial),
        mapOf(HealthReadStatus.PERMISSION_REQUIRED to string(R.string.manual_missing_permission),
            HealthReadStatus.NO_RECORDS to string(R.string.manual_missing_record),
            HealthReadStatus.ACCESS_DENIED to string(R.string.manual_missing_denied),
            HealthReadStatus.ERROR to string(R.string.manual_missing_error),
            HealthReadStatus.HAS_RECORDS to string(R.string.health_has_records)))
    // The morning message reads up to the end of yesterday, so it is judged as of yesterday (no "missed" before today's weigh-in).
    val today=now.atZone(zone).toLocalDate().let{if(kind==GenerationKind.MORNING)it.minusDays(1) else it}
    val stateBefore=runCatching{EncouragementStateStore(context).read()}.getOrNull()
    // Derived values (average, starting weight, situation) are only used when weight records were actually read this time.
    // With permission revoked or nothing read, nothing derived from earlier readings is sent.
    val weightSamples=snapshot.results.single{it.kind==HealthKind.WEIGHT}.let{r->if(r.status==HealthReadStatus.HAS_RECORDS)r.samples else emptyList()}
    val evaluated=stateBefore?.takeIf{weightSamples.isNotEmpty()}?.let{before->evaluateSituation(settings,weightSamples,zone,today,before)}
    val unit=settings.weightUnit
    val situationRule=evaluated?.let{e->when(e.situation){
        Situation.GOAL_REACHED->string(R.string.situation_goal_reached)
        Situation.HALFWAY->app.getString(R.string.situation_halfway,promptWeight(e.amountKg ?: 0.0,unit),unit.symbol)
        Situation.STEP->app.getString(R.string.situation_step,promptWeight(e.amountKg ?: 0.0,unit),unit.symbol)
        Situation.KEEP_STREAK->app.getString(R.string.situation_keep_streak,e.days)
        Situation.WELCOME_BACK->string(R.string.situation_welcome_back)
        Situation.PLATEAU->app.getString(R.string.situation_plateau,e.days)
        Situation.MISSED->app.getString(R.string.situation_missed,e.days)
        Situation.NONE->""
    }}.orEmpty()
    val directionRule=if(!settings.maintaining && (settings.goalDirection ?: evaluated?.summary?.direction)==GoalDirection.GAIN)string(R.string.goal_gain_prompt) else ""
    val selectedPersona = settings.persona()
    val persona = if(selectedPersona.defaultContent==true)defaultPersonas(app).single{it.id==selectedPersona.id} else selectedPersona
    val instructions = listOf(persona.prompt, settings.supplement,
        if (settings.maintaining) string(R.string.maintain_prompt) else "", directionRule, situationRule, string(R.string.manual_generation_rules), app.getString(R.string.output_language_rule,app.resources.configuration.locales[0].toLanguageTag()), app.getString(R.string.weight_generation_rule, settings.weightUnit.symbol), string(if(kind==GenerationKind.MORNING)R.string.morning_rules else R.string.manual_reflection_rules))
        .filter { it.isNotBlank() }.joinToString("\n")
    val input = healthGenerationInput(target, snapshot, zone, labels, settings.weightUnit) +
        (settings.goalDate?.let { "\n" + app.getString(R.string.goal_date_format, it.toString()) } ?: "") +
        (evaluated?.summary?.average?.let { "\n" + app.getString(R.string.summary_average_format, promptWeight(it,unit), unit.symbol) } ?: "") +
        (evaluated?.summary?.baseline?.let { "\n" + app.getString(R.string.summary_baseline_format, promptWeight(it,unit), unit.symbol) } ?: "")
    val frozen = ReviewedGeneration(model.slug, model.name, instructions, input,
        snapshot.results.any { it.samples.isNotEmpty() || it.steps != null || it.days.any { day -> day.value != null } }, persona.name,
        measurementRows(snapshot, target, settings.goalDate?.toString(), zone), kind, persona.prompt, settings.supplement, settings.weightUnit, string(R.string.notification_fallback),
        evaluated?.situation ?: Situation.NONE, stateBefore, evaluated?.next, settings.provider)
    if(status==ReservationEvent.HEALTH_READ)status=when {
        frozen.hasHealthData->ReservationEvent.HEALTH_READ
        snapshot.results.any{it.status==HealthReadStatus.ERROR}->ReservationEvent.HEALTH_FAILED
        snapshot.results.any{it.status in setOf(HealthReadStatus.PERMISSION_REQUIRED,HealthReadStatus.ACCESS_DENIED)}->ReservationEvent.HEALTH_UNPERMITTED
        else->ReservationEvent.HEALTH_EMPTY
    }
    return PreparedGeneration(frozen,status)
}
private suspend fun emptyGenerationSnapshot(now:Instant,zone:ZoneId,kind:GenerationKind,status:HealthReadStatus):HealthSnapshot {
    val empty=object:HealthDataSource {
        override suspend fun permissions()=emptySet<HealthKind>()
        override suspend fun samples(kind:HealthKind,window:HealthWindow):HealthPage=error("unreachable")
        override suspend fun steps(window:HealthWindow):HealthSteps?=error("unreachable")
    }
    return HealthReader(empty).read(now,zone,HealthReadPlan.GENERATION,kind).let{s->s.copy(results=s.results.map{it.copy(status=status)})}
}
