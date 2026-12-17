package com.yosikou.hagemashi

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
    var errorCode by mutableStateOf<Int?>(null)
        private set

    private val busy get() = status == AdConsentCheck.CHECKING
    private var closed = false
    private var updated = false

    fun requestAllowed(): Boolean =
        !closed && status == AdConsentCheck.ADS_ALLOWED && (!live || info?.canRequestAds() == true)

    fun update(userInitiated: Boolean = false) {
        if (!live || closed || busy) return
        begin(userInitiated)
        updated = false
        val owner = activity
        val consent = info
        if (owner == null || consent == null) {
            finish(success = false)
            return
        }
        try {
            consent.requestConsentInfoUpdate(owner, ConsentRequestParameters.Builder().build(), {
                if (!closed) {
                    updated = true
                    try {
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(owner, ::finishForm)
                    } catch (_: Exception) {
                        finish(success = false)
                    }
                }
            }, { error -> finish(success = false, code = error.errorCode) })
        } catch (_: Exception) {
            finish(success = false)
        }
    }

    fun options() {
        if (closed || busy || !optionsRequired || activity == null) return
        begin(userInitiated = true)
        try {
            UserMessagingPlatform.showPrivacyOptionsForm(activity, ::finishForm)
        } catch (_: Exception) {
            finish(success = false)
        }
    }

    private fun begin(userInitiated: Boolean) {
        if (userInitiated) userRequested = true
        errorCode = null
        status = AdConsentCheck.CHECKING
    }

    private fun finishForm(error: FormError?) {
        finish(success = error == null, code = error?.errorCode)
    }

    private fun finish(success: Boolean, code: Int? = null) {
        if (closed) return
        errorCode = code
        optionsRequired = updated &&
            info?.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        status = when {
            !success -> AdConsentCheck.FAILED
            updated && info?.canRequestAds() == true -> AdConsentCheck.ADS_ALLOWED
            else -> AdConsentCheck.ADS_UNAVAILABLE
        }
    }

    fun close() {
        closed = true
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

    val showStatus = controller.userRequested ||
        status == AdConsentCheck.FAILED || status == AdConsentCheck.ADS_UNAVAILABLE
    if (showStatus) {
        val message = when (status) {
            AdConsentCheck.CHECKING -> stringResource(R.string.ads_privacy_checking)
            AdConsentCheck.ADS_ALLOWED -> stringResource(R.string.ads_privacy_confirmed)
            AdConsentCheck.ADS_UNAVAILABLE -> stringResource(R.string.ads_privacy_blocked)
            AdConsentCheck.FAILED -> stringResource(R.string.ads_privacy_unavailable)
            AdConsentCheck.NOT_STARTED -> return
        }
        Text(message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        controller.errorCode?.let { Text(stringResource(R.string.ads_privacy_error, it)) }
        OutlinedButton(onClick = { controller.update(userInitiated = true) }, enabled = !busy) {
            Text(stringResource(R.string.ads_privacy_retry))
        }
    }
}
