package com.example.questsapp.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.questsapp.bagcheck.BagResult
import com.example.questsapp.bagcheck.isFullyCleared
import com.example.questsapp.rewards.data.RewardsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ro.hackstage.band.Booth
import java.time.LocalDate

class QuestsViewModel(private val rewards: RewardsRepository) : ViewModel() {
    private val raw = MutableStateFlow(initialQuests)

    /** `done` se calculează după dată: quest-urile zilnice se resetează a doua zi. */
    val quests: StateFlow<List<Quest>> = raw
        .map { list -> list.map { it.copy(done = it.isDoneNow()) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialQuests)

    /**
     * Soldul unic de puncte (din Room, persistent): crește când termini quest-uri
     * și scade când cheltui pe recompense. Același sold e afișat peste tot în app.
     */
    val pointsBalance: StateFlow<Int> = rewards.xpBalance
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    // Hash-urile pozelor deja folosite (anti-fraudă). Mai târziu le mutăm în Room.
    private val usedHashes = mutableSetOf<String>()

    fun toggleQuest(id: Int) {
        val q = raw.value.firstOrNull { it.id == id } ?: return
        if (q.isDoneNow()) {
            raw.update { list -> list.map { if (it.id == id) it.copy(doneOn = null) else it } }
            viewModelScope.launch { rewards.revokeXp(xpKey(q)) }
        } else {
            markDone(id)
        }
    }

    fun markDone(id: Int) {
        val q = raw.value.firstOrNull { it.id == id } ?: return
        if (q.isDoneNow()) return
        raw.update { list ->
            list.map { if (it.id == id) it.copy(doneOn = LocalDate.now()) else it }
        }
        // Cheia unică din registru împiedică dublarea XP-ului (ex. după restart în aceeași zi).
        viewModelScope.launch { rewards.creditXp(xpKey(q), q.points, "Quest: ${q.title}") }
    }

    /**
     * Rezultatul de la Bag Check. Punctele se dau DOAR când toate obiectele sunt rezolvate (toate permise);
     * un rezultat parțial (obiecte interzise, de verificat la poartă sau poză de refăcut) nu dă nimic.
     * Întoarce true dacă quest-ul a fost finalizat acum sau era deja finalizat azi.
     */
    fun onBagChecked(result: BagResult): Boolean {
        if (!result.isFullyCleared) return false
        markDone(BAG_CHECK_QUEST_ID)
        return true
    }

    /** Returnează false dacă vreuna dintre poze a mai fost folosită. */
    fun completeWithPhotos(id: Int, hashes: List<String>): Boolean {
        if (hashes.toSet().size != hashes.size) return false
        if (hashes.any { it in usedHashes }) return false
        usedHashes.addAll(hashes)
        markDone(id)
        return true
    }

    /**
     * Punctele de pe brățara NFC intră în soldul din aplicație. O brățară se numără o singură dată:
     * la rescanare se adaugă doar diferența. Întoarce câte puncte s-au adăugat acum.
     */
    suspend fun importBraceletPoints(tagId: String, points: Int): Int =
        rewards.setCredit("bracelet:$tagId", points, "NFC wristband $tagId")

    /**
     * Sincronizează ștampilele de la standuri (`raw.visits`) citite de pe brățară:
     * marchează quest-urile de stand ca finalizate și creditează XP-ul o singură dată per stand.
     */
    suspend fun syncBoothVisits(visits: Long): List<Booth> {
        if (visits <= 0L) return emptyList()
        val visited = Booth.entries.filter { it.visited(visits) }
        if (visited.isEmpty()) return emptyList()
        val newlyCompleted = mutableListOf<Booth>()
        for (booth in visited) {
            val quest = raw.value.firstOrNull { it.id == booth.questId } ?: continue
            val wasDone = quest.isDoneNow()
            if (!wasDone) newlyCompleted.add(booth)
            rewards.creditXp(booth.creditKey, quest.points, "Booth: ${booth.label}")
        }
        val visitedIds = visited.map { it.questId }.toSet()
        raw.update { list ->
            list.map { q ->
                if (q.id in visitedIds && !q.isDoneNow()) q.copy(doneOn = LocalDate.now()) else q
            }
        }
        return newlyCompleted
    }

    private fun xpKey(q: Quest): String = when (q.repeat) {
        Repeat.ONCE -> "quest:${q.id}"
        Repeat.DAILY -> "quest:${q.id}:${LocalDate.now()}"
    }
}
