package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GameSpaceRepository(context: Context) {
    private val db = GameBoostDatabase.getDatabase(context)
    private val dao = db.gameSpaceDao()
    private val networkDao = db.networkHistoryDao()

    val profilesFlow: Flow<List<GameProfile>> = dao.getAllGameProfilesFlow()
        .map { entities ->
            if (entities.isEmpty()) {
                GameProfilesRepository.getDefaultProfiles()
            } else {
                entities.map { it.toDomain() }
            }
        }

    val sessionsFlow: Flow<List<BenchmarkSessionReport>> = dao.getAllSessionReportsFlow()
        .map { entities -> entities.map { it.toDomain() } }

    val benchmarkLabResultsFlow: Flow<List<BenchmarkLabRunResult>> = dao.getAllBenchmarkLabResultsFlow()
        .map { entities -> entities.map { BenchmarkLabRunResult.fromEntity(it) } }

    val advisorRecommendationsFlow: Flow<List<AdvisorRecommendation>> = dao.getAllAdvisorRecommendationsFlow()
        .map { entities -> entities.map { AdvisorRecommendation.fromEntity(it) } }

    val networkHistoryFlow: Flow<List<NetworkHistoryRecord>> = networkDao.getHistoryFlow()
        .map { entities ->
            val domain = entities.map { it.toDomain() }
            NetworkMonitor.setHistory(domain)
            domain
        }

    suspend fun initializeDefaultsIfNeeded() {
        val existing = dao.getAllGameProfiles()
        if (existing.isEmpty()) {
            val entities = GameProfilesRepository.getDefaultProfiles().map { GameProfileEntity.fromDomain(it) }
            if (entities.isNotEmpty()) {
                dao.insertGameProfiles(entities)
                ZeroXWorkloadCounters.dbBatchedProfileTransactions.incrementAndGet()
            }
        }
        val persistedNet = networkDao.getHistory()
        if (persistedNet.isNotEmpty()) {
            NetworkMonitor.setHistory(persistedNet.map { it.toDomain() })
        }
    }

    suspend fun saveProfile(profile: GameProfile) {
        dao.insertGameProfile(GameProfileEntity.fromDomain(profile))
    }

    suspend fun saveProfilesBatch(profiles: List<GameProfile>) {
        if (profiles.isEmpty()) return
        dao.insertGameProfiles(profiles.map { GameProfileEntity.fromDomain(it) })
        ZeroXWorkloadCounters.dbBatchedProfileTransactions.incrementAndGet()
    }

    suspend fun deleteProfile(id: String) {
        dao.deleteGameProfile(id)
    }

    suspend fun duplicateProfile(profile: GameProfile) {
        val duplicated = profile.copy(
            id = "game_dup_${System.currentTimeMillis()}",
            name = "${profile.name} (Copy)",
            isFavorite = false
        )
        dao.insertGameProfile(GameProfileEntity.fromDomain(duplicated))
    }

    suspend fun saveSessionReport(report: BenchmarkSessionReport) {
        val sanitizedFps = report.userReportedFps?.let { fps ->
            (ManualFpsValidator.validateNumber(fps) as? ManualFpsValidationResult.Valid)?.fps
        }
        val safeReport = if (sanitizedFps == report.userReportedFps) report else report.copy(userReportedFps = sanitizedFps)
        dao.insertSessionReport(SessionReportEntity.fromDomain(safeReport))
        BenchmarkRepository.addSession(safeReport)
    }

    suspend fun updateSessionUserReportedFps(sessionId: String, userReportedFps: Float?): Boolean {
        if (sessionId.isBlank()) return false
        val validatedFps = if (userReportedFps == null) {
            null
        } else {
            when (val res = ManualFpsValidator.validateNumber(userReportedFps)) {
                is ManualFpsValidationResult.Valid -> res.fps
                is ManualFpsValidationResult.Invalid -> return false
            }
        }
        val updatedRows = dao.updateUserReportedFps(sessionId, validatedFps)
        if (updatedRows > 0) {
            BenchmarkRepository.updateUserReportedFps(sessionId, validatedFps)
            return true
        }
        return false
    }

    suspend fun clearSessions() {
        dao.clearSessionReports()
        BenchmarkRepository.clearHistory()
    }

    suspend fun saveBenchmarkLabResult(result: BenchmarkLabRunResult) {
        dao.insertBenchmarkLabResult(result.toEntity())
    }

    suspend fun clearBenchmarkLabResults() {
        dao.clearBenchmarkLabResults()
    }

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var advisorWriteCountForTesting: Int = 0

    private val advisorCacheLock = Any()
    private var lastSyncedAdvisorSignatures: Map<String, String>? = null

    suspend fun getAllAdvisorRecommendations(): List<AdvisorRecommendation> {
        return dao.getAllAdvisorRecommendations().map { AdvisorRecommendation.fromEntity(it) }
    }

    suspend fun deduplicateAdvisorRecommendations() {
        val all = dao.getAllAdvisorRecommendations()
        if (all.size <= 1) return
        val grouped = all.groupBy { it.ruleId }
        for ((ruleId, rows) in grouped) {
            if (rows.size > 1) {
                // Keep the row with deterministic id if present, otherwise the most recent timestamp
                val keeper = rows.firstOrNull { it.id == "rec_$ruleId" } ?: rows.maxByOrNull { it.timestamp }
                if (keeper != null) {
                    val anyDismissed = rows.any { it.isDismissed }
                    if (anyDismissed && !keeper.isDismissed) {
                        dao.insertAdvisorRecommendation(keeper.copy(isDismissed = true))
                    }
                    dao.deleteDuplicateRecommendationsForRule(ruleId, keeper.id)
                }
            }
        }
        synchronized(advisorCacheLock) { lastSyncedAdvisorSignatures = null }
    }

    private fun AdvisorRecommendation.contentSignature(): String =
        "$id|$ruleId|$title|$measuredFact|$possibleCausesAndOutcomes|$suggestedAction|${severity.name}"

    private fun AdvisorRecommendationEntity.contentSignature(): String =
        "$id|$ruleId|$title|$measuredFact|$possibleCausesAndOutcomes|$suggestedAction|$severity"

    suspend fun syncActiveAdvisorRecommendations(recs: List<AdvisorRecommendation>) {
        if (recs.isEmpty()) return
        val desiredByRule = recs.associate { it.ruleId to it.contentSignature() }
        val matchesMemory = synchronized(advisorCacheLock) {
            lastSyncedAdvisorSignatures == desiredByRule
        }
        if (matchesMemory) return

        val existingByRule = dao.getAllAdvisorRecommendations().groupBy { it.ruleId }
        for (rec in recs) {
            val rows = existingByRule[rec.ruleId].orEmpty()
            val targetSig = desiredByRule[rec.ruleId]
            val alreadySynced = rows.size == 1 && rows[0].contentSignature() == targetSig
            if (!alreadySynced) {
                if (rows.any { it.id != rec.id }) {
                    dao.deleteDuplicateRecommendationsForRule(rec.ruleId, rec.id)
                }
                dao.insertAdvisorRecommendation(rec.toEntity())
                advisorWriteCountForTesting++
            }
        }
        synchronized(advisorCacheLock) {
            lastSyncedAdvisorSignatures = desiredByRule
        }
    }

    suspend fun saveAdvisorRecommendation(rec: AdvisorRecommendation) {
        synchronized(advisorCacheLock) { lastSyncedAdvisorSignatures = null }
        dao.deleteDuplicateRecommendationsForRule(rec.ruleId, rec.id)
        dao.insertAdvisorRecommendation(rec.toEntity())
        advisorWriteCountForTesting++
    }

    suspend fun dismissAdvisorRecommendationByRuleId(ruleId: String) {
        synchronized(advisorCacheLock) { lastSyncedAdvisorSignatures = null }
        dao.dismissRecommendationByRuleId(ruleId)
    }

    suspend fun resetDismissedAdvisorRecommendations() {
        synchronized(advisorCacheLock) { lastSyncedAdvisorSignatures = null }
        dao.resetDismissedRecommendations()
    }

    suspend fun clearAdvisorRecommendations() {
        synchronized(advisorCacheLock) { lastSyncedAdvisorSignatures = null }
        dao.clearAdvisorRecommendations()
    }

    suspend fun saveNetworkRecord(record: NetworkHistoryRecord) {
        NetworkMonitor.addHistoryRecord(record)
        networkDao.insertHistory(NetworkHistoryEntity.fromDomain(record))
    }

    suspend fun clearNetworkHistory() {
        NetworkMonitor.setHistory(emptyList())
        networkDao.clearHistory()
    }
}
