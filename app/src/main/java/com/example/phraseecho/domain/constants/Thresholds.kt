package com.example.phraseecho.domain.constants

object TimeConstants {
    const val MINUTE_MS = 60_000L
    const val HOUR_MS = 60 * MINUTE_MS
    const val DAY_MS = 24 * HOUR_MS
    const val WEEK_MS = 7 * DAY_MS
}

object ReviewTiming {
    const val INITIAL_REVIEW_INTERVAL_MS = 4 * TimeConstants.HOUR_MS
    const val RELEARNING_THRESHOLD_MS = 12 * TimeConstants.HOUR_MS
    const val COOLING_INTERVAL_MS = 30 * TimeConstants.DAY_MS
}

object AudioThresholds {
    const val MIN_VALID_RECORDING_BYTES = 1_000L
}

