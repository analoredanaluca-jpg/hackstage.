package com.example.questsapp.rewards.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RewardEntity::class,
        ClaimedRewardEntity::class,
        RaffleEntryEntity::class,
        SyncQueueEntity::class,
        XpLedgerEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class RewardsDatabase : RoomDatabase() {
    abstract fun rewardDao(): RewardDao
    abstract fun claimedRewardDao(): ClaimedRewardDao
    abstract fun raffleEntryDao(): RaffleEntryDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun xpLedgerDao(): XpLedgerDao

    companion object {
        fun build(context: Context): RewardsDatabase =
            Room.databaseBuilder(context, RewardsDatabase::class.java, "rewards.db")
                // Dacă pe telefon a rămas baza v2 (cu conturi), o reface de la zero în loc să dea crash.
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
