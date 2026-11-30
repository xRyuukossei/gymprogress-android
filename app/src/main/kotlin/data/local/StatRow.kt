package br.com.ryuukossei.gymprogress.data.local

data class StatRow(
    val sessionId: String, val startedAt: Long, val finishedAt: Long,
    val exerciseId: String?, val exerciseName: String?, val setNumber: Int?,
    val reps: Int?, val weight: Double?
)
