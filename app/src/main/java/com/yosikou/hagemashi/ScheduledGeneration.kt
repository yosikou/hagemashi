package com.yosikou.hagemashi

import android.app.job.*
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import java.time.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

internal object ScheduledGeneration {
    private fun regularId(slot: NoticeSlot) = 70 + slot.ordinal
    // A stop callback for the cancelled regular job must not cancel the new expedited job's task.
    private fun expeditedId(slot: NoticeSlot) = 72 + slot.ordinal

    fun schedule(context: Context, plan: ReservationPlan, fromAlarm: Boolean = false) {
        val scheduler = requireNotNull(context.getSystemService(JobScheduler::class.java))
        val regularId = regularId(plan.slot)
        val expeditedId = expeditedId(plan.slot)
        val regular = scheduler.getPendingJob(regularId)
        val expedited = scheduler.getPendingJob(expeditedId)
        if (expedited?.extras.matches(plan) || ScheduledGenerationService.isRunning(expeditedId, plan)) return

        val promote = fromAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        if (ScheduledGenerationService.isRunning(regularId, plan) || (regular?.extras.matches(plan) && !promote)) return

        val extras = PersistableBundle().apply {
            putString("slot", plan.slot.name)
            putString("day", plan.day.toString())
            putLong("version", plan.version)
        }
        val component = ComponentName(context, ScheduledGenerationService::class.java)
        fun job(id: Int) = JobInfo.Builder(id, component)
            .setExtras(extras).setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setBackoffCriteria(300000, JobInfo.BACKOFF_POLICY_LINEAR)

        if (expedited != null) scheduler.cancel(expeditedId)
        val promoted = if (fromAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (regular != null) scheduler.cancel(regularId)
            try {
                scheduler.schedule(job(expeditedId).setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS
            } catch (_: IllegalStateException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
        } else false
        val accepted = promoted || scheduler.schedule(job(regularId)
            .setMinimumLatency(maxOf(0, Duration.between(Instant.now(), plan.at).toMillis()))
            .build()) == JobScheduler.RESULT_SUCCESS
        ReservationDiagnostics.record(context,
            if (accepted) ReservationEvent.JOB_ENQUEUED else ReservationEvent.JOB_ENQUEUE_FAILED,
            plan.slot, plan.version, plan.at.toEpochMilli())
        check(accepted)
    }

    fun cancel(context: Context, slot: NoticeSlot, version: Long) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        for (id in listOf(regularId(slot), expeditedId(slot))) {
            if (scheduler.getPendingJob(id)?.extras?.getLong("version", -1) == version) scheduler.cancel(id)
        }
    }
}

private fun PersistableBundle?.matches(plan: ReservationPlan): Boolean =
    this != null && getLong("version", -1) == plan.version && getString("day") == plan.day.toString()

class ScheduledGenerationService:JobService() {
    private data class Task(val operation: Operation, val extras: PersistableBundle, val stopped: AtomicBoolean = AtomicBoolean())
    companion object {
        private val tasks = ConcurrentHashMap<Int, Task>()
        internal fun isRunning(id: Int, plan: ReservationPlan): Boolean = tasks[id]?.extras.matches(plan)
    }
    private val executor=Executors.newCachedThreadPool()
    override fun onStartJob(params:JobParameters):Boolean {
        val slot=runCatching{NoticeSlot.valueOf(params.extras.getString("slot").orEmpty())}.getOrNull() ?: return false
        val day=runCatching{LocalDate.parse(params.extras.getString("day"))}.getOrNull() ?: return false
        val version=params.extras.getLong("version",-1)
        val task=Task(Operation(), params.extras)
        tasks[params.jobId]=task
        ReservationDiagnostics.record(this,ReservationEvent.JOB_STARTED,slot,version)
        executor.execute {
            val retry=try{executeAutomatic(this,slot,version,day,task.operation)}catch(_:Exception){ReservationDiagnostics.record(this,ReservationEvent.JOB_FAILED,slot,version);day==LocalDate.now()}
            if(!task.stopped.get() && tasks.remove(params.jobId,task)) {
                jobFinished(params,retry)
                if(!retry)runCatching{ReservationSupport.reschedule(this)}
            }
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {
        tasks.remove(params.jobId)?.let{it.stopped.set(true);it.operation.cancel()}
        ReservationDiagnostics.record(this,ReservationEvent.JOB_STOPPED)
        return true // Any later execution rechecks local date, slot version and deadline before reading/sending.
    }
    override fun onDestroy(){tasks.values.forEach{it.stopped.set(true);it.operation.cancel()};tasks.clear();executor.shutdownNow();super.onDestroy()}
}

private fun automaticDue(context:Context,slot:NoticeSlot,version:Long,day:LocalDate):Boolean=synchronized(ReservationSupport.lock) {
    val cfg=SettingsStore(context).read()
    canSendData(cfg,if(slot==NoticeSlot.MORNING)GenerationKind.MORNING else GenerationKind.EVENING) && !cfg.resumeRequired && cfg.automaticGeneration && cfg.goal!=null && activeModel(cfg)!=null && !goalNeedsReset(cfg,LocalDate.now()) &&
        reservationDue(version,day,slot,cfg,Instant.now(),ZoneId.systemDefault(),ReservationSupport.automaticState(context))
}
// Return true only to retry within the still-valid local slot. Re-entry always checks the window again.
private fun executeAutomatic(context:Context,slot:NoticeSlot,version:Long,day:LocalDate,operation:Operation):Boolean {
    var phase=ReservationEvent.JOB_STARTED
    fun event(e:ReservationEvent,reason:ReservationReason=ReservationReason.NONE){phase=e;ReservationDiagnostics.record(context,e,slot,version,reason=reason)}
    if(day!=LocalDate.now()){event(ReservationEvent.JOB_SKIPPED,ReservationReason.WRONG_LOCAL_DAY);return false}
    if(!automaticDue(context,slot,version,day)){event(ReservationEvent.JOB_SKIPPED);return false}
    if(!AiExecution.beginAutomatic(operation)){event(ReservationEvent.AUTO_BUSY);return automaticDue(context,slot,version,day)}
    val answerId=scheduledAnswerId(day,slot,version)
    try {
        operation.check()
        val cfg=SettingsStore(context).read() // Freeze settings once, at this attempt's actual start.
        operation.limitDuration(Duration.between(Instant.now(),slotDeadline(day,slot,cfg,ZoneId.systemDefault())).toMillis())
        operation.check()
        val store=AnswerStore(context)
        val existing=store.loadIfPresent(answerId)
        val answer=if(existing!=null){event(ReservationEvent.AUTO_REUSED);existing}else {
            val slug=activeModel(cfg) ?: run{event(ReservationEvent.JOB_SKIPPED,ReservationReason.MISSING_SETTINGS);return false}
            event(ReservationEvent.HEALTH_STARTED)
            val prepared=runBlocking { withTimeout(60000){prepareGeneration(context,cfg,Model(slug,slug),if(slot==NoticeSlot.MORNING)GenerationKind.MORNING else GenerationKind.EVENING,background=true)} }
            event(prepared.health)
            operation.check()
            if(!automaticDue(context,slot,version,day))return false
            event(ReservationEvent.CHATGPT_STARTED)
            val raw=generateWith(context,cfg,slug,prepared.review.instructions,prepared.review.input,operation,beforeRequest={if(!automaticDue(context,slot,version,day))throw java.util.concurrent.CancellationException()},kind=prepared.review.kind,expectedVersion=version)
            event(ReservationEvent.CHATGPT_COMPLETED)
            operation.check()
            if(!automaticDue(context,slot,version,day))return false
            val text=encouragementText(raw,prepared.review.notificationFallback)
            val saved=SavedEncouragement(answerId,Instant.now(),text.short,text.full,prepared.review.input,prepared.review.hasHealthData,
                prepared.review.personaName,prepared.review.rows,prepared.review.kind,prepared.review.situation)
            try{operation.commit{store.save(saved)};runCatching{EncouragementStateStore(context).commit(prepared.review.stateBefore,prepared.review.stateAfter)};synchronized(ReservationSupport.lock){ReservationSupport.saveOutcome(context,day,slot,version,ReservationOutcome.SAVED,answerId)};event(ReservationEvent.AUTO_SAVED)}catch(e:Exception){event(ReservationEvent.AUTO_SAVE_FAILED);throw e}
            saved
        }
        operation.check()
        // Confirm the saved record and repair its index before any notification is attempted.
        store.loadIfPresent(answerId) ?: throw Problem(Failure.STORAGE)
        synchronized(ReservationSupport.lock) {
            if(!automaticDue(context,slot,version,day))return false
            val prior=runOutcome(ReservationSupport.automaticState(context),day,slot,version)
            val tag="reservation:$day:${slot.name}:$version"
            if(prior==ReservationOutcome.SENDING) {
                val active=context.getSystemService(android.app.NotificationManager::class.java).activeNotifications.any{it.tag==tag}
                ReservationSupport.saveOutcome(context,day,slot,version,if(active)ReservationOutcome.POSTED else ReservationOutcome.UNKNOWN,answerId)
                return false
            }
            ReservationSupport.saveOutcome(context,day,slot,version,ReservationOutcome.SAVED,answerId)
            if(!AnswerNotifications(context).allowed()){
                ReservationSupport.saveOutcome(context,day,slot,version,ReservationOutcome.BLOCKED,answerId)
                event(ReservationEvent.JOB_RETRY,ReservationReason.NOTIFICATIONS_BLOCKED);return true
            }
            ReservationSupport.saveOutcome(context,day,slot,version,ReservationOutcome.SENDING,answerId)
            event(ReservationEvent.NOTIFY_STARTED)
            val result=try{AnswerNotifications(context).post(answer,tag)}catch(e:Exception){
                ReservationSupport.saveOutcome(context,day,slot,version,ReservationOutcome.FAILED,answerId)
                throw e
            }
            ReservationSupport.saveOutcome(context,day,slot,version,if(result==NoticeState.POSTED)ReservationOutcome.POSTED else ReservationOutcome.BLOCKED,answerId)
            event(ReservationEvent.NOTIFY_RETURNED,if(result==NoticeState.POSTED)ReservationReason.POSTED else ReservationReason.FAILED)
            if(result==NoticeState.POSTED)ReservationDiagnostics.notificationActive(context,tag,slot,version)
            else return true
        }
        return false
    }catch(_:AnswerDeleted){
        synchronized(ReservationSupport.lock){ReservationSupport.saveOutcome(context,day,slot,version,ReservationOutcome.SKIPPED)}
        event(ReservationEvent.JOB_SKIPPED);return false
    }catch(e:Exception){
        val kind=(e as? Problem)?.kind
        val reason=if(operation.wasCancelled())ReservationReason.CANCELLED else when(kind){
            Failure.EXPIRED,Failure.PERMISSION,Failure.IDENTITY,Failure.DENIED->ReservationReason.AUTH_REQUIRED
            Failure.POLICY->ReservationReason.MODEL_UNAVAILABLE
            Failure.NETWORK,Failure.TIMEOUT->ReservationReason.NETWORK_ERROR
            Failure.LIMIT->ReservationReason.RATE_LIMIT
            Failure.PROTOCOL->ReservationReason.PROTOCOL_ERROR
            else->if(e is java.util.concurrent.CancellationException)ReservationReason.CANCELLED else ReservationReason.OTHER_ERROR
        }
        event(when(phase) {
            ReservationEvent.CHATGPT_STARTED,ReservationEvent.CHATGPT_COMPLETED->ReservationEvent.CHATGPT_FAILED
            ReservationEvent.HEALTH_STARTED->ReservationEvent.HEALTH_FAILED
            ReservationEvent.AUTO_SAVE_FAILED->ReservationEvent.AUTO_SAVE_FAILED
            ReservationEvent.NOTIFY_STARTED->ReservationEvent.NOTIFY_FAILED
            else->ReservationEvent.JOB_FAILED
        },reason)
        // Never retry an unavailable model/account silently or switch models/charging methods.
        if(!operation.wasCancelled() && kind in setOf(Failure.EXPIRED,Failure.PERMISSION,Failure.IDENTITY,Failure.DENIED,Failure.POLICY)) {
            synchronized(ReservationSupport.lock){ReservationSupport.saveOutcome(context,day,slot,version,ReservationOutcome.GENERATION_FAILED)}
            return false
        }
        val retry=runCatching{automaticDue(context,slot,version,day)}.getOrDefault(false)
        if(retry) {
            if(runCatching{AnswerStore(context).loadIfPresent(answerId)}.getOrNull()==null)
                synchronized(ReservationSupport.lock){ReservationSupport.saveOutcome(context,day,slot,version,ReservationOutcome.GENERATION_RETRYING)}
            event(ReservationEvent.JOB_RETRY,reason)
        }
        return retry
    }finally{operation.cancel();AiExecution.endAutomatic(operation)}
}
