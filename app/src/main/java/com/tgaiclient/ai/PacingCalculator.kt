package com.tgaiclient.ai

import com.tgaiclient.data.db.MessageEntity
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

data class PacingSuggestion(
    val suggestedDelayMinutes: Int,
    val peerMedianMinutes: Int?,
    val summaryLabel: String
)

object PacingCalculator {
    /**
     * Analyzes how long the peer typically takes to reply after our outgoing messages (within 24h),
     * computes a strategic leverage delay (~1.2x of peer median, clamped to 7..180 min),
     * and nudges the target minute away from round multiples of 5 (:00, :05, :15, :30, :45) so timing feels organic.
     */
    fun suggestLeveragePacing(
        messagesChronological: List<MessageEntity>,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): PacingSuggestion {
        val peerResponseDelaysSec = mutableListOf<Long>()
        var lastOwnTimestamp: Long? = null

        for (msg in messagesChronological) {
            if (msg.isOutgoing) {
                // Record the last message of our outgoing burst
                lastOwnTimestamp = msg.dateEpochSec
            } else {
                val ownTs = lastOwnTimestamp
                if (ownTs != null) {
                    val delta = msg.dateEpochSec - ownTs
                    // Consider realistic conversational turns between 30s and 24h
                    if (delta in 30L..(24L * 3600L)) {
                        peerResponseDelaysSec += delta
                    }
                    lastOwnTimestamp = null
                }
            }
        }

        val medianMinutes: Int? = if (peerResponseDelaysSec.isNotEmpty()) {
            val sorted = peerResponseDelaysSec.sorted()
            val mid = sorted[sorted.size / 2]
            (mid / 60.0).roundToInt().coerceAtLeast(1)
        } else {
            null
        }

        val rawTargetMin = if (medianMinutes != null) {
            (medianMinutes * 1.2).roundToInt().coerceIn(7, 180)
        } else {
            17
        }

        val organicMinutes = avoidRoundClockMinute(rawTargetMin, nowEpochSec)
        val eta = TranscriptFormatter.formatTimeOnly(nowEpochSec + organicMinutes * 60L)
        val label = if (medianMinutes != null) {
            "По рычагу: ${formatMinutes(organicMinutes)} ($eta · его медиана ~${formatMinutes(medianMinutes)})"
        } else {
            "По рычагу: ${formatMinutes(organicMinutes)} ($eta · естественная пауза)"
        }

        return PacingSuggestion(
            suggestedDelayMinutes = organicMinutes,
            peerMedianMinutes = medianMinutes,
            summaryLabel = label
        )
    }

    internal fun avoidRoundClockMinute(delayMinutes: Int, nowEpochSec: Long): Int {
        val targetInstant = Instant.ofEpochSecond(nowEpochSec + delayMinutes * 60L)
        val minuteOfHour = targetInstant.atZone(ZoneId.systemDefault()).minute
        if (minuteOfHour % 5 != 0) return delayMinutes
        // Shift by +2 or +3 minutes so it never lands on :00, :05, :10, :15, :30, :45
        val shift = if ((nowEpochSec % 2L) == 0L) 2 else 3
        return (delayMinutes + shift).coerceAtLeast(3)
    }

    private fun formatMinutes(mins: Int): String {
        return when {
            mins < 60 -> "$mins мин"
            mins % 60 == 0 -> "${mins / 60} ч"
            else -> "${mins / 60} ч ${mins % 60} мин"
        }
    }
}
