package com.example.questsapp.data

import java.time.LocalDate
import java.time.LocalTime

enum class Repeat { ONCE, DAILY }

data class Quest(
    val id: Int,
    val title: String,
    val description: String,
    val location: String,
    val start: String,
    val end: String,
    val points: Int,
    val reward: String? = null,
    val featured: Boolean = false,
    val done: Boolean = false,
    val route: String? = null,
    val repeat: Repeat = Repeat.DAILY,
    val frequencyLabel: String = "",
    val codeSteps: List<String> = emptyList(),
    val photosNeeded: Int = 0,
    val photoHint: String = "",
    val windowStart: LocalTime? = null,
    val windowEnd: LocalTime? = null,
    val comingSoon: Boolean = false,
    val doneOn: LocalDate? = null,
) {
    fun isDoneNow(): Boolean = when (repeat) {
        Repeat.ONCE -> doneOn != null
        Repeat.DAILY -> doneOn == LocalDate.now()
    }

    fun isInWindow(now: LocalTime = LocalTime.now()): Boolean {
        val s = windowStart ?: return true
        val e = windowEnd ?: return true
        return now >= s && now <= e
    }
}

const val GOAL = QuestPointsConfig.GOAL
const val BAG_CHECK_QUEST_ID = 1

val initialQuests = listOf(
    Quest(
        id = BAG_CHECK_QUEST_ID, title = "What's in My Bag?",
        description = "Fă o poză cu conținutul genții și vezi ce e permis la intrare, ca să eviți coada la securitate.",
        location = "Înainte de intrare", start = "00:00", end = "23:59",
        points = QuestPointsConfig.BAG_CHECK, featured = true,
        route = "bagcheck", frequencyLabel = "1 / zi",
    ),
    Quest(
        id = 2, title = "Brand Safari & Activations",
        description = "Vizitează cortul unui brand partener, fă provocarea lor și introdu codul PIN primit de la promoter.",
        location = "Cortul brandurilor", start = "00:00", end = "23:59",
        points = QuestPointsConfig.BRAND_SAFARI, route = "proof/2",
        frequencyLabel = "200 puncte / brand · 1 / brand / zi",
        codeSteps = listOf("QR la stand sau PIN de 4 cifre de la promoter"),
    ),
    Quest(
        id = 3, title = "Gate Switch: Main vs. Second Entrance",
        description = "Intră într-o zi pe ambele porți, Main și Second, ca să decongestionăm intrarea principală.",
        location = "Poarta principală + poarta secundară", start = "00:00", end = "23:59",
        points = QuestPointsConfig.GATE_SWITCH, route = "proof/3",
        frequencyLabel = "1 / zi",
        codeSteps = listOf("QR / cod Main Gate", "QR / cod Second Gate"),
    ),
    Quest(
        id = 4, title = "Scavenger Hunt: 3 of a Kind",
        description = "Fă o poză în care apar cel puțin 3 obiecte sau elemente de același fel.",
        location = "Oriunde în festival", start = "00:00", end = "23:59",
        points = QuestPointsConfig.SCAVENGER_HUNT, route = "proof/4",
        frequencyLabel = "1 / zi",
        photosNeeded = 1, photoHint = "Poză cu 3 obiecte de același fel",
    ),
    Quest(
        id = 5, title = "Mark Your Territory (Sticker Challenge)",
        description = "Două poze: panoul fără stickerul tău, apoi același cadru după ce l-ai lipit într-o zonă permisă. Nu acoperi textul principal sau logo-urile sponsorilor și nu vandaliza nimic.",
        location = "Panoul dedicat", start = "00:00", end = "23:59",
        points = QuestPointsConfig.STICKER, route = "proof/5",
        repeat = Repeat.ONCE, frequencyLabel = "O singură dată",
        photosNeeded = 2, photoHint = "1) înainte  2) după, în această ordine",
    ),
    Quest(
        id = 6, title = "BP Social Flex (Instagram Share)",
        description = "Postează o poză din festival pe Instagram cu tag-ul cerut și încarcă un screenshot al postării.",
        location = "Instagram", start = "00:00", end = "23:59",
        points = QuestPointsConfig.SOCIAL_FLEX, route = "proof/6",
        frequencyLabel = "1 / zi",
        photosNeeded = 1, photoHint = "Screenshot al postării",
    ),
    Quest(
        id = 7, title = "First Bump!",
        description = "Întâlnește un alt participant și faceți „bump” între telefoane. Amândoi primiți puncte și deveniți Festival Buddies.",
        location = "Oriunde în festival", start = "00:00", end = "23:59",
        points = QuestPointsConfig.FIRST_BUMP, route = "proof/7",
        repeat = Repeat.ONCE, frequencyLabel = "O singură dată",
        comingSoon = true,
    ),
    Quest(
        id = 8, title = "Arcade & Claw Master",
        description = "Câștigă un plush la aparatele cu gheară din zona de jocuri.",
        location = "Zona Arcade", start = "00:00", end = "23:59",
        points = QuestPointsConfig.ARCADE, route = "proof/8",
        repeat = Repeat.ONCE, frequencyLabel = "O singură dată",
        codeSteps = listOf("QR / cod al zonei Arcade"),
        photosNeeded = 1, photoHint = "Poză cu plușul câștigat",
    ),
    Quest(
        id = 9, title = "Adrenaline Rush (Festival Ride)",
        description = "Dă-te într-un ride din festival.",
        location = "Zona de ride-uri", start = "00:00", end = "23:59",
        points = QuestPointsConfig.RIDE, route = "proof/9",
        repeat = Repeat.ONCE, frequencyLabel = "O singură dată",
        codeSteps = listOf("QR la ieșirea din ride"),
    ),
    Quest(
        id = 10, title = "Lost & Found Hero",
        description = "Ai găsit un obiect pierdut? Predă-l la punctul oficial Lost & Found. Punctele se acordă doar pe baza codului primit de la staff, niciodată doar pe poză.",
        location = "Punctul Lost & Found", start = "00:00", end = "23:59",
        points = QuestPointsConfig.LOST_FOUND, route = "proof/10",
        frequencyLabel = "Recurent, cu limită zilnică",
        codeSteps = listOf("Cod de confirmare de la staff-ul Lost & Found"),
        photosNeeded = 1, photoHint = "Poză cu obiectul găsit, făcută la descoperire",
    ),
    Quest(
        id = 11, title = "Squad Selfie at Secondary Stage",
        description = "Fă un selfie de grup (minim 2-3 persoane) la scena secundară.",
        location = "Scena secundară", start = "00:00", end = "23:59",
        points = QuestPointsConfig.SQUAD_SELFIE, route = "proof/11",
        frequencyLabel = "1 / zi",
        codeSteps = listOf("QR / cod al scenei secundare"),
        photosNeeded = 1, photoHint = "Poză de grup",
    ),
    Quest(
        id = 12, title = "Hydration / Chill Checkpoint",
        description = "Ia o pauză la un punct de hidratare sau într-o zonă de chill.",
        location = "Zonele de hidratare / chill", start = "00:00", end = "23:59",
        points = QuestPointsConfig.HYDRATION, route = "proof/12",
        frequencyLabel = "Recurent, cu cooldown",
        codeSteps = listOf("QR / cod al punctului de hidratare"),
        photosNeeded = 1, photoHint = "Poză cu sticla sau paharul de apă",
    ),
    Quest(
        id = 13, title = "Last One Standing (4 AM Survivor)",
        description = "Rămâi până târziu. Quest-ul e activ doar între 03:00 și 05:30, într-o zonă de food, hidratare sau chill.",
        location = "Zonă food / chill", start = "03:00", end = "05:30",
        points = QuestPointsConfig.LAST_ONE_STANDING, route = "proof/13",
        frequencyLabel = "Doar 03:00 – 05:30",
        codeSteps = listOf("QR / cod al zonei"),
        photosNeeded = 1, photoHint = "Poză de grup sau de sesiune",
        windowStart = LocalTime.of(3, 0), windowEnd = LocalTime.of(5, 30),
    ),
)

// Catalogul de recompense e în rewards/data/RewardsCatalog.kt (prețuri în RewardPricesConfig).