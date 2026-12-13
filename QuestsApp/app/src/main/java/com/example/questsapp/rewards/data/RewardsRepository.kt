package com.example.questsapp.rewards.data

import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.math.max

sealed interface ClaimResult {
    data class Claimed(val claim: ClaimedRewardEntity) : ClaimResult
    data class RaffleEntered(val entry: RaffleEntryEntity) : ClaimResult
    data class NotEnoughXp(val missing: Int) : ClaimResult
    data object SoldOut : ClaimResult
    data class OutsideDropWindow(val window: String) : ClaimResult
    data object NotFound : ClaimResult
}

sealed interface RedeemResult {
    data object Redeemed : RedeemResult
    data object WrongPin : RedeemResult
    data object AlreadyRedeemed : RedeemResult
    data object Expired : RedeemResult
    data object NotFound : RedeemResult
}

interface RewardsRepository {
    val catalog: Flow<List<RewardEntity>>
    val xpBalance: Flow<Int>
    val claims: Flow<List<ClaimedRewardEntity>>
    val raffleEntries: Flow<List<RaffleEntryEntity>>
    val pendingSyncCount: Flow<Int>

    suspend fun claim(rewardId: String): ClaimResult
    suspend fun enterRaffle(rewardId: String, tickets: Int): ClaimResult
    suspend fun redeem(claimId: String, staffPin: String): RedeemResult

    /** Creditează XP-ul unui quest o singură dată per `sourceKey`. */
    suspend fun creditXp(sourceKey: String, amount: Int, reason: String)
    suspend fun revokeXp(sourceKey: String)

    /**
     * Fixează creditul unei surse la `amount` (ex. punctele de pe o brățară), fără să-l dubleze.
     * Întoarce cât s-a schimbat soldul (0 dacă era deja la fel).
     */
    suspend fun setCredit(sourceKey: String, amount: Int, reason: String): Int

    /** Trimite la server tot ce e în coadă. Sigur de apelat oricând (offline = nu se întâmplă nimic). */
    suspend fun syncPending()
}

class OfflineFirstRewardsRepository(
    private val db: RewardsDatabase,
    private val remote: RewardsRemote,
    private val appScope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) : RewardsRepository {

    private val rewardDao = db.rewardDao()
    private val claimDao = db.claimedRewardDao()
    private val raffleDao = db.raffleEntryDao()
    private val syncDao = db.syncQueueDao()
    private val xpDao = db.xpLedgerDao()
    private val syncMutex = Mutex()

    override val catalog = rewardDao.observeAll()
    override val xpBalance = xpDao.observeBalance()
    override val claims = claimDao.observeAll()
    override val raffleEntries = raffleDao.observeAll()
    override val pendingSyncCount = syncDao.observeCount()

    init {
        appScope.launch {
            if (RewardsConfig.RESET_POINTS_ON_LAUNCH) xpDao.clearAll()
            seedCatalog()
            syncPending()
        }
    }

    /** Inserează recompensele noi și actualizează prețurile/textele celor existente, fără să atingă stocul. */
    private suspend fun seedCatalog() = db.withTransaction {
        val existing = rewardDao.getAll().associateBy { it.id }
        val toInsert = mutableListOf<RewardEntity>()
        RewardsCatalog.defaults.forEach { def ->
            val old = existing[def.id]
            if (old == null) toInsert += def
            else if (old.copy(stockRemaining = def.stockRemaining) != def) {
                rewardDao.update(def.copy(stockRemaining = old.stockRemaining))
            }
        }
        if (toInsert.isNotEmpty()) rewardDao.insertAll(toInsert)
    }

    override suspend fun claim(rewardId: String): ClaimResult {
        val result = db.withTransaction claim@{
            val reward = rewardDao.getById(rewardId) ?: return@claim ClaimResult.NotFound
            if (reward.kind != RewardKind.CLAIM) return@claim ClaimResult.NotFound

            val balance = xpDao.getBalance()
            if (balance < reward.costXp) return@claim ClaimResult.NotEnoughXp(reward.costXp - balance)

            val now = clock()
            if (!RewardsConfig.IGNORE_DROP_WINDOWS && !reward.isInDropWindow(minuteOfDay(now))) {
                return@claim ClaimResult.OutsideDropWindow(reward.dropWindowLabel().orEmpty())
            }
            if (reward.stockRemaining != null && rewardDao.decrementStock(reward.id) == 0) {
                return@claim ClaimResult.SoldOut
            }

            val claim = ClaimedRewardEntity(
                id = UUID.randomUUID().toString(),
                rewardId = reward.id,
                rewardTitle = reward.title,
                emoji = reward.emoji,
                category = reward.category,
                costXp = reward.costXp,
                voucherCode = uniqueVoucherCode(reward.category),
                redeemMethod = reward.redeemMethod,
                usageInstructions = reward.usageInstructions,
                claimedAt = now,
                expiresAt = expiryFor(reward.category, now),
            )
            claimDao.insert(claim)
            xpDao.insert(XpLedgerEntity(amount = -reward.costXp, reason = "Claim: ${reward.title}", sourceKey = "claim:${claim.id}", createdAt = now))
            syncDao.insert(SyncQueueEntity(op = SyncOp.CLAIM, targetId = claim.id, createdAt = now))
            ClaimResult.Claimed(claim)
        }
        if (result is ClaimResult.Claimed) syncInBackground()
        return result
    }

    override suspend fun enterRaffle(rewardId: String, tickets: Int): ClaimResult {
        require(tickets in 1..RewardsConfig.MAX_TICKETS_PER_ENTRY) { "tickets=$tickets" }
        val result = db.withTransaction raffle@{
            val reward = rewardDao.getById(rewardId) ?: return@raffle ClaimResult.NotFound
            if (reward.kind != RewardKind.RAFFLE) return@raffle ClaimResult.NotFound

            val cost = reward.costXp * tickets
            val balance = xpDao.getBalance()
            if (balance < cost) return@raffle ClaimResult.NotEnoughXp(cost - balance)

            val now = clock()
            val entry = RaffleEntryEntity(
                id = UUID.randomUUID().toString(),
                rewardId = reward.id,
                rewardTitle = reward.title,
                emoji = reward.emoji,
                tickets = tickets,
                costXp = cost,
                entryCode = VoucherCodes.generate("TMB"),
                enteredAt = now,
            )
            raffleDao.insert(entry)
            xpDao.insert(XpLedgerEntity(amount = -cost, reason = "Raffle: ${reward.title} x$tickets", sourceKey = "raffle:${entry.id}", createdAt = now))
            syncDao.insert(SyncQueueEntity(op = SyncOp.RAFFLE_ENTRY, targetId = entry.id, createdAt = now))
            ClaimResult.RaffleEntered(entry)
        }
        if (result is ClaimResult.RaffleEntered) syncInBackground()
        return result
    }

    override suspend fun redeem(claimId: String, staffPin: String): RedeemResult {
        val result = db.withTransaction redeem@{
            val claim = claimDao.getById(claimId) ?: return@redeem RedeemResult.NotFound
            val now = clock()
            when {
                claim.status == ClaimStatus.REDEEMED -> RedeemResult.AlreadyRedeemed
                claim.isExpired(now) -> RedeemResult.Expired
                staffPin != RewardsConfig.DEMO_STAFF_PIN -> RedeemResult.WrongPin
                claimDao.markRedeemed(claimId, now) == 0 -> RedeemResult.AlreadyRedeemed
                else -> {
                    syncDao.insert(SyncQueueEntity(op = SyncOp.REDEEM, targetId = claimId, createdAt = now))
                    RedeemResult.Redeemed
                }
            }
        }
        if (result == RedeemResult.Redeemed) syncInBackground()
        return result
    }

    override suspend fun creditXp(sourceKey: String, amount: Int, reason: String) {
        xpDao.insert(XpLedgerEntity(amount = amount, reason = reason, sourceKey = sourceKey, createdAt = clock()))
    }

    override suspend fun revokeXp(sourceKey: String) {
        xpDao.deleteBySource(sourceKey)
    }

    override suspend fun setCredit(sourceKey: String, amount: Int, reason: String): Int = db.withTransaction {
        val old = xpDao.amountFor(sourceKey) ?: 0
        if (old != amount) {
            xpDao.deleteBySource(sourceKey)
            xpDao.insert(XpLedgerEntity(amount = amount, reason = reason, sourceKey = sourceKey, createdAt = clock()))
        }
        amount - old
    }

    override suspend fun syncPending() = syncMutex.withLock {
        for (item in syncDao.getPending()) {
            try {
                when (item.op) {
                    SyncOp.CLAIM -> claimDao.getById(item.targetId)?.let {
                        remote.pushClaim(it)
                        claimDao.markSynced(it.id)
                    }
                    SyncOp.RAFFLE_ENTRY -> raffleDao.getById(item.targetId)?.let {
                        remote.pushRaffleEntry(it)
                        raffleDao.markSynced(it.id)
                    }
                    SyncOp.REDEEM -> claimDao.getById(item.targetId)?.let { remote.pushRedeem(it) }
                }
                syncDao.delete(item.id)
            } catch (e: RewardRejectedException) {
                rollBackRejected(item)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                syncDao.markFailed(item.id, e.message)
                return@withLock // probabil offline: reîncercăm la următorul sync
            }
        }
    }

    /** Serverul a refuzat un claim / o intrare: ștergem local și dăm XP-ul înapoi. */
    private suspend fun rollBackRejected(item: SyncQueueEntity) = db.withTransaction {
        when (item.op) {
            SyncOp.CLAIM -> {
                claimDao.delete(item.targetId)
                xpDao.deleteBySource("claim:${item.targetId}")
            }
            SyncOp.RAFFLE_ENTRY -> {
                raffleDao.delete(item.targetId)
                xpDao.deleteBySource("raffle:${item.targetId}")
            }
            SyncOp.REDEEM -> Unit
        }
        syncDao.delete(item.id)
    }

    private fun syncInBackground() {
        appScope.launch { syncPending() }
    }

    private suspend fun uniqueVoucherCode(category: RewardCategory): String {
        val prefix = VoucherCodes.prefixFor(category)
        while (true) {
            val code = VoucherCodes.generate(prefix)
            if (claimDao.countByCode(code) == 0) return code
        }
    }

    private fun minuteOfDay(epochMillis: Long): Int {
        val t = Instant.ofEpochMilli(epochMillis).atZone(RewardsConfig.ZONE).toLocalTime()
        return t.hour * 60 + t.minute
    }

    private fun endOfDay(day: LocalDate): Long =
        day.atTime(LocalTime.MAX).atZone(RewardsConfig.ZONE).toInstant().toEpochMilli()

    private fun expiryFor(category: RewardCategory, now: Long): Long = when (category) {
        // Perk-urile instant țin până la finalul festivalului (minim 24h, dacă revendici după).
        RewardCategory.INSTANT_PERKS -> max(endOfDay(RewardsConfig.FESTIVAL_LAST_DAY), now + HOURS_24)
        // Voucherele Nibiru țin tot sezonul (minim 7 zile).
        RewardCategory.NIBIRU_DEALS -> max(endOfDay(RewardsConfig.NIBIRU_SEASON_END), now + 7 * HOURS_24)
        RewardCategory.LEGENDARY -> now + RewardsConfig.LEGENDARY_PICKUP_HOURS * HOUR
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val HOURS_24 = 24 * HOUR
    }
}
