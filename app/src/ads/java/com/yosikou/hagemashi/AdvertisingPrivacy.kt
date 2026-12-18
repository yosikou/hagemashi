package com.yosikou.hagemashi

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.annotation.StringRes
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.FormError
import com.google.android.ump.UserMessagingPlatform

internal enum class AdConsentCheck {
    NOT_STARTED, CHECKING, ADS_ALLOWED, ADS_UNAVAILABLE, FAILED
}

internal enum class AdConsentStep(@StringRes val failureMessage: Int) {
    UPDATE(R.string.ads_privacy_update_failed),
    FORM(R.string.ads_privacy_form_failed),
    OPTIONS(R.string.ads_privacy_options_failed)
}

internal data class AdConsentFailure(
    val step: AdConsentStep,
    val code: Int?,
    @StringRes val reason: Int?
) {
    constructor(step: AdConsentStep, error: FormError?) : this(step, error?.errorCode, error.reason())
}

// Match known English messages from UMP 4.0.0. Later versions may change them.
// An unrecognized message gets no specific reason, and the raw text stays in the SDK.
@StringRes
private fun FormError?.reason(): Int? {
    if (this == null || errorCode != FormError.ErrorCode.INVALID_OPERATION) return null
    val sdkMessage = message ?: return null
    return when {
        sdkMessage.startsWith("Publisher misconfiguration:") -> R.string.ads_privacy_publisher_error
        sdkMessage.startsWith("The UMP SDK requires a valid application ID") -> R.string.ads_privacy_invalid_app_id
        sdkMessage.startsWith("No valid response received yet.") -> R.string.ads_privacy_options_no_response
        sdkMessage.startsWith("Privacy options form is not required.") -> R.string.ads_privacy_options_not_required
        sdkMessage.startsWith("Privacy options form is being loading") -> R.string.ads_privacy_options_loading
        sdkMessage.startsWith("ConsentForm#show can only be invoked once.") -> R.string.ads_privacy_form_already_shown
        sdkMessage == "No available form can be built." -> R.string.ads_privacy_no_form
        sdkMessage == "Activity is destroyed." ||
            sdkMessage == "Activity with null windows is passed in." -> R.string.ads_privacy_screen_gone
        else -> null
    }
}

// UMP owns advertising choices independently of OpenAI consent and health records.
internal class AdvertisingPrivacyController(private val activity: Activity?) {
    private val live = BuildConfig.AD_MODE == "production"
    private val info = activity?.takeIf { live }?.let { owner ->
        runCatching { UserMessagingPlatform.getConsentInformation(owner.applicationContext) }.getOrNull()
    }
    var status by mutableStateOf(if (live) AdConsentCheck.NOT_STARTED else AdConsentCheck.ADS_ALLOWED)
        private set
    var userRequested by mutableStateOf(false)
        private set
    var optionsRequired by mutableStateOf(false)
        private set
    var failure by mutableStateOf<AdConsentFailure?>(null)
        private set
    @get:StringRes
    var notice by mutableStateOf<Int?>(null)
        private set

    private val busy get() = status == AdConsentCheck.CHECKING
    private var closed = false
    fun requestAllowed(): Boolean =
        !closed && status == AdConsentCheck.ADS_ALLOWED && (!live || info.permitsAds())

    fun update(userInitiated: Boolean = false, fromPrivacyOptions: Boolean = false) {
        if (!live || closed || busy) return
        begin(userInitiated)
        val owner = activity
        val consent = info
        if (owner == null || consent == null) {
            fail(AdConsentStep.UPDATE)
            return
        }
        try {
            consent.requestConsentInfoUpdate(owner, ConsentRequestParameters.Builder().build(), {
                if (!closed) afterUpdate(owner, consent, fromPrivacyOptions)
            }, { error -> fail(AdConsentStep.UPDATE, error) })
        } catch (_: Exception) {
            fail(AdConsentStep.UPDATE)
        }
    }

    private fun afterUpdate(owner: Activity, consent: ConsentInformation, fromPrivacyOptions: Boolean) {
        // UMP already knows whether a form is needed. Unknown status cannot authorize ads.
        if (consent.consentStatus != ConsentInformation.ConsentStatus.REQUIRED) {
            finish()
            // UMP starts preloading privacy options after posting the update callback.
            if (fromPrivacyOptions) {
                notice = if (optionsRequired) R.string.ads_privacy_options_updated
                else R.string.ads_privacy_options_not_required
            }
            return
        }
        try {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(owner) { error ->
                finishForm(AdConsentStep.FORM, error)
            }
        } catch (_: Exception) {
            fail(AdConsentStep.FORM)
        }
    }

    fun options() {
        val owner = activity ?: return
        if (closed || busy || !optionsRequired) return
        if (failure?.step == AdConsentStep.UPDATE) {
            update(userInitiated = true, fromPrivacyOptions = true)
            return
        }
        begin(userInitiated = true)
        showOptions(owner)
    }

    private fun showOptions(owner: Activity) {
        try {
            UserMessagingPlatform.showPrivacyOptionsForm(owner) { error ->
                finishForm(AdConsentStep.OPTIONS, error)
            }
        } catch (_: Exception) {
            fail(AdConsentStep.OPTIONS)
        }
    }

    private fun begin(userInitiated: Boolean) {
        if (userInitiated) userRequested = true
        failure = null
        notice = null
        status = AdConsentCheck.CHECKING
    }

    private fun finishForm(step: AdConsentStep, error: FormError?) {
        if (error == null) finish() else fail(step, error)
    }

    private fun fail(step: AdConsentStep, error: FormError? = null) {
        if (closed) return
        val allowAds = when (step) {
            // The SDK also reports HTTP error responses as INTERNET_ERROR.
            AdConsentStep.UPDATE -> when (error?.errorCode) {
                FormError.ErrorCode.INTERNET_ERROR, FormError.ErrorCode.TIME_OUT -> info.permitsAds()
                else -> false
            }
            // Failure to open or complete this form is separate from UMP's ad permission.
            AdConsentStep.OPTIONS -> info.permitsAds()
            AdConsentStep.FORM -> false
        }
        finish(failure = AdConsentFailure(step, error), allowAds = allowAds)
    }

    private fun finish(
        failure: AdConsentFailure? = null,
        allowAds: Boolean = failure == null && info.permitsAds()
    ) {
        if (closed) return
        this.failure = failure
        optionsRequired = (failure?.step != AdConsentStep.UPDATE || allowAds) && info.requiresPrivacyOptions()
        status = when {
            allowAds -> AdConsentCheck.ADS_ALLOWED
            failure != null && failure.step != AdConsentStep.OPTIONS -> AdConsentCheck.FAILED
            else -> AdConsentCheck.ADS_UNAVAILABLE
        }
    }

    fun close() {
        closed = true
    }
}

private fun ConsentInformation?.requiresPrivacyOptions(): Boolean =
    this?.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

private fun ConsentInformation?.permitsAds(): Boolean {
    if (this == null) return false
    return when (consentStatus) {
        ConsentInformation.ConsentStatus.NOT_REQUIRED, ConsentInformation.ConsentStatus.OBTAINED -> canRequestAds()
        else -> false
    }
}

internal val LocalAdvertisingPrivacy=staticCompositionLocalOf { AdvertisingPrivacyController(null) }
private fun Context.activity():Activity? {
    var candidate:Context=this
    while(candidate is ContextWrapper){if(candidate is Activity)return candidate;candidate=candidate.baseContext}
    return candidate as? Activity
}
@Composable internal fun AdvertisingPrivacyHost(content:@Composable ()->Unit) {
    val activity=LocalContext.current.activity()
    val controller=remember(activity){AdvertisingPrivacyController(activity)}
    LaunchedEffect(controller){controller.update()}
    DisposableEffect(controller){onDispose{controller.close()}}
    CompositionLocalProvider(LocalAdvertisingPrivacy provides controller,content=content)
}
@Composable
internal fun AdvertisingPrivacyOptions() {
    if (BuildConfig.AD_MODE != "production") return
    val controller = LocalAdvertisingPrivacy.current
    val status = controller.status
    val busy = status == AdConsentCheck.CHECKING

    if (controller.optionsRequired) {
        OutlinedButton(onClick = controller::options, enabled = !busy) {
            Text(stringResource(R.string.ads_privacy_options))
        }
    }

    val failure = controller.failure
    val showRecovery = (busy && controller.userRequested) || failure != null ||
        status == AdConsentCheck.FAILED || status == AdConsentCheck.ADS_UNAVAILABLE
    if (showRecovery) {
        val message = when (status) {
            AdConsentCheck.CHECKING -> stringResource(R.string.ads_privacy_checking)
            AdConsentCheck.ADS_ALLOWED -> if (failure?.step == AdConsentStep.UPDATE) {
                stringResource(R.string.ads_privacy_cached)
            } else null
            AdConsentCheck.ADS_UNAVAILABLE -> stringResource(R.string.ads_privacy_blocked)
            AdConsentCheck.FAILED -> stringResource(R.string.ads_privacy_unavailable)
            AdConsentCheck.NOT_STARTED -> null
        }
        message?.let {
            Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
    controller.notice?.let {
        Text(stringResource(it), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    if (showRecovery) {
        failure?.let {
            Text(stringResource(it.step.failureMessage))
            it.reason?.let { reason -> Text(stringResource(reason)) }
            it.code?.let { code -> Text(stringResource(R.string.ads_privacy_error, code)) }
        }
        OutlinedButton(onClick = { controller.update(userInitiated = true) }, enabled = !busy) {
            Text(stringResource(R.string.ads_privacy_retry))
        }
    }
}
