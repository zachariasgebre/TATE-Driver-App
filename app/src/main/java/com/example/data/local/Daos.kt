package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DriverDao {
    @Query("SELECT * FROM driver_profile WHERE id = 1")
    fun observeProfile(): Flow<DriverProfileEntity?>

    @Query("SELECT * FROM driver_profile WHERE id = 1")
    suspend fun getProfile(): DriverProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: DriverProfileEntity)
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)
}

@Dao
interface TripDao {
    @Query("SELECT * FROM trips ORDER BY startedAt DESC, id DESC")
    fun observeAllTrips(): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips ORDER BY startedAt DESC, id DESC")
    suspend fun getAllTrips(): List<TripEntity>

    @Query("SELECT * FROM trips WHERE isActive = 1 ORDER BY startedAt DESC LIMIT 1")
    fun observeActiveTrip(): Flow<TripEntity?>

    @Query("SELECT * FROM trips WHERE isActive = 1 ORDER BY startedAt DESC LIMIT 1")
    suspend fun getActiveTrip(): TripEntity?

    @Query("SELECT * FROM trips WHERE isActive = 1 ORDER BY startedAt ASC, id ASC")
    suspend fun getActiveTrips(): List<TripEntity>

    @Query("SELECT * FROM trips WHERE id = :id")
    suspend fun getTripById(id: Long): TripEntity?

    @Query("SELECT DISTINCT dayKey FROM trips")
    suspend fun getDistinctDayKeys(): List<String>

    @Query("SELECT COALESCE(MAX(tripNumber), 0) FROM trips WHERE dayKey = :dayKey")
    suspend fun getMaxTripNumberForDay(dayKey: String): Int

    @Query("UPDATE trips SET isActive = 0, endedAt = :endedAt WHERE isActive = 1")
    suspend fun closeActiveTrips(endedAt: Long)

    @Query("UPDATE trips SET isActive = 0, endedAt = :endedAt WHERE id = :tripId")
    suspend fun closeTripById(tripId: Long, endedAt: Long)

    @Query("UPDATE trips SET label = :label WHERE id = :tripId")
    suspend fun updateTripLabel(tripId: Long, label: String)

    @Query(
        "UPDATE trips SET " +
            "telebirrAmountEtb = MAX(0.0, telebirrAmountEtb + :deltaTelebirrEtb), " +
            "telebirrCount = MAX(0, telebirrCount + :deltaTelebirrCount), " +
            "cashAmountEtb = MAX(0.0, cashAmountEtb + :deltaCashEtb), " +
            "cashCount = MAX(0, cashCount + :deltaCashCount) " +
            "WHERE id = :tripId"
    )
    suspend fun applyDeltaToTrip(
        tripId: Long,
        deltaTelebirrEtb: Double,
        deltaTelebirrCount: Int,
        deltaCashEtb: Double,
        deltaCashCount: Int,
    )

    @Query(
        "UPDATE trips SET " +
            "telebirrAmountEtb = 0.0, " +
            "telebirrCount = 0, " +
            "cashAmountEtb = 0.0, " +
            "cashCount = 0, " +
            "securityEpochId = NULL, " +
            "sealedPayloadBase64 = NULL " +
            "WHERE isProtected = 1"
    )
    suspend fun redactAllProtectedFinancials()

    @Insert
    suspend fun insertTrip(trip: TripEntity): Long

    @Update
    suspend fun updateTrip(trip: TripEntity)
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC, id DESC")
    fun observeRecentTransactions(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getById(id: Long): TransactionEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM transactions WHERE telebirrTxId = :txId)")
    suspend fun existsByTelebirrTxId(txId: String): Boolean

    @Query("SELECT DISTINCT dayKey FROM transactions")
    suspend fun getDistinctDayKeys(): List<String>

    @Query("SELECT COUNT(*) FROM transactions WHERE dayKey = :dayKey")
    suspend fun countForDay(dayKey: String): Int

    @Query(
        "DELETE FROM transactions WHERE dayKey = :dayKey AND id NOT IN " +
            "(SELECT id FROM transactions WHERE dayKey = :dayKey ORDER BY timestamp DESC, id DESC LIMIT :limit)"
    )
    suspend fun pruneExcessForDay(dayKey: String, limit: Int): Int

    @Insert
    suspend fun insert(transaction: TransactionEntity): Long

    @Update
    suspend fun update(transaction: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface SeenTelebirrDao {
    @Query("SELECT EXISTS(SELECT 1 FROM seen_telebirr_ids WHERE txId = :txId)")
    suspend fun exists(txId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: SeenTelebirrTxEntity): Long
}

@Dao
interface DailyAggregateDao {
    @Query("SELECT * FROM daily_aggregates ORDER BY dayKey DESC")
    fun observeAll(): Flow<List<DailyAggregateEntity>>

    @Query("SELECT * FROM daily_aggregates ORDER BY dayKey DESC")
    suspend fun getAll(): List<DailyAggregateEntity>

    @Query("SELECT * FROM daily_aggregates WHERE dayKey = :dayKey")
    suspend fun getByDayKey(dayKey: String): DailyAggregateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(aggregate: DailyAggregateEntity)

    @Query("DELETE FROM daily_aggregates WHERE isProtected = 1 AND securityEpochId != :activeEpochId")
    suspend fun deleteOrphanedProtected(activeEpochId: String)

    @Query("DELETE FROM daily_aggregates WHERE isProtected = 1")
    suspend fun deleteAllProtected()
}

@Dao
interface SealedReportDeltaDao {
    @Query("SELECT * FROM sealed_report_deltas WHERE securityEpochId = :epochId ORDER BY id ASC")
    suspend fun getForEpoch(epochId: String): List<SealedReportDeltaEntity>

    @Query("SELECT * FROM sealed_report_deltas ORDER BY id ASC")
    fun observeAll(): Flow<List<SealedReportDeltaEntity>>

    @Insert
    suspend fun insert(delta: SealedReportDeltaEntity): Long

    @Query("DELETE FROM sealed_report_deltas WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM sealed_report_deltas")
    suspend fun deleteAll()
}

@Dao
interface SecurityDao {
    @Query("SELECT * FROM security_config WHERE id = 1")
    fun observeConfig(): Flow<SecurityConfigEntity?>

    @Query("SELECT * FROM security_config WHERE id = 1")
    suspend fun getConfig(): SecurityConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: SecurityConfigEntity)
}

@Dao
interface UsedActivationTokenDao {
    @Query("SELECT EXISTS(SELECT 1 FROM used_activation_tokens WHERE tokenDigestSha256 = :digest OR tokenId = :tokenId)")
    suspend fun existsByDigestOrTokenId(digest: String, tokenId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: UsedActivationTokenEntity): Long
}
