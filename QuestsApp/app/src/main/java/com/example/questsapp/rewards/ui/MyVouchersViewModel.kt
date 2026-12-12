package com.example.questsapp.rewards.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.questsapp.rewards.data.ClaimedRewardEntity
import com.example.questsapp.rewards.data.RaffleEntryEntity
import com.example.questsapp.rewards.data.RedeemResult
import com.example.questsapp.rewards.data.RewardsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class VoucherTab(val label: String) { ACTIVE("Active / Unused"), USED("Used / Expired") }

sealed interface RedeemUi {
    data object Idle : RedeemUi
    data object Working : RedeemUi
    data class Error(val text: String) : RedeemUi
    data class Done(val at: Long) : RedeemUi
}

data class MyVouchersUiState(
    val tab: VoucherTab = VoucherTab.ACTIVE,
    val now: Long = System.currentTimeMillis(),
    val active: List<ClaimedRewardEntity> = emptyList(),
    val usedOrExpired: List<ClaimedRewardEntity> = emptyList(),
    val raffleEntries: List<RaffleEntryEntity> = emptyList(),
    val pendingSync: Int = 0,
    /** Voucherul deschis în ecranul de validare (null = închis). */
    val redeeming: ClaimedRewardEntity? = null,
    val redeemUi: RedeemUi = RedeemUi.Idle,
)

private data class VoucherLocal(
    val tab: VoucherTab = VoucherTab.ACTIVE,
    val redeemingId: String? = null,
    val redeemUi: RedeemUi = RedeemUi.Idle,
)

class MyVouchersViewModel(private val repo: RewardsRepository) : ViewModel() {

    private val local = MutableStateFlow(VoucherLocal())

    private val ticker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(15_000)
        }
    }

    val state: StateFlow<MyVouchersUiState> = combine(
        repo.claims, repo.raffleEntries, repo.pendingSyncCount, local, ticker,
    ) { claims, raffles, pending, ls, now ->
        val (active, rest) = claims.partition { it.isActive(now) }
        MyVouchersUiState(
            tab = ls.tab,
            now = now,
            active = active.sortedBy { it.expiresAt ?: Long.MAX_VALUE },
            usedOrExpired = rest.sortedByDescending { it.redeemedAt ?: it.expiresAt ?: it.claimedAt },
            raffleEntries = raffles,
            pendingSync = pending,
            // Rămâne deschis și după REDEEMED, ca să se vadă confirmarea.
            redeeming = ls.redeemingId?.let { id -> claims.firstOrNull { it.id == id } },
            redeemUi = ls.redeemUi,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MyVouchersUiState())

    fun setTab(tab: VoucherTab) = local.update { it.copy(tab = tab) }

    fun openRedeem(claimId: String) = local.update { it.copy(redeemingId = claimId, redeemUi = RedeemUi.Idle) }

    fun closeRedeem() = local.update { it.copy(redeemingId = null, redeemUi = RedeemUi.Idle) }

    fun redeem(pin: String) {
        val id = local.value.redeemingId ?: return
        if (local.value.redeemUi == RedeemUi.Working) return
        local.update { it.copy(redeemUi = RedeemUi.Working) }
        viewModelScope.launch {
            val ui = when (repo.redeem(id, pin.trim())) {
                RedeemResult.Redeemed -> RedeemUi.Done(System.currentTimeMillis())
                RedeemResult.WrongPin -> RedeemUi.Error("Wrong PIN. Only staff can enter the PIN.")
                RedeemResult.AlreadyRedeemed -> RedeemUi.Error("This voucher has already been used.")
                RedeemResult.Expired -> RedeemUi.Error("This voucher has expired.")
                RedeemResult.NotFound -> RedeemUi.Error("This voucher no longer exists.")
            }
            local.update { it.copy(redeemUi = ui) }
        }
    }

    fun syncNow() {
        viewModelScope.launch { repo.syncPending() }
    }
}
