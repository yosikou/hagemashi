package com.yosikou.hagemashi

import android.content.Context

internal class DataSending(private val gate: GenerationSendGate) {
    constructor(context: Context) : this(GenerationSendGate(AppDataRoot.lock) { SettingsStore(context).read() })
    fun check(kind:GenerationKind,expectedVersion:Long?=null,provider:AiProvider=AiProvider.CHATGPT) = gate.check(kind,expectedVersion,provider)
    fun write(kind:GenerationKind,operation:Operation,expectedVersion:Long?=null,provider:AiProvider=AiProvider.CHATGPT,write:()->Unit) {
        // The data lock serializes the final body write with consent changes, automatic-off,
        // and the atomic restore pointer. Do not hold the reservation lock during network IO.
        gate.write(kind,expectedVersion,provider) { operation.check();write() }
    }
}
