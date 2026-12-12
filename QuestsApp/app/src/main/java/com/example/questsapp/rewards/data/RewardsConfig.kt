package com.example.questsapp.rewards.data

import java.time.LocalDate
import java.time.ZoneId

/**
 * Aici schimbi prețurile în XP ale recompenselor (ca QuestPointsConfig pentru quest-uri).
 * Quest-urile dau 100–350 XP, deci Legendary înseamnă grind de mai multe zile.
 */
object RewardPricesConfig {
    // 1. Instant Festival Perks
    const val STICKER_PACK = 150
    const val HYDRATION_PASS = 200
    const val COFFEE_ENERGY = 300
    const val POLAROID_PRINT = 350
    const val SNACK_BITE = 450
    const val FAST_LANE = 600

    // 2. Nibiru Deals & Vouchers
    const val NIBIRU_AMUSEMENT = 400
    const val NIBIRU_FOOD_BEER = 500
    const val NIBIRU_MUSEUM = 550
    const val NIBIRU_SHOPPING = 650
    const val NIBIRU_ARENA = 750

    // 3. Legendary Drops & Raffles
    const val RAFFLE_GOLDEN_PASS = 2_500   // per bilet
    const val RAFFLE_HQ_TOUR = 3_000       // per bilet
    const val VAULT_MYSTERY_BOX = 6_000
    const val HQ_TOUR_DIRECT = 8_500
    const val LIMITED_MERCH = 10_000
}

object RewardsConfig {
    val ZONE: ZoneId = ZoneId.of("Europe/Bucharest")

    /** Ultima zi de festival: perk-urile instant expiră la sfârșitul ei. */
    val FESTIVAL_LAST_DAY: LocalDate = LocalDate.of(2027, 7, 11)

    /** Ultima zi de sezon Nibiru: voucherele Nibiru sunt valabile până atunci. */
    val NIBIRU_SEASON_END: LocalDate = LocalDate.of(2027, 8, 31)

    /** Câte ore are câștigătorul unui drop Legendary să-l ridice. */
    const val LEGENDARY_PICKUP_HOURS = 48L

    /** Câte bilete poate aloca userul într-o singură intrare la tombolă. */
    const val MAX_TICKETS_PER_ENTRY = 10

    /**
     * PIN-ul de staff pentru demo. În producție PIN-ul se validează pe server
     * (sau cu un PIN rotativ per stand); nu-l lăsa hardcodat la festival.
     */
    const val DEMO_STAFF_PIN = "2027"

    /** true = ignoră fereastra orară a drop-urilor (pentru test). Pune false la festival. */
    const val IGNORE_DROP_WINDOWS = true

    /** true = arată PIN-ul de staff demo pe ecran. Pune false la festival. */
    const val SHOW_DEMO_PIN = true

    /** Cât timp ține ecranul animat anti-abuz înainte să se închidă singur. */
    const val REDEEM_SCREEN_SECONDS = 90
}
