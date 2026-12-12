package com.example.questsapp.rewards.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.questsapp.rewards.data.ClaimResult
import com.example.questsapp.rewards.data.RewardCategory
import com.example.questsapp.rewards.data.RewardEntity
import com.example.questsapp.rewards.data.RewardKind
import com.example.questsapp.rewards.data.RewardsConfig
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
import java.time.LocalTime

enum class RewardFilter(val label: String, val category: RewardCategory?) {
    ALL("All", null),
    INSTANT("Instant Perks", RewardCategory.INSTANT_PERKS),
    NIBIRU("Nibiru Deals", RewardCategory.NIBIRU_DEALS),
    LEGENDARY("Legendary & Raffle", RewardCategory.LEGENDARY),
}

enum class Availability { AVAILABLE, SOLD_OUT, OUTSIDE_WINDOW }

data class RewardItemUi(
    val reward: RewardEntity,
    val missingXp: Int,
    val availability: Availability,
    /** Câte bilete are deja userul la această tombolă. */
    val ticketsOwned: Int,
) {
    val canAfford: Boolean get() = missingXp == 0
    val canClaim: Boolean get() = canAfford && availability == Availability.AVAILABLE
}

/** Ce afișează dialogul: confirmarea înainte de claim sau rezultatul după. */
sealed interface RewardDialog {
    data class Confirm(val reward: RewardEntity, val tickets: Int = 1) : RewardDialog
    data class Claimed(val title: String, val code: String, val expiresAt: Long?) : RewardDialog
    data class RaffleEntered(val title: String, val tickets: Int, val code: String) : RewardDialog
}

data class RewardsUiState(
    val loading: Boolean = true,
    val filter: RewardFilter = RewardFilter.ALL,
    val balance: Int = 0,
    val items: List<RewardItemUi> = emptyList(),
    val activeVouchers: Int = 0,
    val pendingSync: Int = 0,
    val dialog: RewardDialog? = null,
    val busy: Boolean = false,
    val message: String? = null,
)

private data class LocalState(
    val filter: RewardFilter = RewardFilter.ALL,
    val dialog: RewardDialog? = null,
    val busy: Boolean = false,
    val message: String? = null,
)

class RewardsViewModel(private val repo: RewardsRepository) : ViewModel() {

    private val local = MutableStateFlow(LocalState())

    /** Re-evaluează fereastra orară a drop-urilor și expirarea în fiecare minut. */
    private val ticker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }

    val state: StateFlow<RewardsUiState> = combine(
        repo.catalog, repo.xpBalance, repo.raffleEntries, repo.claims, combine(local, repo.pendingSyncCount, ticker, ::Triple),
    ) { catalog, balance, raffles, claims, (ls, pending, now) ->
        val ticketsByReward = raffles.groupBy { it.rewardId }.mapValues { (_, e) -> e.sumOf { it.tickets } }
        val minute = LocalTime.now(RewardsConfig.ZONE).let { it.hour * 60 + it.minute }
        RewardsUiState(
            loading = catalog.isEmpty(),
            filter = ls.filter,
            balance = balance,
            items = catalog
                .filter { ls.filter.category == null || it.category == ls.filter.category }
                .map { r ->
                    RewardItemUi(
                        reward = r,
                        missingXp = (r.costXp - balance).coerceAtLeast(0),
                        availability = when {
                            r.isSoldOut() -> Availability.SOLD_OUT
                            !RewardsConfig.IGNORE_DROP_WINDOWS && !r.isInDropWindow(minute) -> Availability.OUTSIDE_WINDOW
                            else -> Availability.AVAILABLE
                        },
                        ticketsOwned = ticketsByReward[r.id] ?: 0,
                    )
                },
            activeVouchers = claims.count { it.isActive(now) },
            pendingSync = pending,
            dialog = ls.dialog,
            busy = ls.busy,
            message = ls.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RewardsUiState())

    fun setFilter(filter: RewardFilter) = local.update { it.copy(filter = filter) }

    fun openConfirm(reward: RewardEntity) = local.update { it.copy(dialog = RewardDialog.Confirm(reward)) }

    fun setTickets(tickets: Int) = local.update { s ->
        val d = s.dialog as? RewardDialog.Confirm ?: return@update s
        s.copy(dialog = d.copy(tickets = tickets.coerceIn(1, RewardsConfig.MAX_TICKETS_PER_ENTRY)))
    }

    fun dismissDialog() = local.update { if (it.busy) it else it.copy(dialog = null) }

    fun consumeMessage() = local.update { it.copy(message = null) }

    fun confirm() {
        val d = local.value.dialog as? RewardDialog.Confirm ?: return
        if (local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            val result = if (d.reward.kind == RewardKind.RAFFLE) repo.enterRaffle(d.reward.id, d.tickets)
            else repo.claim(d.reward.id)
            local.update { s ->
                when (result) {
                    is ClaimResult.Claimed -> s.copy(busy = false, dialog = RewardDialog.Claimed(result.claim.rewardTitle, result.claim.voucherCode, result.claim.expiresAt))
                    is ClaimResult.RaffleEntered -> s.copy(busy = false, dialog = RewardDialog.RaffleEntered(result.entry.rewardTitle, result.entry.tickets, result.entry.entryCode))
                    is ClaimResult.NotEnoughXp -> s.copy(busy = false, dialog = null, message = "Îți mai lipsesc ${result.missing.pts()}.")
                    ClaimResult.SoldOut -> s.copy(busy = false, dialog = null, message = "Stoc epuizat pentru acest drop.")
                    is ClaimResult.OutsideDropWindow -> s.copy(busy = false, dialog = null, message = "Drop-ul e disponibil doar între ${result.window}.")
                    ClaimResult.NotFound -> s.copy(busy = false, dialog = null, message = "Recompensa nu mai există.")
                }
            }
        }
    }
}
