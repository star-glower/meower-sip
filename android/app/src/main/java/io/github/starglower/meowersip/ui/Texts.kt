package io.github.starglower.meowersip.ui

import android.text.format.DateUtils
import androidx.annotation.StringRes
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.CallFailure
import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.core.RegistrationProblem
import io.github.starglower.meowersip.data.ServerProblem
import io.github.starglower.meowersip.phone.PhoneNotice

@get:StringRes
val RegistrationProblem.title
    get() = when (this) {
        RegistrationProblem.CREDENTIALS -> R.string.problem_credentials_title
        RegistrationProblem.UNKNOWN_EXTENSION -> R.string.problem_extension_title
        RegistrationProblem.CERTIFICATE -> R.string.problem_certificate_title
        RegistrationProblem.UNREACHABLE -> R.string.problem_unreachable_title
        RegistrationProblem.TIMEOUT -> R.string.problem_timeout_title
        RegistrationProblem.OTHER -> R.string.problem_other_title
    }

@get:StringRes
val RegistrationProblem.advice
    get() = when (this) {
        RegistrationProblem.CREDENTIALS -> R.string.problem_credentials_advice
        RegistrationProblem.UNKNOWN_EXTENSION -> R.string.problem_extension_advice
        RegistrationProblem.CERTIFICATE -> R.string.problem_certificate_advice
        RegistrationProblem.UNREACHABLE -> R.string.problem_unreachable_advice
        RegistrationProblem.TIMEOUT -> R.string.problem_timeout_advice
        RegistrationProblem.OTHER -> R.string.problem_other_advice
    }

@get:StringRes
val LineState.text
    get() = when (this) {
        LineState.FREE -> R.string.line_free
        LineState.RINGING -> R.string.line_ringing
        LineState.BUSY -> R.string.line_busy
        LineState.OFFLINE -> R.string.line_offline
    }

@get:StringRes
val CallFailure?.text
    get() = when (this) {
        null -> R.string.call_ended
        CallFailure.BUSY -> R.string.call_failed_busy
        CallFailure.DECLINED -> R.string.call_failed_declined
        CallFailure.NOT_FOUND -> R.string.call_failed_notFound
        CallFailure.UNAVAILABLE -> R.string.call_failed_unavailable
        CallFailure.NO_ANSWER -> R.string.call_failed_noAnswer
        CallFailure.INCOMPATIBLE -> R.string.call_failed_incompatible
        CallFailure.FORBIDDEN -> R.string.call_failed_forbidden
        CallFailure.SERVER -> R.string.call_failed_server
        CallFailure.NETWORK -> R.string.call_failed_network
    }

@get:StringRes
val ServerProblem.text
    get() = when (this) {
        ServerProblem.ADDRESS -> R.string.directory_error_address
        ServerProblem.TOKEN -> R.string.directory_error_token
        ServerProblem.NOT_FOUND -> R.string.directory_error_notFound
        ServerProblem.CERTIFICATE -> R.string.directory_error_certificate
        ServerProblem.UNREACHABLE -> R.string.directory_error_unreachable
        ServerProblem.RESPONSE -> R.string.directory_error_response
    }

/** The same trouble, worded for the message list. */
@get:StringRes
val ServerProblem.voicemailText
    get() = when (this) {
        ServerProblem.NOT_FOUND -> R.string.voicemail_error_notFound
        ServerProblem.RESPONSE -> R.string.voicemail_error_response
        else -> text
    }

@get:StringRes
val PhoneNotice.text
    get() = when (this) {
        PhoneNotice.MICROPHONE -> R.string.alert_microphone
        PhoneNotice.NOT_CONNECTED -> R.string.alert_notConnected
        PhoneNotice.TRANSFER_FAILED -> R.string.alert_transferFailed
        PhoneNotice.COLLEAGUE_UNAVAILABLE -> R.string.alert_colleague
        PhoneNotice.ASK_REASON_FAILED -> R.string.alert_askReason
    }

/** "10 min. ago", "Yesterday", in the app's language. */
fun ago(milliseconds: Long): String = DateUtils.getRelativeTimeSpanString(
    milliseconds, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL,
).toString()
