package com.example.questsapp.data

import ro.hackstage.band.Booth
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
        description = "Take a photo of what's in your bag and see what's allowed at the gate, so you skip the security queue.",
        location = "Before entry", start = "00:00", end = "23:59",
        points = QuestPointsConfig.BAG_CHECK, featured = true,
        route = "bagcheck", frequencyLabel = "1 / day",
    ),
    Quest(
        id = 2, title = "Brand Safari & Activations",
        description = "Partner brands have their own stands (tents) around the festival. Go to one, take part in the mini-challenge they're running (a game, a photo, a tasting) and, once you've finished, the promoter at the stand gives you a 4-digit PIN or shows you a QR code. Enter it here to get your points. You can do this at every brand, once per brand per day.",
        location = "Partner brand stands", start = "00:00", end = "23:59",
        points = QuestPointsConfig.BRAND_SAFARI, route = "proof/2",
        frequencyLabel = "200 points / brand · 1 / brand / day",
        codeSteps = listOf("QR at the stand or 4-digit PIN from the promoter"),
    ),
    Quest(
        id = 3, title = "Gate Switch: Main vs. Second Entrance",
        description = "Enter through both gates, Main and Second, on the same day to help ease the main entrance.",
        location = "Main gate + second gate", start = "00:00", end = "23:59",
        points = QuestPointsConfig.GATE_SWITCH, route = "proof/3",
        frequencyLabel = "1 / day",
        codeSteps = listOf("Main Gate QR / code", "Second Gate QR / code"),
    ),
    Quest(
        id = 4, title = "Scavenger Hunt: Palm Trees",
        description = "Find 3 different palm trees around the festival and take a photo of each one. Every photo has to be new and different; the same photo can't be added twice.",
        location = "Anywhere at the festival", start = "00:00", end = "23:59",
        points = QuestPointsConfig.SCAVENGER_HUNT, route = "proof/4",
        frequencyLabel = "1 / day",
        photosNeeded = 3, photoHint = "Palm trees",
    ),
    Quest(
        id = 5, title = "Mark Your Territory (Sticker Challenge)",
        description = "Two photos: the board without your sticker, then the same shot after you've stuck it in an allowed spot. Don't cover the main text or sponsor logos, and don't vandalize anything.",
        location = "The sticker board", start = "00:00", end = "23:59",
        points = QuestPointsConfig.STICKER, route = "proof/5",
        repeat = Repeat.ONCE, frequencyLabel = "One time only",
        photosNeeded = 2, photoHint = "1) before  2) after, in this order",
    ),
    Quest(
        id = 6, title = "BP Social Flex (Instagram Share)",
        description = "Post a festival photo on Instagram with the required tag and upload a screenshot of the post.",
        location = "Instagram", start = "00:00", end = "23:59",
        points = QuestPointsConfig.SOCIAL_FLEX, route = "proof/6",
        frequencyLabel = "1 / day",
        photosNeeded = 1, photoHint = "Screenshot of the post",
    ),
    Quest(
        id = 7, title = "First Bump!",
        description = "Meet another festival-goer and bump your phones together. You both get points and become Festival Buddies.",
        location = "Anywhere at the festival", start = "00:00", end = "23:59",
        points = QuestPointsConfig.FIRST_BUMP, route = "proof/7",
        repeat = Repeat.ONCE, frequencyLabel = "One time only",
        comingSoon = true,
    ),
    Quest(
        id = 8, title = "Arcade & Claw Master",
        description = "Win a plush from the claw machines in the arcade zone.",
        location = "Arcade zone", start = "00:00", end = "23:59",
        points = QuestPointsConfig.ARCADE, route = "proof/8",
        repeat = Repeat.ONCE, frequencyLabel = "One time only",
        codeSteps = listOf("Arcade zone QR / code"),
        photosNeeded = 1, photoHint = "Photo of the plush you won",
    ),
    Quest(
        id = 9, title = "Adrenaline Rush (Festival Ride)",
        description = "Take a spin on one of the festival rides.",
        location = "Rides area", start = "00:00", end = "23:59",
        points = QuestPointsConfig.RIDE, route = "proof/9",
        repeat = Repeat.ONCE, frequencyLabel = "One time only",
        codeSteps = listOf("QR at the ride exit"),
    ),
    Quest(
        id = 10, title = "Lost & Found Hero",
        description = "Found a lost item? Hand it in at the official Lost & Found point. Points are only given with the code from staff, never for a photo alone.",
        location = "Lost & Found point", start = "00:00", end = "23:59",
        points = QuestPointsConfig.LOST_FOUND, route = "proof/10",
        frequencyLabel = "Recurring, with a daily limit",
        codeSteps = listOf("Confirmation code from Lost & Found staff"),
        photosNeeded = 1, photoHint = "Photo of the item, taken when you found it",
    ),
    Quest(
        id = 11, title = "Squad Selfie at Secondary Stage",
        description = "Take a group selfie (at least 2-3 people) at the secondary stage.",
        location = "Secondary stage", start = "00:00", end = "23:59",
        points = QuestPointsConfig.SQUAD_SELFIE, route = "proof/11",
        frequencyLabel = "1 / day",
        codeSteps = listOf("Secondary stage QR / code"),
        photosNeeded = 1, photoHint = "Group photo",
    ),
    Quest(
        id = 12, title = "Hydration / Chill Checkpoint",
        description = "Take a break at a hydration point or in a chill zone.",
        location = "Hydration / chill zones", start = "00:00", end = "23:59",
        points = QuestPointsConfig.HYDRATION, route = "proof/12",
        frequencyLabel = "Recurring, with cooldown",
        codeSteps = listOf("Hydration point QR / code"),
        photosNeeded = 1, photoHint = "Photo of your water bottle or cup",
    ),
    Quest(
        id = 13, title = "Last One Standing (4 AM Survivor)",
        description = "Stay up late. This quest is only active between 03:00 and 05:30, in a food, hydration or chill zone.",
        location = "Food / chill zone", start = "03:00", end = "05:30",
        points = QuestPointsConfig.LAST_ONE_STANDING, route = "proof/13",
        frequencyLabel = "Only 03:00 – 05:30",
        codeSteps = listOf("Zone QR / code"),
        photosNeeded = 1, photoHint = "Group or session photo",
        windowStart = LocalTime.of(3, 0), windowEnd = LocalTime.of(5, 30),
    ),
) + Booth.entries.map { booth ->
    Quest(
        id = booth.questId,
        title = booth.label,
        description = "Visit ${booth.label}, complete the booth challenge, and tap your wristband at the booth scanner. Then scan your wristband in My Wristband to complete this quest.",
        location = booth.label,
        start = "00:00",
        end = "23:59",
        points = QuestPointsConfig.BOOTH_VISIT,
        route = "bracelet",
        repeat = Repeat.ONCE,
        frequencyLabel = "Booth stamp · One time only",
    )
}

// The rewards catalog is in rewards/data/RewardsCatalog.kt (prices in RewardPricesConfig).
