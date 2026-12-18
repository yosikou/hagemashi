package com.yosikou.hagemashi

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

@Composable
internal fun ManualGenerationScreen(model: ManualGenerationViewModel, connection: ConnectionViewModel, settings: AppSettings?,
    lifecycle: Lifecycle, autoStart:Boolean=true, consent:()->Unit, openDetail: (String) -> Unit, back: () -> Unit) {
    BackHandler(onBack = back)
    androidx.compose.runtime.LaunchedEffect(Unit) { if (settings?.provider == AiProvider.CHATGPT && connection.ui.permitted && !connection.ui.modelsLoaded && !connection.ui.busy) connection.loadModels() }
    DisposableEffect(lifecycle) {
        fun discard() { model.reset(); connection.clearHealthResult() }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) discard() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); discard() }
    }
    val ui = connection.ui
    val review = model.review
    val busy = model.reading || ui.busy
    val isHealth = ui.answerContext == AnswerContext.HEALTH
    val ready = settings?.let { aiReady(ui, it) } == true
    val models = settings?.let { aiModels(ui, it) }.orEmpty()
    val chosen = settings?.let(::activeModel)
    // Preserve only the launch latch across rotation, never health data or prompts.
    var started by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(autoStart,ui.modelsLoaded,ui.apiKeys,settings) {
        if(autoStart && !started && settings!=null && hasDataConsent(settings) && aiReady(ui,settings) && aiModelsLoaded(ui,settings)) {
            val selected=aiModels(ui,settings).find{it.slug==activeModel(settings)}
            if(selected!=null){started=true;model.prepare(selected,settings,connection::generateReviewed)}
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(if(diagnosticUi())R.string.manual_title else R.string.generate_encouragement), style = MaterialTheme.typography.headlineSmall)
        if(diagnosticUi()) Text(stringResource(R.string.build_identifier, BuildConfig.BUILD_IDENTIFIER))
        Text(stringResource(R.string.consent_manual_notice))
        if(settings?.let(::hasDataConsent)!=true) {
            Text(stringResource(R.string.consent_required))
            OutlinedButton(onClick=consent){Text(stringResource(R.string.consent_title))}
        }
        if (!ready) Text(stringResource(R.string.manual_need_connection))
        if (settings == null) Text(stringResource(R.string.settings_error))
        else Text(stringResource(R.string.goal_value_unit, settings.goal?.let { localizedNumber(settings.weightUnit.display(it),LocalAppLocale.current,2) }.orEmpty(), settings.weightUnit.symbol))
        if (review == null) {
            if (settings != null && aiModelUnavailable(ui, settings)) Text(stringResource(R.string.agent_unavailable))
            OutlinedButton(onClick = {
                val selected = models.find { it.slug == chosen }
                if (selected != null && settings != null) { connection.clearHealthResult(); model.prepare(selected, settings, if(autoStart) connection::generateReviewed else null) }
            }, enabled = !busy && settings?.let(::hasDataConsent)==true && settings.goal != null && ready && models.any { it.slug == chosen }) { Text(stringResource(if(autoStart)R.string.manual_create else R.string.manual_prepare)) }
            if (model.reading) Text(stringResource(R.string.health_loading))
            if (model.prepareFailed) Text(stringResource(R.string.manual_prepare_failed))
        } else {
            HorizontalDivider()
            SendReviewContent(review)
            Button(onClick = { connection.generateReviewed(review) }, enabled = !busy && ready && review.provider == settings?.provider && settings.let(::hasDataConsent)) {
                Text(stringResource(if (isHealth && ui.failure != null) R.string.manual_retry else R.string.review_generate))
            }
            OutlinedButton(onClick = { connection.clearHealthResult(); model.reset() }, enabled = !busy) {
                Text(stringResource(R.string.manual_edit))
            }
        }
        if (isHealth) {
            Text(stringResource(ui.status))
            if (ui.failure != null) Text(stringResource(if(diagnosticUi())failureText(ui.failure)else userFailureText(ui.failure)))
            if (ui.answer.isNotBlank()) {
                Text(stringResource(R.string.answer_title), style = MaterialTheme.typography.titleMedium)
                Text(if (ui.savedAnswerId != null) ui.answerShort else ui.answer)
                ui.savedAnswerId?.let { id ->
                    OutlinedButton(onClick = { openDetail(id) }) { Text(stringResource(R.string.detail_open)) }
                }
                if (ui.answerSaveFailed) Text(stringResource(R.string.detail_save_failed))
            }
            if (ui.busy) OutlinedButton(onClick = connection::cancel) { Text(stringResource(R.string.cancel)) }
        } else if (ui.failure != null) Text(stringResource(if(diagnosticUi())failureText(ui.failure)else userFailureText(ui.failure)))
        OutlinedButton(onClick = back) { Text(stringResource(R.string.probe_back)) }
    }
}
