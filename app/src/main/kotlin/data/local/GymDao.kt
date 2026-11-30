package br.com.ryuukossei.gymprogress.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class GymDao {
    @Query("""
        SELECT s.publicId AS sessionId, s.startedAt, s.finishedAt,
               e.publicId AS exerciseId, e.name AS exerciseName, ss.setNumber,
               ss.performedRepetitions AS reps, ss.performedWeight AS weight
        FROM sessions s LEFT JOIN session_sets ss ON ss.sessionPublicId = s.publicId
        LEFT JOIN workout_exercises we ON we.publicId = ss.workoutExercisePublicId
        LEFT JOIN exercises e ON e.publicId = we.exercisePublicId
        WHERE s.finishedAt IS NOT NULL AND s.startedAt >= :start AND s.startedAt < :end
        ORDER BY s.startedAt, s.publicId, ss.setNumber, ss.publicId
    """)
    abstract fun statistics(start: Long, end: Long): Flow<List<StatRow>>


    // ===== Leitura (telas) =====

    @Query("""
        SELECT w.publicId AS workoutPublicId,
            (SELECT COUNT(*) FROM workout_exercises we WHERE we.workoutPublicId = w.publicId AND we.removedAt IS NULL) AS exerciseCount,
            COALESCE((SELECT SUM(we.sets) FROM workout_exercises we WHERE we.workoutPublicId = w.publicId AND we.removedAt IS NULL), 0) AS plannedSets
        FROM workouts w
    """)
    abstract fun observeWorkoutOverviews(): Flow<List<WorkoutOverviewRow>>

    @Query("SELECT COUNT(*) FROM sessions WHERE finishedAt IS NULL")
    abstract suspend fun countInProgressSessions(): Int

    @Query("SELECT * FROM sessions WHERE workoutPublicId = :workoutId AND finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    abstract suspend fun findInProgressSession(workoutId: String): SessionEntity?


    @Query("SELECT * FROM workouts")
    abstract fun observeWorkouts(): Flow<List<WorkoutEntity>>

    @Query("SELECT * FROM workouts WHERE publicId = :workoutId")
    abstract fun observeWorkout(workoutId: String): Flow<WorkoutEntity?>

    @Query(
        """
        SELECT we.publicId, we.exercisePublicId, e.name AS exerciseName, we.sets, we.repetitions,
               we.weight, we.restTimeSeconds, we.notes, we.sortOrder
        FROM workout_exercises we
        JOIN exercises e ON e.publicId = we.exercisePublicId
        WHERE we.workoutPublicId = :workoutId AND we.removedAt IS NULL
        ORDER BY we.sortOrder
        """
    )
    abstract fun observePlannedExercises(workoutId: String): Flow<List<PlannedExerciseRow>>

    @Query(
        """
        SELECT etm.exercisePublicId, tm.name AS muscleName
        FROM exercise_target_muscles etm
        JOIN target_muscles tm ON tm.id = etm.targetMuscleId
        ORDER BY tm.id
        """
    )
    abstract fun observeExerciseMuscles(): Flow<List<ExerciseMuscleRow>>

    @Query(
        """
        SELECT s.publicId, s.workoutPublicId, w.name AS workoutName, s.startedAt, s.finishedAt, s.pendingSync,
               (SELECT COUNT(*) FROM session_sets x WHERE x.sessionPublicId = s.publicId) AS setCount
        FROM sessions s
        JOIN workouts w ON w.publicId = s.workoutPublicId
        ORDER BY s.startedAt DESC
        """
    )
    abstract fun observeSessionSummaries(): Flow<List<SessionSummaryRow>>

    @Query(
        """
        SELECT s.publicId, s.workoutPublicId, w.name AS workoutName, s.startedAt, s.finishedAt, s.pendingSync,
               (SELECT COUNT(*) FROM session_sets x WHERE x.sessionPublicId = s.publicId) AS setCount
        FROM sessions s
        JOIN workouts w ON w.publicId = s.workoutPublicId
        WHERE s.publicId = :sessionId
        """
    )
    abstract fun observeSessionSummary(sessionId: String): Flow<SessionSummaryRow?>

    @Query(
        """
        SELECT x.publicId, x.workoutExercisePublicId, e.name AS exerciseName, we.sortOrder AS exerciseOrder,
               x.setNumber, x.performedRepetitions, x.performedWeight
        FROM session_sets x
        JOIN workout_exercises we ON we.publicId = x.workoutExercisePublicId
        JOIN exercises e ON e.publicId = we.exercisePublicId
        WHERE x.sessionPublicId = :sessionId
        ORDER BY we.sortOrder, x.workoutExercisePublicId, x.setNumber
        """
    )
    abstract fun observeSessionSets(sessionId: String): Flow<List<SessionSetRow>>

    @Query(
        """
        SELECT
            (SELECT COUNT(*) FROM exercises) AS exercises,
            (SELECT COUNT(*) FROM workouts) AS workouts,
            (SELECT COUNT(*) FROM sessions) AS sessions,
            (SELECT COUNT(*) FROM session_sets) AS sets
        """
    )
    abstract fun observeCounts(): Flow<LocalCounts>

    @Query("""SELECT (SELECT COUNT(*) FROM exercises) AS exercises,
        (SELECT COUNT(*) FROM workouts) AS workouts,
        (SELECT COUNT(*) FROM sessions) AS sessions,
        (SELECT COUNT(*) FROM session_sets) AS sets""")
    abstract suspend fun getCounts(): LocalCounts


    // ===== Biblioteca de exercícios =====

    @Query("SELECT * FROM exercises") abstract fun observeExercises(): Flow<List<ExerciseEntity>>
    @Query("SELECT * FROM target_muscles ORDER BY id") abstract fun observeTargetMuscles(): Flow<List<TargetMuscleEntity>>
    @Query("SELECT * FROM exercise_target_muscles") abstract fun observeExerciseMuscleLinks(): Flow<List<ExerciseTargetMuscleEntity>>

    /** Quantos treinos usam cada exercício hoje (exercícios removidos do treino não contam). */
    @Query(
        """
        SELECT exercisePublicId, COUNT(DISTINCT workoutPublicId) AS workoutCount
        FROM workout_exercises WHERE removedAt IS NULL
        GROUP BY exercisePublicId
        """
    )
    abstract fun observeExerciseUsage(): Flow<List<ExerciseUsageRow>>

    @Query("SELECT * FROM exercises WHERE publicId = :id") abstract suspend fun getExercise(id: String): ExerciseEntity?

    @Query("SELECT * FROM exercises WHERE name = :name COLLATE NOCASE AND publicId != :exceptId LIMIT 1")
    abstract suspend fun findExerciseByName(name: String, exceptId: String): ExerciseEntity?

    /** Referências ao exercício em treinos, incluindo os já removidos do treino (que têm histórico). */
    @Query("SELECT COUNT(*) FROM workout_exercises WHERE exercisePublicId = :id")
    abstract suspend fun countWorkoutExercisesOfExercise(id: String): Int

    @Upsert abstract suspend fun upsertExercise(exercise: ExerciseEntity)
    @Query("DELETE FROM exercise_target_muscles WHERE exercisePublicId = :id") abstract suspend fun deleteMusclesOfExercise(id: String)
    @Query("DELETE FROM exercises WHERE publicId = :id") abstract suspend fun deleteExercise(id: String)

    // ===== Treinos e planejamento =====

    @Query("SELECT * FROM workouts WHERE publicId = :id") abstract suspend fun getWorkout(id: String): WorkoutEntity?
    @Query("SELECT * FROM workout_exercises WHERE publicId = :id") abstract suspend fun getWorkoutExercise(id: String): WorkoutExerciseEntity?

    @Query("SELECT * FROM workout_exercises WHERE workoutPublicId = :workoutId AND removedAt IS NULL ORDER BY sortOrder")
    abstract suspend fun activeWorkoutExercises(workoutId: String): List<WorkoutExerciseEntity>

    // @Upsert (e não REPLACE): treinos e exercícios planejados têm registros filhos.
    @Upsert abstract suspend fun upsertWorkout(workout: WorkoutEntity)
    @Upsert abstract suspend fun upsertWorkoutExercise(item: WorkoutExerciseEntity)

    /** Adiciona um exercício ao fim do treino. */
    @Transaction
    open suspend fun addWorkoutExercise(item: WorkoutExerciseEntity) {
        val nextOrder = (activeWorkoutExercises(item.workoutPublicId).maxOfOrNull { it.order } ?: 0) + 1
        upsertWorkoutExercise(item.copy(order = nextOrder, pendingSync = true))
    }

    /** Move um exercício uma posição para cima (-1) ou para baixo (+1) e renumera a ordem. */
    @Transaction
    open suspend fun moveWorkoutExercise(workoutId: String, id: String, direction: Int) {
        val list = activeWorkoutExercises(workoutId).toMutableList()
        val from = list.indexOfFirst { it.publicId == id }
        val to = from + direction
        if (from < 0 || to !in list.indices) return
        list.add(to, list.removeAt(from))
        list.forEachIndexed { index, item ->
            val order = index + 1
            if (item.order != order) upsertWorkoutExercise(item.copy(order = order, pendingSync = true))
        }
    }

    // ===== Execução do treino =====

    @Query("SELECT * FROM sessions WHERE publicId = :sessionId")
    abstract fun observeSession(sessionId: String): Flow<SessionEntity?>

    @Query("SELECT * FROM sessions WHERE publicId = :sessionId")
    abstract suspend fun getSession(sessionId: String): SessionEntity?

    @Query("SELECT * FROM session_sets WHERE sessionPublicId = :sessionId ORDER BY setNumber")
    abstract fun observeSetsOfSession(sessionId: String): Flow<List<SessionSetEntity>>

    @Query(
        """
        SELECT * FROM session_sets
        WHERE sessionPublicId = :sessionId AND workoutExercisePublicId = :workoutExerciseId AND setNumber = :setNumber
        LIMIT 1
        """
    )
    abstract suspend fun findSet(sessionId: String, workoutExerciseId: String, setNumber: Int): SessionSetEntity?

    /** Séries de sessões finalizadas para os exercícios informados (mais recentes primeiro). */
    @Query(
        """
        SELECT we.exercisePublicId, s.publicId AS sessionPublicId, s.startedAt,
               x.setNumber, x.performedRepetitions, x.performedWeight
        FROM session_sets x
        JOIN sessions s ON s.publicId = x.sessionPublicId
        JOIN workout_exercises we ON we.publicId = x.workoutExercisePublicId
        WHERE s.finishedAt IS NOT NULL AND s.publicId != :excludeSessionId
        ORDER BY s.startedAt DESC, x.setNumber
        """
    )
    abstract fun observePreviousSets(excludeSessionId: String): Flow<List<PreviousSetRow>>

    @Query("SELECT * FROM sessions WHERE finishedAt IS NULL AND workoutPublicId = :workoutId ORDER BY startedAt DESC LIMIT 1")
    abstract fun observeInProgressSessionOfWorkout(workoutId: String): Flow<SessionEntity?>

    // @Upsert atualiza a linha existente no lugar. NÃO usar REPLACE aqui: o REPLACE do SQLite
    // apaga a linha antiga e, pela chave estrangeira com CASCADE, apagaria as séries da sessão.
    @Upsert abstract suspend fun upsertSession(session: SessionEntity)
    @Upsert abstract suspend fun upsertSet(set: SessionSetEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertPendingDeletion(item: PendingDeletionEntity)

    @Query("DELETE FROM session_sets WHERE sessionPublicId = :sessionId") abstract suspend fun deleteSetsOfSession(sessionId: String)
    @Query("DELETE FROM session_sets WHERE sessionPublicId = :sessionId AND workoutExercisePublicId = :exerciseId AND setNumber = :number")
    abstract suspend fun deleteSet(sessionId: String, exerciseId: String, number: Int)

    @Query("DELETE FROM sessions WHERE publicId = :sessionId") abstract suspend fun deleteSession(sessionId: String)

    // ===== Pendências de sincronização =====

    @Query(
        """
        SELECT
            (SELECT COUNT(*) FROM exercises WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM workouts WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM workout_exercises WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM sessions WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM session_sets WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM pending_deletions)
        """
    )
    abstract suspend fun countPendingChanges(): Int

    @Query(
        """
        SELECT
            (SELECT COUNT(*) FROM exercises WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM workouts WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM workout_exercises WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM sessions WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM session_sets WHERE pendingSync = 1) +
            (SELECT COUNT(*) FROM pending_deletions)
        """
    )
    abstract fun observePendingChanges(): Flow<Int>

    /** Mesmos filtros usados no envio: sessões abertas e suas séries ficam fora. */
    @Query("""
        SELECT
          (SELECT COUNT(*) FROM exercises WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM workouts WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM workout_exercises WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM sessions WHERE pendingSync = 1 AND finishedAt IS NOT NULL) +
          (SELECT COUNT(*) FROM session_sets x JOIN sessions s ON s.publicId = x.sessionPublicId WHERE x.pendingSync = 1 AND s.finishedAt IS NOT NULL) +
          (SELECT COUNT(*) FROM pending_deletions)
    """)
    abstract fun observeSendableChanges(): Flow<Int>

    // ===== Envio ao servidor (etapa 4) =====
    // Sessões em andamento (e suas séries) só são enviadas depois de finalizadas.

    @Query("SELECT * FROM exercises WHERE pendingSync = 1") abstract suspend fun pendingExercises(): List<ExerciseEntity>
    @Query("SELECT * FROM workouts WHERE pendingSync = 1") abstract suspend fun pendingWorkouts(): List<WorkoutEntity>
    @Query("SELECT * FROM workout_exercises WHERE pendingSync = 1") abstract suspend fun pendingWorkoutExercises(): List<WorkoutExerciseEntity>

    @Query("SELECT * FROM pending_deletions") abstract suspend fun pendingDeletions(): List<PendingDeletionEntity>

    @Query("SELECT * FROM exercise_target_muscles WHERE exercisePublicId IN (:exerciseIds)")
    abstract suspend fun musclesOfExercises(exerciseIds: List<String>): List<ExerciseTargetMuscleEntity>

    @Query("SELECT * FROM exercises WHERE publicId IN (:ids)") abstract suspend fun exercisesByIds(ids: List<String>): List<ExerciseEntity>
    @Query("SELECT * FROM workouts WHERE publicId IN (:ids)") abstract suspend fun workoutsByIds(ids: List<String>): List<WorkoutEntity>
    @Query("SELECT * FROM workout_exercises WHERE publicId IN (:ids)") abstract suspend fun workoutExercisesByIds(ids: List<String>): List<WorkoutExerciseEntity>
    @Query("SELECT * FROM sessions WHERE publicId IN (:ids)") abstract suspend fun sessionsByIds(ids: List<String>): List<SessionEntity>
    @Query("SELECT * FROM session_sets WHERE publicId IN (:ids)") abstract suspend fun setsByIds(ids: List<String>): List<SessionSetEntity>

    @Query("UPDATE exercises SET pendingSync = 0 WHERE publicId IN (:ids)") abstract suspend fun markExercisesSynced(ids: List<String>)
    @Query("UPDATE workouts SET pendingSync = 0 WHERE publicId IN (:ids)") abstract suspend fun markWorkoutsSynced(ids: List<String>)
    @Query("UPDATE workout_exercises SET pendingSync = 0 WHERE publicId IN (:ids)") abstract suspend fun markWorkoutExercisesSynced(ids: List<String>)
    @Query("UPDATE sessions SET pendingSync = 0 WHERE publicId IN (:ids)") abstract suspend fun markSessionsSynced(ids: List<String>)
    @Query("UPDATE session_sets SET pendingSync = 0 WHERE publicId IN (:ids)") abstract suspend fun markSetsSynced(ids: List<String>)

    @Query("DELETE FROM pending_deletions WHERE entityType = :entityType AND publicId IN (:ids)")
    abstract suspend fun removePendingDeletions(entityType: String, ids: List<String>)

    // ===== Importação completa (substitui tudo) =====

    @Query("DELETE FROM session_sets") abstract suspend fun deleteAllSets()
    @Query("DELETE FROM sessions") abstract suspend fun deleteAllSessions()
    @Query("DELETE FROM workout_exercises") abstract suspend fun deleteAllWorkoutExercises()
    @Query("DELETE FROM workouts") abstract suspend fun deleteAllWorkouts()
    @Query("DELETE FROM exercise_target_muscles") abstract suspend fun deleteAllExerciseMuscles()
    @Query("DELETE FROM exercises") abstract suspend fun deleteAllExercises()
    @Query("DELETE FROM target_muscles") abstract suspend fun deleteAllTargetMuscles()
    @Query("DELETE FROM pending_deletions") abstract suspend fun deleteAllPendingDeletions()

    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertTargetMuscles(items: List<TargetMuscleEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertExercises(items: List<ExerciseEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertExerciseMuscles(items: List<ExerciseTargetMuscleEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertWorkouts(items: List<WorkoutEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertWorkoutExercises(items: List<WorkoutExerciseEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertSessions(items: List<SessionEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertSets(items: List<SessionSetEntity>)

    @Query("SELECT * FROM sessions WHERE pendingSync = 1 ORDER BY publicId")
    abstract suspend fun allPendingSessions(): List<SessionEntity>

    @Query("SELECT * FROM session_sets WHERE pendingSync = 1 ORDER BY publicId")
    abstract suspend fun allPendingSets(): List<SessionSetEntity>

    @Transaction
    open suspend fun pendingSnapshot(): PendingChangesSnapshot {
        val exercises = pendingExercises().sortedBy { it.publicId }
        val sets = allPendingSets()
        return PendingChangesSnapshot(
            exercises = exercises,
            muscles = if (exercises.isEmpty()) emptyList() else musclesOfExercises(exercises.map { it.publicId })
                .sortedWith(compareBy({ it.exercisePublicId }, { it.targetMuscleId })),
            workouts = pendingWorkouts().sortedBy { it.publicId },
            workoutExercises = pendingWorkoutExercises().sortedBy { it.publicId },
            sessions = allPendingSessions(), sets = sets,
            setParents = if (sets.isEmpty()) emptyList() else sessionsByIds(sets.map { it.sessionPublicId }.distinct()).sortedBy { it.publicId },
            deletions = pendingDeletions().sortedWith(compareBy({ it.entityType }, { it.publicId })),
        )
    }

    // ===== Operações em transação =====
    // Gravações que precisam acontecer juntas usam @Transaction do próprio Room: assim as
    // telas que observam o banco são avisadas depois que tudo foi gravado.

    /** Grava (ou atualiza) uma série confirmada. */
    @Transaction
    open suspend fun saveSet(sessionId: String, workoutExerciseId: String, setNumber: Int, reps: Int, weight: Double, newId: String) {
        val existing = findSet(sessionId, workoutExerciseId, setNumber)
        upsertSet(
            SessionSetEntity(
                publicId = existing?.publicId ?: newId,
                sessionPublicId = sessionId,
                workoutExercisePublicId = workoutExerciseId,
                setNumber = setNumber,
                performedRepetitions = reps,
                performedWeight = weight,
                pendingSync = true,
            )
        )
    }

    /** Cria ou atualiza um exercício com os músculos-alvo, marcando para envio. */
    @Transaction
    open suspend fun saveExercise(exercise: ExerciseEntity, muscleIds: List<Int>) {
        upsertExercise(exercise.copy(pendingSync = true))
        deleteMusclesOfExercise(exercise.publicId)
        insertExerciseMuscles(muscleIds.distinct().map { ExerciseTargetMuscleEntity(exercise.publicId, it) })
    }

    /**
     * Exclui um exercício que não está em nenhum treino (nem no histórico) e registra a
     * exclusão para enviar ao servidor. Devolve false se ele estiver em uso.
     */
    @Transaction
    open suspend fun deleteExerciseIfUnused(id: String, entityType: String): Boolean {
        if (countWorkoutExercisesOfExercise(id) > 0) return false
        deleteMusclesOfExercise(id)
        deleteExercise(id)
        insertPendingDeletion(PendingDeletionEntity(entityType, id))
        return true
    }

    /** Descarta uma sessão em andamento e registra a exclusão para enviar ao servidor. */
    @Transaction
    open suspend fun cancelInProgressSession(sessionId: String, entityType: String): Boolean {
        val session = getSession(sessionId) ?: return false
        if (session.finishedAt != null) return false
        deleteSetsOfSession(sessionId)
        deleteSession(sessionId)
        insertPendingDeletion(PendingDeletionEntity(entityType, sessionId))
        return true
    }

    /** Substitui todo o banco local pelos dados importados do servidor. */
    @Transaction
    open suspend fun replaceAll(
        muscles: List<TargetMuscleEntity>,
        exercises: List<ExerciseEntity>,
        exerciseMuscles: List<ExerciseTargetMuscleEntity>,
        workouts: List<WorkoutEntity>,
        workoutExercises: List<WorkoutExerciseEntity>,
        sessions: List<SessionEntity>,
        sets: List<SessionSetEntity>,
    ) {
        // Apaga dos filhos para os pais (chaves estrangeiras) e insere na ordem inversa.
        deleteAllSets()
        deleteAllSessions()
        deleteAllWorkoutExercises()
        deleteAllWorkouts()
        deleteAllExerciseMuscles()
        deleteAllExercises()
        deleteAllTargetMuscles()
        deleteAllPendingDeletions()

        insertTargetMuscles(muscles)
        insertExercises(exercises)
        insertExerciseMuscles(exerciseMuscles)
        insertWorkouts(workouts)
        insertWorkoutExercises(workoutExercises)
        insertSessions(sessions)
        insertSets(sets)
    }

    /**
     * Depois de um envio bem-sucedido, marca como enviado só o que continua igual ao
     * que foi enviado (o que mudou durante o envio fica pendente para o próximo).
     */
    @Transaction
    open suspend fun markPushed(
        exercises: List<ExerciseEntity>,
        workouts: List<WorkoutEntity>,
        workoutExercises: List<WorkoutExerciseEntity>,
        sessions: List<SessionEntity>,
        sets: List<SessionSetEntity>,
        deletedSessionIds: List<String>,
        sessionEntityType: String,
        deletedExerciseIds: List<String>,
        exerciseEntityType: String,
        deletedSetIds: List<String>,
        setEntityType: String,
    ) {
        markExercisesSynced(unchanged(exercises, exercisesByIds(exercises.map { it.publicId })) { it.publicId })
        markWorkoutsSynced(unchanged(workouts, workoutsByIds(workouts.map { it.publicId })) { it.publicId })
        markWorkoutExercisesSynced(unchanged(workoutExercises, workoutExercisesByIds(workoutExercises.map { it.publicId })) { it.publicId })
        markSessionsSynced(unchanged(sessions, sessionsByIds(sessions.map { it.publicId })) { it.publicId })
        markSetsSynced(unchanged(sets, setsByIds(sets.map { it.publicId })) { it.publicId })
        if (deletedSessionIds.isNotEmpty()) removePendingDeletions(sessionEntityType, deletedSessionIds)
        if (deletedExerciseIds.isNotEmpty()) removePendingDeletions(exerciseEntityType, deletedExerciseIds)
        if (deletedSetIds.isNotEmpty()) removePendingDeletions(setEntityType, deletedSetIds)
    }

    private fun <T> unchanged(sent: List<T>, current: List<T>, id: (T) -> String): List<String> {
        val sentById = sent.associateBy(id)
        return current.filter { sentById[id(it)] == it }.map(id)
    }
}
