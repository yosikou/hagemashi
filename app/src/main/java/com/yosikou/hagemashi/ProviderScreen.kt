package com.yosikou.hagemashi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

internal fun providerName(provider: AiProvider) = when (provider) {
    AiProvider.CHATGPT -> R.string.provider_name_chatgpt
    AiProvider.OPENAI_API -> R.string.provider_name_openai
    AiProvider.ANTHROPIC -> R.string.provider_name_anthropic
    AiProvider.GEMINI -> R.string.provider_name_gemini
}

@Composable internal fun AiProviderSettings(app: AppViewModel, cfg: AppSettings, connection: ConnectionViewModel,
    open: (String) -> Unit, openUrl: (String) -> Unit, back: () -> Unit) {
    val ui = connection.ui
    val provider = cfg.provider
    // A stored key with no model yet (for example after switching back): fetch the list and use the recommended model.
    LaunchedEffect(provider, provider in ui.apiKeys, cfg.apiModel) {
        if (provider != AiProvider.CHATGPT && provider in ui.apiKeys && cfg.apiModel == null && ui.apiModels[provider] == null) connection.loadApiModels(provider)
    }
    LaunchedEffect(provider, ui.apiModels[provider], cfg.apiModel, app.saving) {
        val first = ui.apiModels[provider]?.firstOrNull()
        if (provider != AiProvider.CHATGPT && cfg.apiModel == null && first != null && !app.saving) app.change { if (it.provider == provider && it.apiModel == null) it.copy(apiModel = first.slug) else it }
    }
    Page(R.string.provider_title, back) {
        Text(stringResource(R.string.provider_help))
        SectionCard {
            AiProvider.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().selectable(selected = provider == option, enabled = !app.saving && !ui.busy, role = Role.RadioButton) {
                    if (option != provider) app.change { switchProvider(it, option) }
                }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = provider == option, onClick = null)
                    Column(Modifier.padding(start = 8.dp).weight(1f)) {
                        Text(stringResource(providerName(option)), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(if (option == AiProvider.CHATGPT) R.string.provider_chatgpt_note
                            else if (option in ui.apiKeys) R.string.api_key_stored else R.string.provider_api_note), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(stringResource(R.string.provider_consent_notice), style = MaterialTheme.typography.bodyMedium)
        }
        if (provider == AiProvider.CHATGPT) SectionCard {
            OutlinedButton(onClick = { open("connection") }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.chatgpt_settings)) }
            OutlinedButton(onClick = { open("agent") }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.agent_settings)) }
        } else {
            val hasKey = provider in ui.apiKeys
            var key by remember(provider) { mutableStateOf("") }
            SectionCard {
                Text(stringResource(if (hasKey) R.string.api_key_replace_title else R.string.api_key_title), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(key, { key = it }, label = { Text(stringResource(R.string.api_key_input)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
                provider.keyPage?.let { page -> TextButton(onClick = { openUrl(page) }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.api_key_get)) } }
                Text(stringResource(R.string.api_key_test_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = {
                    connection.testApiKey(provider, key) { model -> app.change { if (it.provider == provider) it.copy(apiModel = model) else it } }
                    key = ""
                }, enabled = !ui.busy && key.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.api_key_test)) }
                if (hasKey) OutlinedButton(onClick = { connection.removeApiKey(provider); app.change { if (it.provider == provider) it.copy(apiModel = null) else it } },
                    enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.api_key_remove)) }
                if (ui.busy) Text(stringResource(ui.status))
                else if (ui.status in setOf(R.string.api_key_saved, R.string.api_key_removed, R.string.api_key_invalid)) Text(stringResource(ui.status))
                ui.failure?.let { Text(stringResource(userFailureText(it)), color = MaterialTheme.colorScheme.error) }
                if (provider == AiProvider.GEMINI) Text(stringResource(R.string.provider_gemini_free_notice), style = MaterialTheme.typography.bodyMedium)
            }
            if (hasKey) SectionCard {
                Text(stringResource(R.string.provider_model_current, cfg.apiModel ?: stringResource(R.string.not_selected)), style = MaterialTheme.typography.titleMedium)
                var details by rememberSaveable(provider) { mutableStateOf(false) }
                TextButton(onClick = { details = !details }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.provider_details)) }
                if (details) {
                    OutlinedButton(onClick = { connection.loadApiModels(provider) }, enabled = !ui.busy) { Text(stringResource(R.string.fetch_models)) }
                    ui.apiModels[provider].orEmpty().forEachIndexed { index, model ->
                        Row(Modifier.fillMaxWidth().selectable(selected = cfg.apiModel == model.slug, enabled = !app.saving, role = Role.RadioButton) {
                            app.change { if (it.provider == provider) it.copy(apiModel = model.slug) else it }
                        }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = cfg.apiModel == model.slug, onClick = null)
                            Text(if (index == 0) stringResource(R.string.provider_model_recommended, model.name) else model.name, Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
        SettingsStatus(app)
    }
}
