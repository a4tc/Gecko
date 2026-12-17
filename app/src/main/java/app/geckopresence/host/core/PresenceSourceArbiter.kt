package app.geckopresence.host.core

/** Keeps one current candidate per automatic source class and selects active priorities. */
object PresenceSourceArbiter {
    const val SOURCE_TYPE_MANUAL = "manual"

    fun upsert(current: Map<String, PresenceUpdate>, update: PresenceUpdate): Map<String, PresenceUpdate> {
        val stackable = update.sourceType == SOURCE_TYPE_MANUAL
        val next = current.filterValues { existing ->
            existing.source != update.source &&
                (stackable || existing.sourceType != update.sourceType)
        }.toMutableMap()
        next[update.source] = update
        return next
    }

    fun removeSourceType(current: Map<String, PresenceUpdate>, sourceType: String): Map<String, PresenceUpdate> {
        return current.filterValues { it.sourceType != sourceType }
    }

    fun removeSource(current: Map<String, PresenceUpdate>, source: String): Map<String, PresenceUpdate> {
        return current.filterKeys { it != source }
    }

    fun active(
        current: Map<String, PresenceUpdate>,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): Map<String, PresenceUpdate> = current.filterValues { candidate ->
        candidate.expiresAtEpochMillis == 0L || candidate.expiresAtEpochMillis > nowEpochMillis
    }

    fun winner(
        current: Map<String, PresenceUpdate>,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): PresenceUpdate? = active(current, nowEpochMillis).values.maxWithOrNull(
        compareBy<PresenceUpdate> { it.priority }.thenBy { it.startTimestampSeconds },
    )

    fun select(
        current: Map<String, PresenceUpdate>,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): List<PresenceUpdate> {
        val ordered = active(current, nowEpochMillis).values.sortedWith(
            compareByDescending<PresenceUpdate> { it.priority }
                .thenByDescending { it.startTimestampSeconds }
                .thenBy { it.sourceType }
                .thenBy { it.source },
        )
        val seen = HashSet<PresenceActivity>()
        return ordered.filter { update ->
            val identity = PresenceActivityMapper.fromUpdate(update).copy(
                sourceId = "",
                priority = 0,
                expiresAtEpochMillis = 0L,
            )
            seen.add(identity)
        }
    }
}
