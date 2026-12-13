package com.example.questsapp.rewards.data

import java.time.LocalDate
import java.time.ZoneId

/**
 * Aici schimbi prețurile în XP ale recompenselor (ca QuestPointsConfig pentru quest-uri).
 * Quest-urile dau 100–350 XP, deci Legendary înseamnă grind de mai multe zile.
 */
object RewardPricesConfig {
    // Calibrare: un participant obișnuit strânge ~800 puncte/zi (~5.000 pe festival),
    // unul activ ~1.600/zi (~9.000), unul hardcore ~12.000–14.000.

    // 1. Instant Festival Perks: ~o jumătate de zi – o zi de quest-uri.
    const val STICKER_PACK = 400
    const val HYDRATION_PASS = 500
    const val COFFEE_ENERGY = 750
    const val POLAROID_PRINT = 900
    const val SNACK_BITE = 1_100
    const val FAST_LANE = 1_500

    // 2. Nibiru Deals & Vouchers: reduceri cu valoare reală, ~1–2 zile de quest-uri.
    const val NIBIRU_AMUSEMENT = 1_200
    const val NIBIRU_FOOD_BEER = 1_500
    const val NIBIRU_MUSEUM = 1_800
    const val NIBIRU_SHOPPING = 2_000
    const val NIBIRU_ARENA = 2_500

    // 3. Legendary Drops & Raffles: pentru cei care joacă tot festivalul.
    const val RAFFLE_GOLDEN_PASS = 3_000   // per bilet
    const val RAFFLE_HQ_TOUR = 3_500       // per bilet
    const val VAULT_MYSTERY_BOX = 9_000
    const val HQ_TOUR_DIRECT = 13_000
    const val LIMITED_MERCH = 15_000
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

    /**
     * true = la fiecare pornire a aplicației soldul de puncte începe de la 0 (pentru demo).
     * Voucherele și biletele de tombolă deja luate rămân. Pune false la festival.
     */
    const val RESET_POINTS_ON_LAUNCH = true

    /** true = ignoră fereastra orară a drop-urilor (pentru test). Pune false la festival. */
    const val IGNORE_DROP_WINDOWS = true

    /** true = arată PIN-ul de staff demo pe ecran. Pune false la festival. */
    const val SHOW_DEMO_PIN = true

    /** Cât timp ține ecranul animat anti-abuz înainte să se închidă singur. */
    const val REDEEM_SCREEN_SECONDS = 90
}
