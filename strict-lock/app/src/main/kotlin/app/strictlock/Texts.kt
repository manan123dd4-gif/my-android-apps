package app.strictlock

import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import android.text.format.DateFormat
import android.text.format.DateUtils
import app.strictlock.core.EndReason
import java.util.Date

object Texts {
    /** 1:04:09 or 4:09. Rounded up, so it never shows zero while time is left. */
    fun countdown(ms: Long): String = DateUtils.formatElapsedTime((ms + 999) / 1_000)

    fun clock(context: Context, wallMs: Long): String {
        val time = DateFormat.getTimeFormat(context).format(Date(wallMs))
        return if (DateUtils.isToday(wallMs)) time else "$time tomorrow"
    }

    fun until(context: Context, endWallMs: Long): String = "Until ${clock(context, endWallMs)}"

    fun minutes(ms: Long): String {
        val total = ms / 60_000
        val hours = total / 60
        val rest = total % 60
        return when {
            hours == 0L -> "$rest min"
            rest == 0L -> "$hours h"
            else -> "$hours h $rest min"
        }
    }

    fun testEndButton(waitMs: Long?): String =
        if (waitMs == null) "End test lock (60-second wait)" else "Ending in ${(waitMs + 999) / 1_000} s. Tap to cancel"

    fun ended(reason: EndReason): String = when (reason) {
        EndReason.TIME_UP -> "The last lock finished because its time was up."
        EndReason.TEST_BUTTON -> "The last lock was ended with the test button."
        EndReason.DATA_DAMAGED -> "The last lock ended early because its saved data was damaged."
        EndReason.PERMISSION_LOST -> "The last lock ended early because a needed permission was switched off."
        EndReason.REPEATED_CRASHES -> "The last lock ended early because StrictLock crashed three times in five minutes."
    }
}

fun phoneIntent(context: Context): Intent =
    Intent(Intent.ACTION_DIAL)
        .setPackage(context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
