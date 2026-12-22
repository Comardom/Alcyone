package com.comardom.alcyone.ui.home

import java.util.UUID

internal const val PROBE_SIZE = 3

// These counters track dispatched intents only. AlarmClock has no acknowledgement or list API.
internal data class AlarmProbeBatch(
    val target: String,
    val first: Int,
    val token: String = UUID.randomUUID().toString().take(8),
    val created: Int = 0,
    val dismissed: Int = 0,
) {
    init {
        require(first in 0..1439 && token.matches(Regex("[0-9a-f]{8}")))
        require(created in 0..PROBE_SIZE && dismissed in 0..created)
    }

    fun minute(index: Int) = (first + index * 5) % 1440
    fun label(index: Int) = "ALC${index + 1}$token"

    fun nextIndex(dismiss: Boolean): Int? = when {
        target.isBlank() -> null
        dismiss -> dismissed.takeIf { it < created }
        dismissed == 0 && created < PROBE_SIZE -> created
        else -> null
    }

    fun wasSent(dismiss: Boolean, index: Int) =
        index in 0 until (if (dismiss) dismissed else created)

    fun dispatched(dismiss: Boolean, index: Int = checkNotNull(nextIndex(dismiss))): AlarmProbeBatch {
        check(target.isNotBlank())
        // A manual retry must never advance the cursor or recreate a cleared alarm.
        if (wasSent(dismiss, index)) {
            check(dismiss || dismissed == 0)
            return this
        }
        check(index == nextIndex(dismiss))
        return if (dismiss) copy(dismissed = dismissed + 1) else copy(created = created + 1)
    }

    // SET_ALARM only accepts a time of day. Every remaining time must be the next
    // occurrence of that clock minute, including for a batch that crosses midnight.
    fun canStartAt(now: Int): Boolean {
        val offset = (first - now + 1440) % 1440
        return offset > 0 && offset + (PROBE_SIZE - 1) * 5 < 1440
    }
}
