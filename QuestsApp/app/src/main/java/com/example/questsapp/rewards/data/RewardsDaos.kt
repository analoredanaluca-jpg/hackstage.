package com.example.questsapp.rewards.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RewardDao {
    @Query("SELECT * FROM rewards ORDER BY sortOrder")
    fun observeAll(): Flow<List<RewardEntity>>

    @Query("SELECT * FROM rewards WHERE id = :id")
    suspend fun getById(id: String): RewardEntity?

    @Query("SELECT * FROM rewards")
    suspend fun getAll(): List<RewardEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<RewardEntity>)

    @Update
    suspend fun update(item: RewardEntity)

    /** Atomic: întoarce 1 dacă a scăzut stocul, 0 dacă era deja epuizat. Stocul null (nelimitat) nu se atinge. */
    @Query("UPDATE rewards SET stockRemaining = stockRemaining - 1 WHERE id = :id AND stockRemaining > 0")
    suspend fun decrementStock(id: String): Int
}

@Dao
interface ClaimedRewardDao {
    @Query("SELECT * FROM claimed_rewards ORDER BY claimedAt DESC")
    fun observeAll(): Flow<List<ClaimedRewardEntity>>

    @Query("SELECT * FROM claimed_rewards WHERE id = :id")
    suspend fun getById(id: String): ClaimedRewardEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: ClaimedRewardEntity)

    @Query("SELECT COUNT(*) FROM claimed_rewards WHERE voucherCode = :code")
    suspend fun countByCode(code: String): Int

    @Query("DELETE FROM claimed_rewards WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE claimed_rewards SET status = 'SYNCED' WHERE id = :id AND status = 'CLAIMED_LOCAL'")
    suspend fun markSynced(id: String)

    @Query("UPDATE claimed_rewards SET status = 'REDEEMED', redeemedAt = :at WHERE id = :id AND status != 'REDEEMED'")
    suspend fun markRedeemed(id: String, at: Long): Int
}

@Dao
interface RaffleEntryDao {
    @Query("SELECT * FROM raffle_entries ORDER BY enteredAt DESC")
    fun observeAll(): Flow<List<RaffleEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: RaffleEntryEntity)

    @Query("SELECT * FROM raffle_entries WHERE id = :id")
    suspend fun getById(id: String): RaffleEntryEntity?

    @Query("DELETE FROM raffle_entries WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE raffle_entries SET synced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)
}

@Dao
interface SyncQueueDao {
    @Insert
    suspend fun insert(item: SyncQueueEntity): Long

    @Query("SELECT * FROM sync_queue ORDER BY id LIMIT :limit")
    suspend fun getPending(limit: Int = 50): List<SyncQueueEntity>

    @Query("SELECT COUNT(*) FROM sync_queue")
    fun observeCount(): Flow<Int>

    @Query("DELETE FROM sync_queue WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE sync_queue SET attempts = attempts + 1, lastError = :error WHERE id = :id")
    suspend fun markFailed(id: Long, error: String?)
}

@Dao
interface XpLedgerDao {
    @Query("SELECT COALESCE(SUM(amount), 0) FROM xp_ledger")
    fun observeBalance(): Flow<Int>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM xp_ledger")
    suspend fun getBalance(): Int

    /** -1 dacă `sourceKey` există deja (deci creditul a fost acordat). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: XpLedgerEntity): Long

    /** Golește tot soldul de puncte (pentru demo: fiecare pornire începe de la 0). */
    @Query("DELETE FROM xp_ledger")
    suspend fun clearAll()

    @Query("DELETE FROM xp_ledger WHERE sourceKey = :sourceKey")
    suspend fun deleteBySource(sourceKey: String): Int

    @Query("SELECT amount FROM xp_ledger WHERE sourceKey = :sourceKey")
    suspend fun amountFor(sourceKey: String): Int?
}
