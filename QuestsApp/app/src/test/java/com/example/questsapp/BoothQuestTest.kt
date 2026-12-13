package com.example.questsapp

import com.example.questsapp.data.QuestPointsConfig
import com.example.questsapp.data.QuestsViewModel
import com.example.questsapp.rewards.data.ClaimResult
import com.example.questsapp.rewards.data.ClaimedRewardEntity
import com.example.questsapp.rewards.data.RaffleEntryEntity
import com.example.questsapp.rewards.data.RedeemResult
import com.example.questsapp.rewards.data.RewardEntity
import com.example.questsapp.rewards.data.RewardsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ro.hackstage.band.Booth

private class FakeRewardsRepository : RewardsRepository {
    private val credits = linkedMapOf<String, Int>()
    override val catalog: Flow<List<RewardEntity>> = flowOf(emptyList())
    override val xpBalance = MutableStateFlow(0)
    override val claims: Flow<List<ClaimedRewardEntity>> = flowOf(emptyList())
    override val raffleEntries: Flow<List<RaffleEntryEntity>> = flowOf(emptyList())
    override val pendingSyncCount: Flow<Int> = flowOf(0)

    override suspend fun claim(rewardId: String) = ClaimResult.NotFound
    override suspend fun enterRaffle(rewardId: String, tickets: Int) = ClaimResult.NotFound
    override suspend fun redeem(claimId: String, staffPin: String) = RedeemResult.NotFound

    override suspend fun creditXp(sourceKey: String, amount: Int, reason: String) {
        if (sourceKey !in credits) {
            credits[sourceKey] = amount
            xpBalance.value = credits.values.sum()
        }
    }

    override suspend fun revokeXp(sourceKey: String) {
        if (credits.remove(sourceKey) != null) {
            xpBalance.value = credits.values.sum()
        }
    }

    override suspend fun setCredit(sourceKey: String, amount: Int, reason: String): Int {
        val old = credits[sourceKey] ?: 0
        credits[sourceKey] = amount
        xpBalance.value = credits.values.sum()
        return amount - old
    }

    override suspend fun syncPending() = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class BoothQuestTest {
    @Before fun setup() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After fun teardown() {
        Dispatchers.resetMain()
    }

    @Test fun boothVisitCompletesSideQuestAndCreditsOnce() = runBlocking {
        val rewards = FakeRewardsRepository()
        val vm = QuestsViewModel(rewards)
        val mask = (1L shl Booth.AQUA_ZERO.bit) or (1L shl Booth.SPONSOR_X.bit)

        val first = vm.syncBoothVisits(mask)
        assertEquals(listOf(Booth.AQUA_ZERO, Booth.SPONSOR_X), first)
        assertEquals(QuestPointsConfig.BOOTH_VISIT * 2, vm.pointsBalance.value)
        assertTrue(vm.quests.value.first { it.id == Booth.AQUA_ZERO.questId }.done)
        assertTrue(vm.quests.value.first { it.id == Booth.SPONSOR_X.questId }.done)

        // Rescanning the same band does not re-complete or double-credit XP.
        val second = vm.syncBoothVisits(mask)
        assertTrue(second.isEmpty())
        assertEquals(QuestPointsConfig.BOOTH_VISIT * 2, vm.pointsBalance.value)
    }
}
