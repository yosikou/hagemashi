package com.yosikou.hagemashi

// Bump this version when destination, purpose or transmitted fields materially change.
// Presentation and acceptance are independent and local; neither is portable.
// 2: 1.1.0 added the seven-day average, starting weight, goal direction and situation instructions.
internal const val DATA_CONSENT_VERSION = 2
// Consent names one destination. Consent given before destinations existed was for the ChatGPT account (OpenAI).
internal fun hasDataConsent(cfg:AppSettings):Boolean =
    cfg.consentControlsVersion==DATA_CONSENT_VERSION && cfg.consentAcceptedVersion==DATA_CONSENT_VERSION &&
        (cfg.consentProvider ?: AiProvider.CHATGPT)==cfg.provider
internal fun migrateDataConsent(cfg:AppSettings):AppSettings =
    if(cfg.consentControlsVersion!=DATA_CONSENT_VERSION) cfg.copy(consentControlsVersion=DATA_CONSENT_VERSION,
        consentAcceptedVersion=0, automaticGeneration=false, resumeAutomatic=false) else cfg
internal fun consentDecision(cfg:AppSettings,accept:Boolean):AppSettings = migrateDataConsent(cfg).copy(
    consentShownVersion=DATA_CONSENT_VERSION,consentAcceptedVersion=if(accept)DATA_CONSENT_VERSION else 0,consentProvider=if(accept)cfg.provider else null,
    automaticGeneration=accept && hasDataConsent(cfg) && cfg.automaticGeneration,resumeAutomatic=false)
// Any change of destination withdraws consent and stops automatic generation, including a switch back to an earlier one.
internal fun switchProvider(cfg:AppSettings,provider:AiProvider):AppSettings = if(cfg.provider==provider) cfg else migrateDataConsent(cfg).copy(
    provider=provider,apiModel=null,consentAcceptedVersion=0,consentProvider=null,automaticGeneration=false,resumeAutomatic=false)
internal fun canSendData(cfg:AppSettings,kind:GenerationKind,expectedVersion:Long?=null):Boolean = hasDataConsent(cfg) &&
    (kind==GenerationKind.MANUAL || (!cfg.resumeRequired && cfg.automaticGeneration &&
        cfg.slot(if(kind==GenerationKind.MORNING)NoticeSlot.MORNING else NoticeSlot.EVENING).enabled &&
        (expectedVersion==null || cfg.version(if(kind==GenerationKind.MORNING)NoticeSlot.MORNING else NoticeSlot.EVENING)==expectedVersion)))
// An injectable gate lets tests prove that queued work rereads persisted policy at body write.
// The destination is rechecked too: switching destination withdraws the old one's consent before any body write.
internal class GenerationSendGate(private val lock:Any,private val read:()->AppSettings) {
    fun check(kind:GenerationKind,expectedVersion:Long?=null,provider:AiProvider=AiProvider.CHATGPT) {
        val cfg=read()
        if(cfg.provider!=provider || !canSendData(cfg,kind,expectedVersion))throw Problem(Failure.CONSENT)
    }
    fun write(kind:GenerationKind,expectedVersion:Long?=null,provider:AiProvider=AiProvider.CHATGPT,write:()->Unit) = synchronized(lock) {
        check(kind,expectedVersion,provider);write()
    }
}
