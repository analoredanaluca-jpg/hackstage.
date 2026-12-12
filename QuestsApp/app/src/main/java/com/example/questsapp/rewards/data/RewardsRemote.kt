package com.example.questsapp.rewards.data

import kotlinx.coroutines.delay

/** Serverul a refuzat operația definitiv (ex. stocul real s-a terminat). Nu se mai reîncearcă. */
class RewardRejectedException(message: String) : Exception(message)

/**
 * Backend-ul de recompense. Orice altă excepție decât [RewardRejectedException]
 * e tratată ca eroare temporară (fără internet etc.) și operația rămâne în coadă.
 */
interface RewardsRemote {
    suspend fun pushClaim(claim: ClaimedRewardEntity)
    suspend fun pushRaffleEntry(entry: RaffleEntryEntity)
    suspend fun pushRedeem(claim: ClaimedRewardEntity)
}

/** Până există un backend: acceptă tot, cu o mică latență. Înlocuiește-l în RewardsModule. */
class FakeRewardsRemote : RewardsRemote {
    override suspend fun pushClaim(claim: ClaimedRewardEntity) = delay(300)
    override suspend fun pushRaffleEntry(entry: RaffleEntryEntity) = delay(300)
    override suspend fun pushRedeem(claim: ClaimedRewardEntity) = delay(300)
}
