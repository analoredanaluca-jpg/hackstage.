package com.example.questsapp.data

/** Aici schimbi XP-ul fiecărui sidequest. */
object QuestPointsConfig {
    const val BAG_CHECK = 150
    const val BRAND_SAFARI = 200
    const val GATE_SWITCH = 250
    const val SCAVENGER_HUNT = 200
    const val STICKER = 300
    const val SOCIAL_FLEX = 150
    const val FIRST_BUMP = 100
    const val ARCADE = 350
    const val RIDE = 300
    const val LOST_FOUND = 350
    const val SQUAD_SELFIE = 200
    const val HYDRATION = 150
    const val LAST_ONE_STANDING = 300
    const val BOOTH_VISIT = 200

    /** Punctele de la care e plină bara de progres. */
    const val GOAL = 15_000

    /** true = ignoră ferestrele orare (pentru test). Pune false la festival. */
    const val IGNORE_TIME_WINDOWS = true

    /** true = arată codurile de test pe ecran. Pune false la festival. */
    const val SHOW_DEMO_HINTS = true

    /** Coduri de test, în locul codurilor reale de la staff/QR. Cheia = id-ul quest-ului. */
    val DEMO_CODES: Map<Int, List<String>> = mapOf(
        2 to listOf("1234"),
        3 to listOf("MAIN", "SECOND"),
        8 to listOf("ARCADE"),
        9 to listOf("RIDE"),
        10 to listOf("LOSTFOUND"),
        11 to listOf("STAGE2"),
        12 to listOf("WATER"),
        13 to listOf("LATE"),
    )
}