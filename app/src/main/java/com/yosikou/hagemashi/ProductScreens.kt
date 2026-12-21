package com.yosikou.hagemashi

import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

@Composable
internal fun Page(title: Int, back: () -> Unit, titleText:String?=null, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(titleText ?: stringResource(title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = back) { Text(stringResource(R.string.app_back)) }
        }
        content()
    }
}
@Composable
internal fun HomeScreen(app: AppViewModel, connection: ConnectionViewModel, settings: (String) -> Unit,
    generate: () -> Unit, detail: (String) -> Unit) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val locale = LocalAppLocale.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(localizedDay(today, locale), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.home_name), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            }
            TextButton(onClick = { settings("history") }) { Text(stringResource(R.string.history_title)) }
            IconButton(onClick = { settings("settings") }) { Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings_title)) }
        }
        EncouragementHero(app.latest, today, zone, detail)
        val cfg = app.settings
        if (cfg == null) Text(stringResource(R.string.loading))
        if (app.failure) {
            Text(stringResource(R.string.settings_error))
            OutlinedButton(onClick = app::refresh) { Text(stringResource(R.string.detail_retry)) }
        }
        if (cfg != null) {
            if(cfg.resumeRequired)OutlinedButton(onClick={settings("backup")}){Text(stringResource(R.string.backup_resume_title))}
            val action = homeAction(cfg, aiReady(connection.ui, cfg), aiModelUnavailable(connection.ui, cfg), LocalDate.now())
            val api = cfg.provider != AiProvider.CHATGPT
            Button(onClick = { when (action) {
                HomeAction.SET_GOAL, HomeAction.RESET_GOAL -> settings("goal")
                HomeAction.CONNECT -> settings(if (api) "ai-provider" else "connection")
                HomeAction.SELECT_AGENT -> settings(if (api) "ai-provider" else "agent")
                HomeAction.GENERATE -> generate()
            } }, enabled = !app.saving && !connection.ui.busy && !app.failure, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(when (action) {
                    HomeAction.SET_GOAL -> R.string.set_goal
                    HomeAction.RESET_GOAL -> R.string.reset_goal
                    HomeAction.CONNECT -> if (api) R.string.connect_api else R.string.connect_chatgpt
                    HomeAction.SELECT_AGENT -> R.string.select_agent
                    HomeAction.GENERATE -> R.string.manual_create
                }))
            }
            OutlinedButton(onClick={if(hasDataConsent(cfg))settings("manual-review")else settings("consent")},enabled=!connection.ui.busy,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.consent_review_optional))}
            val summary = remember(cfg, app.weights, app.encouragementState, today) { weightSummary(cfg, app.weights, zone, app.encouragementState, today) }
            WeightTiles(app.weight, summary, cfg, zone)
            GoalProgressCard(summary, cfg)
            WeightGraphCard(summary, today) { settings("health") }
            val direction = summary.direction ?: GoalDirection.LOSE
            if (!cfg.maintaining && cfg.goal != null && summary.average?.let { if (direction == GoalDirection.LOSE) it <= cfg.goal.toDouble() else it >= cfg.goal.toDouble() } == true) {
                SectionCard {
                    Text(stringResource(R.string.goal_reached))
                    OutlinedButton(onClick = { app.change { it.copy(maintaining = true, goalDate = null) } }, enabled = !app.saving) { Text(stringResource(R.string.goal_maintain)) }
                    OutlinedButton(onClick = { settings("goal") }) { Text(stringResource(R.string.goal_review)) }
                }
            }
            if(goalNeedsReset(cfg,LocalDate.now()) && aiReady(connection.ui,cfg) && activeModel(cfg)!=null) {
                Text(stringResource(R.string.goal_wait_manual_notice))
                OutlinedButton(onClick=generate,enabled=!app.saving && !connection.ui.busy){Text(stringResource(R.string.manual_while_waiting))}
            }
        }
    }
}
@Composable
internal fun SettingsMenu(open: (String) -> Unit, back: () -> Unit) {
    Page(R.string.settings_title, back) {
        PrivacyPolicyButton()
        AdvertisingPrivacyOptions()
        listOf(
            R.string.settings_encouragement_group to listOf("goal" to R.string.goal_settings, "theme" to R.string.theme_title, "units" to R.string.weight_unit_title, "language" to R.string.language_title, "backup" to R.string.backup_title, "agent" to R.string.agent_settings, "personas" to R.string.persona_settings),
            R.string.settings_connections_group to listOfNotNull(("ai-provider" to R.string.provider_title).takeIf { API_PROVIDERS_ENABLED }, "consent" to R.string.consent_title, "connection" to R.string.chatgpt_settings, "health" to R.string.health_settings),
            R.string.notification_settings_title to listOf("notice" to R.string.notification_settings_title),
            R.string.settings_help_group to listOf("troubleshoot" to R.string.troubleshoot_title),
            R.string.settings_diagnostics_group to listOf("probes" to R.string.open_probes, "reservation-diagnostics" to R.string.reservation_diagnostics, "dummy-generation" to R.string.diagnostic_generation)
        ).forEach { (heading, entries) ->
            if(diagnosticUi() || heading!=R.string.settings_diagnostics_group) SectionCard {
                Text(stringResource(heading), style = MaterialTheme.typography.titleMedium)
                entries.forEach { (route, label) ->
                    OutlinedButton(onClick = { open(route) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(label)) }
                }
            }
        }
        // Lets the person see which build is installed, for example when a test version will not install over it.
        Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
internal fun GoalSettings(app: AppViewModel, cfg: AppSettings, back: () -> Unit) {
    val locale=LocalAppLocale.current
    val initial = remember(cfg.goal, cfg.weightUnit, locale) { cfg.goal?.let { localizedNumber(cfg.weightUnit.input(it),locale,6) }.orEmpty() }
    var goal by remember(cfg.goal, cfg.weightUnit, locale) { mutableStateOf(initial) }
    var date by remember(cfg.goalDate) { mutableStateOf(cfg.goalDate) }
    var invalid by remember { mutableStateOf(false) }
    // null means "keep": the existing maintaining flag. Older settings infer the direction from the latest weight.
    val inferred = cfg.goalDirection ?: remember(cfg, app.weights, app.encouragementState) {
        weightSummary(cfg.copy(maintaining = false), app.weights, java.time.ZoneId.systemDefault(), app.encouragementState, LocalDate.now()).direction
    } ?: GoalDirection.LOSE
    var direction by remember(cfg.maintaining, cfg.goalDirection) { mutableStateOf<GoalDirection?>(if (cfg.maintaining) null else inferred) }
    val context = LocalContext.current
    Page(R.string.goal_settings, back) {
        SectionCard {
            Text(stringResource(R.string.goal_direction_title), style = MaterialTheme.typography.titleMedium)
            listOf<Pair<GoalDirection?,Int>>(GoalDirection.LOSE to R.string.goal_direction_lose, GoalDirection.GAIN to R.string.goal_direction_gain, null to R.string.goal_direction_keep).forEach { (value, label) ->
                Row(Modifier.fillMaxWidth().selectable(selected = direction == value, enabled = !app.saving, role = Role.RadioButton) { direction = value },
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = direction == value, onClick = null)
                    Text(stringResource(label), Modifier.padding(start = 8.dp))
                }
            }
            if (direction == null) Text(stringResource(R.string.goal_keep_help), style = MaterialTheme.typography.bodyMedium)
        }
        SectionCard {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(goal, { goal = it }, label = { Text(stringResource(if (direction == null) R.string.goal_keep_input else R.string.goal_input)) }, modifier=Modifier.weight(1f),
                    singleLine=true, isError=invalid, keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Decimal))
                Text(cfg.weightUnit.symbol)
            }
            if (direction != null) {
                Text(date?.let { localizedDay(it,locale) } ?: stringResource(R.string.goal_no_deadline))
                OutlinedButton(onClick = {
                    val selected=date ?: LocalDate.now()
                    android.app.DatePickerDialog(context, { _, y, m, d -> date=LocalDate.of(y,m+1,d) }, selected.year,selected.monthValue-1,selected.dayOfMonth).show()
                }) { Text(stringResource(R.string.goal_choose_deadline)) }
                if(date!=null) TextButton(onClick={date=null}){Text(stringResource(R.string.goal_clear_deadline))}
            }
            if (invalid) Text(stringResource(R.string.goal_invalid))
            Button(onClick = {
                val value=if(goal==initial && cfg.goal!=null)cfg.goal else localizedWeightInput(goal,cfg.weightUnit,locale); invalid=value==null
                val chosen=direction
                if(value!=null) app.change { if (chosen == null) it.copy(goal=value, goalDate=null, maintaining=true) else it.copy(goal=value, goalDate=date, maintaining=false, goalDirection=chosen) }
            }, enabled = !app.saving) { Text(stringResource(R.string.save_settings)) }
            SettingsStatus(app)
        }
        SectionCard {
            Text(stringResource(R.string.milestone_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.milestone_help), style = MaterialTheme.typography.bodyMedium)
            MilestoneStep.entries.forEach { step ->
                Row(Modifier.fillMaxWidth().selectable(selected = cfg.milestoneStep == step, enabled = !app.saving, role = Role.RadioButton) { app.change { it.copy(milestoneStep = step) } },
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = cfg.milestoneStep == step, onClick = null)
                    Text(if (step == MilestoneStep.OFF) stringResource(R.string.milestone_off)
                        else stringResource(R.string.milestone_value, localizedNumber(java.math.BigDecimal.valueOf(if (cfg.weightUnit == WeightUnit.KG) step.kg else step.lb).stripTrailingZeros().toPlainString(), locale, 1), cfg.weightUnit.symbol),
                        Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
@Composable
internal fun AgentSettings(app: AppViewModel, cfg: AppSettings, connection: ConnectionViewModel, back: () -> Unit) {
    Page(R.string.agent_settings, back) {
        SectionCard {
            Text(stringResource(R.string.saved_agent, cfg.modelId ?: stringResource(R.string.not_selected)))
            OutlinedButton(onClick = connection::loadModels, enabled = connection.ui.permitted && !connection.ui.busy) { Text(stringResource(R.string.fetch_models)) }
            if (!connection.ui.permitted) Text(stringResource(R.string.manual_need_connection))
            if (cfg.modelId != null && (connection.ui.unavailableModel == cfg.modelId || (connection.ui.modelsLoaded && connection.ui.models.none { it.slug == cfg.modelId }))) Text(stringResource(R.string.agent_unavailable))
            if (connection.ui.failure != null) Text(stringResource(if(diagnosticUi())failureText(connection.ui.failure!!)else userFailureText(connection.ui.failure!!)))
            connection.ui.models.forEach { model ->
                Row {
                    RadioButton(selected = cfg.modelId == model.slug, onClick = { app.change { it.copy(modelId = model.slug) } }, enabled = !app.saving)
                    Text(stringResource(R.string.manual_model, model.name, model.slug))
                }
            }
            SettingsStatus(app)
        }
    }
}
@Composable
internal fun PersonaSettings(app: AppViewModel, cfg: AppSettings, share:PersonaShareViewModel, compare:()->Unit={}, back: () -> Unit) {
    val context = LocalContext.current
    val exporter=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),share::finishExport)
    val importer=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),share::readImport)
    val locked=app.saving || share.busy
    var editing by remember { mutableStateOf<String?>(null) }
    var name by remember(editing) { mutableStateOf(cfg.personas.find { it.id == editing }?.name.orEmpty()) }
    var prompt by remember(editing) { mutableStateOf(cfg.personas.find { it.id == editing }?.prompt.orEmpty()) }
    var supplement by remember(cfg.supplement) { mutableStateOf(cfg.supplement) }
    Page(R.string.persona_settings, {if(!app.saving){share.closeScreen();back()}}) {
        Text(stringResource(R.string.persona_share_scope))
        OutlinedButton(onClick={
            share.startImport()
            runCatching{importer.launch(arrayOf("application/json","text/plain","application/octet-stream"))}
                .onFailure{share.pickerFailed(false)}
        },enabled=!locked){Text(stringResource(R.string.persona_import))}
        PersonaShareFeedback(share)
        if(share.busy && !app.saving)OutlinedButton(onClick=share::cancelPreview){Text(stringResource(R.string.cancel))}
        share.pending?.let { candidate ->
            PersonaImportPreview(candidate,!locked,{share.confirmImport(app)},share::cancelPreview)
        }
        cfg.personas.forEach { persona ->
            SectionCard {
                Row {
                    RadioButton(cfg.personaId == persona.id, onClick = { app.change { it.copy(personaId = persona.id) } }, enabled = !locked)
                    Column {
                        Text(persona.name, style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { editing = persona.id },enabled=!locked) { Text(stringResource(R.string.edit_persona)) }
                    }
                }
                OutlinedButton(onClick={
                    val actual=if(persona.defaultContent==true)defaultPersonas(context).single{it.id==persona.id} else persona
                    if(share.prepareExport(actual))runCatching{exporter.launch(context.getString(R.string.persona_share_filename))}
                        .onFailure{share.pickerFailed(true)}
                },enabled=!locked){Text(stringResource(R.string.persona_export))}
            }
        }
        OutlinedButton(onClick = { editing = "new" },enabled=!locked) { Text(stringResource(R.string.add_persona)) }
        if (editing != null) {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.persona_name_input)) })
            OutlinedTextField(prompt, { prompt = it }, label = { Text(stringResource(R.string.persona_prompt_input)) }, minLines = 3)
            Button(onClick = {
                val id = editing!!
                val persona = Persona(if (id == "new") UUID.randomUUID().toString() else id, name.trim(), prompt.trim(),false)
                app.change { it.copy(personas = if (id == "new") it.personas + persona else it.personas.map { old -> if (old.id == id) persona else old }) }
                editing = null
            }, enabled = !locked && name.isNotBlank() && prompt.isNotBlank()) { Text(stringResource(R.string.save_settings)) }
            if (editing in builtInPersonaIds) OutlinedButton(onClick = {
                val original = defaultPersonas(context).single { it.id == editing }
                app.change { it.copy(personas = it.personas.map { old -> if (old.id == original.id) original else old }) }; editing = null
            }, enabled = !locked) { Text(stringResource(R.string.reset_persona)) }
            else if (editing != "new") OutlinedButton(onClick = { val id = editing!!; app.change { it.deletePersona(id) }; editing = null }, enabled = !locked) { Text(stringResource(R.string.delete_persona)) }
        }
        HorizontalDivider()
        OutlinedTextField(supplement, { supplement = it }, label = { Text(stringResource(R.string.common_prompt)) }, minLines = 2)
        Button(onClick = { app.change { it.copy(supplement = supplement) } }, enabled = !locked) { Text(stringResource(R.string.save_supplement)) }
        if(BuildConfig.BUILD_TYPE=="diagnostic")OutlinedButton(onClick=compare){Text(stringResource(R.string.persona_comparison_title))}
        SettingsStatus(app)
    }
}
@Composable
internal fun NotificationSettings(app: AppViewModel, cfg: AppSettings, back: () -> Unit) {
    val context = LocalContext.current
    Page(R.string.notification_settings_title, back) {
        if(cfg.resumeRequired)Text(stringResource(R.string.backup_setup_guide))
        SectionCard {
            Text(stringResource(if(diagnosticUi())R.string.automatic_title else R.string.product_automatic_title),style=MaterialTheme.typography.titleMedium)
            Text(when { diagnosticUi() -> stringResource(R.string.automatic_notice); cfg.provider == AiProvider.CHATGPT -> stringResource(R.string.product_automatic_notice)
                else -> stringResource(R.string.product_automatic_notice_api, stringResource(providerName(cfg.provider))) })
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Switch(cfg.automaticGeneration,onCheckedChange={enabled->app.change{if(!enabled || hasDataConsent(it))it.copy(automaticGeneration=enabled)else it}},enabled=!app.saving && !cfg.resumeRequired && hasDataConsent(cfg))
                Text(stringResource(R.string.automatic_enabled))
            }
            if(!hasDataConsent(cfg))Text(stringResource(R.string.consent_required))
            BackgroundHealthPermissionControl()
        }
        var invalid by remember { mutableStateOf(false) }
        NoticeSlot.entries.forEach { slot ->
            SectionCard {
                val value=cfg.slot(slot)
                Text(stringResource(if(slot==NoticeSlot.MORNING) R.string.kind_morning else R.string.kind_evening),style=MaterialTheme.typography.titleMedium)
                val status=app.slotStatuses[slot] ?: app.reservationStatus
                Text(stringResource(if(!diagnosticUi() && status==R.string.automatic_registered)R.string.product_slot_registered else if(!diagnosticUi() && status==R.string.automatic_action_required)R.string.product_slot_action else status))
                fun update(changed:SlotSetting) {
                    val candidate=cfg.withSlot(slot,changed); invalid=!candidate.validTimes()
                    if(!invalid) app.change { it.withSlot(slot,changed) }
                }
                Row {
                    Switch(value.enabled,onCheckedChange={update(value.copy(enabled=it))},enabled=!app.saving && !cfg.resumeRequired)
                    Text(stringResource(R.string.notification_enabled_setting))
                }
                OutlinedButton(onClick={TimePickerDialog(context,{_,h,m->update(value.copy(time=LocalTime.of(h,m)))},value.time.hour,value.time.minute,true).show()},enabled=!app.saving && !cfg.resumeRequired){
                    Text(stringResource(R.string.notification_time_setting,java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT).withLocale(LocalAppLocale.current).format(value.time)))
                }
            }
        }
        if(invalid) Text(stringResource(R.string.slot_time_invalid))
        Text(stringResource(app.reservationStatus))
        if(diagnosticUi() && !cfg.automaticGeneration)ReservationSettings(app, cfg)
        if(!diagnosticUi())ProductNotificationPermissions(app)
        Text(stringResource(if(diagnosticUi()){if(cfg.automaticGeneration)R.string.automatic_active else R.string.no_automatic_ai}else if(cfg.automaticGeneration)R.string.product_automatic_active else R.string.product_automatic_off))
        SettingsStatus(app)
    }
}
@Composable internal fun ReservationSettings(app: AppViewModel, cfg: AppSettings) {
    val context = LocalContext.current
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { app.refresh() }
    Text(stringResource(R.string.reservation_target, cfg.testAnswerId ?: stringResource(R.string.not_selected)))
    OutlinedButton(onClick = { app.latest?.let { answer -> app.change { it.copy(testAnswerId = answer.id) } } }, enabled = app.latest != null && !app.saving) {
        Text(stringResource(R.string.reservation_use_latest))
    }
    if (android.os.Build.VERSION.SDK_INT >= 33) OutlinedButton(onClick = { permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) {
        Text(stringResource(R.string.reservation_grant))
    }
    OutlinedButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) } }) {
        Text(stringResource(R.string.notification_settings))
    }
    Text(stringResource(R.string.reservation_test_only))
}
@Composable internal fun SettingsStatus(app: AppViewModel) {
    Text(stringResource(if (app.failure) R.string.settings_error else if (app.saving) R.string.saving else R.string.settings_saved))
}

@Composable private fun ProductNotificationPermissions(app:AppViewModel) {
    val context=LocalContext.current
    val permission=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()){app.refresh()}
    if(android.os.Build.VERSION.SDK_INT>=33)OutlinedButton(onClick={permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)}){Text(stringResource(R.string.reservation_grant))}
    OutlinedButton(onClick={runCatching{context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,context.packageName))}}){Text(stringResource(R.string.notification_settings))}
}

@Composable internal fun WeightUnitSettings(app: AppViewModel, cfg: AppSettings, back: () -> Unit) {
    Page(R.string.weight_unit_title, back) {
        SectionCard {
            Text(stringResource(R.string.weight_unit_help))
            WeightUnit.entries.forEach { unit ->
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = cfg.weightUnit == unit, onClick = { app.change { it.copy(weightUnit = unit) } }, enabled = !app.saving)
                    Text(unit.symbol)
                }
            }
            SettingsStatus(app)
        }
    }
}

@Composable internal fun LanguageSettings(app:AppViewModel,cfg:AppSettings,back:()->Unit) {
    Page(R.string.language_title,back) {
        Text(stringResource(R.string.language_help))
        AppLanguage.entries.forEach { language ->
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                RadioButton(selected=cfg.language==language,onClick={app.change{it.copy(language=language)}},enabled=!app.saving)
                Text(stringResource(when(language) {
                    AppLanguage.SYSTEM->R.string.language_system;AppLanguage.JA->R.string.language_name_ja
                    AppLanguage.EN->R.string.language_name_en;AppLanguage.FR->R.string.language_name_fr
                    AppLanguage.DE->R.string.language_name_de;AppLanguage.HI->R.string.language_name_hi;AppLanguage.ZH->R.string.language_name_zh
                }),Modifier.weight(1f))
            }
        }
        SettingsStatus(app)
    }
}
