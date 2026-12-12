package com.example.questsapp.rewards.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class RewardCategory(val label: String) {
    INSTANT_PERKS("Instant Perks"),
    NIBIRU_DEALS("Nibiru Deals"),
    LEGENDARY("Legendary & Raffle"),
}

/** CLAIM = îl primești direct; RAFFLE = cumperi bilete la tombolă. */
enum class RewardKind { CLAIM, RAFFLE }

/** Cum se folosește la fața locului. */
enum class RedeemMethod(val label: String) {
    QR_SCAN("Show the QR at the stand"),
    STAFF_PIN("Staff enter the PIN"),
    TIMER_CONFIRM("Animated screen + staff confirmation"),
}

enum class ClaimStatus { CLAIMED_LOCAL, SYNCED, REDEEMED }

enum class SyncOp { CLAIM, RAFFLE_ENTRY, REDEEM }

@Entity(tableName = "rewards")
data class RewardEntity(
    @PrimaryKey val id: String,
    val category: RewardCategory,
    val kind: RewardKind,
    val emoji: String,
    val title: String,
    val description: String,
    val costXp: Int,
    val redeemMethod: RedeemMethod,
    val usageInstructions: String,
    val disclaimer: String? = null,
    /** null = stoc nelimitat. */
    val stockRemaining: Int? = null,
    /** Fereastra orară zilnică a unui drop, în minute de la miezul nopții. null = mereu disponibil. */
    val dropWindowStartMin: Int? = null,
    val dropWindowEndMin: Int? = null,
    val sortOrder: Int = 0,
) {
    val isLimitedDrop: Boolean get() = stockRemaining != null || dropWindowStartMin != null

    fun isSoldOut(): Boolean = stockRemaining != null && stockRemaining <= 0

    /** Suportă și ferestre peste miezul nopții (ex. 23:00–01:00). */
    fun isInDropWindow(minuteOfDay: Int): Boolean {
        val s = dropWindowStartMin ?: return true
        val e = dropWindowEndMin ?: return true
        return if (s <= e) minuteOfDay in s until e else minuteOfDay >= s || minuteOfDay < e
    }

    fun dropWindowLabel(): String? {
        val s = dropWindowStartMin ?: return null
        val e = dropWindowEndMin ?: return null
        return "%02d:%02d – %02d:%02d".format(s / 60, s % 60, e / 60, e % 60)
    }
}

@Entity(
    tableName = "claimed_rewards",
    indices = [Index("rewardId"), Index("status"), Index(value = ["voucherCode"], unique = true)],
)
data class ClaimedRewardEntity(
    @PrimaryKey val id: String,
    val rewardId: String,
    // Copii ale datelor din catalog, ca voucherul să se vadă la fel chiar dacă se schimbă catalogul.
    val rewardTitle: String,
    val emoji: String,
    val category: RewardCategory,
    val costXp: Int,
    val voucherCode: String,
    val redeemMethod: RedeemMethod,
    val usageInstructions: String,
    val claimedAt: Long,
    val expiresAt: Long?,
    val status: ClaimStatus = ClaimStatus.CLAIMED_LOCAL,
    val redeemedAt: Long? = null,
) {
    fun isExpired(now: Long): Boolean = status != ClaimStatus.REDEEMED && expiresAt != null && now > expiresAt
    fun isActive(now: Long): Boolean = status != ClaimStatus.REDEEMED && !isExpired(now)
}

@Entity(tableName = "raffle_entries", indices = [Index("rewardId")])
data class RaffleEntryEntity(
    @PrimaryKey val id: String,
    val rewardId: String,
    val rewardTitle: String,
    val emoji: String,
    val tickets: Int,
    val costXp: Int,
    val entryCode: String,
    val enteredAt: Long,
    val synced: Boolean = false,
)

/** Coada de operații care trebuie trimise la server când apare internetul. */
@Entity(tableName = "sync_queue")
data class SyncQueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val op: SyncOp,
    /** id-ul claim-ului sau al intrării la tombolă. */
    val targetId: String,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastError: String? = null,
)

/**
 * Registrul de XP: credite din quest-uri (+) și cheltuieli pe recompense (-).
 * Soldul = suma tuturor rândurilor. `sourceKey` e unic, ca un quest să nu fie creditat de două ori.
 */
@Entity(tableName = "xp_ledger", indices = [Index(value = ["sourceKey"], unique = true)])
data class XpLedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Int,
    val reason: String,
    val sourceKey: String,
    val createdAt: Long,
)
