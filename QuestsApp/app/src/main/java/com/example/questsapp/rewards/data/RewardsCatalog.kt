package com.example.questsapp.rewards.data

import com.example.questsapp.rewards.data.RewardCategory.INSTANT_PERKS
import com.example.questsapp.rewards.data.RewardCategory.LEGENDARY
import com.example.questsapp.rewards.data.RewardCategory.NIBIRU_DEALS
import com.example.questsapp.rewards.data.RewardPricesConfig as P

/**
 * Catalogul implicit. Se inserează în Room la prima pornire (fără să suprascrie stocul existent).
 * Id-urile sunt stabile: nu le schimba după lansare, sunt legate de voucherele deja emise.
 */
object RewardsCatalog {

    private const val HQ_DISCLAIMER =
        "Access depends on the organizers' rules and approval. The tour date and time are set with the BP team."

    val defaults: List<RewardEntity> = listOf(
        // ---------- 1. Instant Festival Perks ----------
        RewardEntity(
            id = "perk_sticker_pack", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "🏷️",
            title = "Sticker Pack BP / App",
            description = "A pack of physical stickers.",
            costXp = P.STICKER_PACK, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Go to the Info Point / app stand and show the QR. Staff confirm with their PIN.",
            sortOrder = 10,
        ),
        RewardEntity(
            id = "perk_hydration", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "💧",
            title = "Cold Water / Hydration Pass",
            description = "A cold water at a partner hydration point.",
            costXp = P.HYDRATION_PASS, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Show the QR at any partner hydration point. Staff confirm with their PIN.",
            sortOrder = 20,
        ),
        RewardEntity(
            id = "perk_coffee", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "☕",
            title = "Coffee / Iced Coffee / Energy Drink",
            description = "Your choice, at a partner stand.",
            costXp = P.COFFEE_ENERGY, redeemMethod = RedeemMethod.STAFF_PIN,
            usageInstructions = "Tell the stand you have an app voucher. Hand your phone to the barista to enter the PIN.",
            sortOrder = 30,
        ),
        RewardEntity(
            id = "perk_polaroid", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "📸",
            title = "Photobooth / Polaroid Print",
            description = "A physical print from the photobooth.",
            costXp = P.POLAROID_PRINT, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Show the QR to the photobooth operator before your photo.",
            sortOrder = 40,
        ),
        RewardEntity(
            id = "perk_snack", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "🍕",
            title = "Snack / Food Bite",
            description = "A slice of pizza or a quick snack at a partner.",
            costXp = P.SNACK_BITE, redeemMethod = RedeemMethod.STAFF_PIN,
            usageInstructions = "At the partner's till, before you order. Staff enter the PIN on your phone.",
            sortOrder = 50,
        ),
        RewardEntity(
            id = "perk_fast_lane", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "⚡",
            title = "Fast-Lane / Skip-the-Line Token",
            description = "Fast access to a partner stand or activation.",
            costXp = P.FAST_LANE, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Go to the Fast-Lane and open the animated screen. Staff check the live clock and confirm.",
            sortOrder = 60,
        ),

        // ---------- 2. Nibiru Deals & Vouchers ----------
        RewardEntity(
            id = "nibiru_amusement", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🎢",
            title = "Nibiru Amusement Park",
            description = "25% off a ride or a 1+1 bonus ride.",
            costXp = P.NIBIRU_AMUSEMENT, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "At the Nibiru amusement park till, show the QR before paying. Single use.",
            sortOrder = 110,
        ),
        RewardEntity(
            id = "nibiru_food_beer", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🍺",
            title = "Nibiru Food & Beer Garden",
            description = "20% off or 1+1 on drinks.",
            costXp = P.NIBIRU_FOOD_BEER, redeemMethod = RedeemMethod.STAFF_PIN,
            usageInstructions = "Tell your server before the bill. Staff enter the PIN. Alcoholic drinks 18+ only, with ID.",
            sortOrder = 120,
        ),
        RewardEntity(
            id = "nibiru_museum", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🪐",
            title = "Museum of Planets / Nibiru Attractions",
            description = "2 tickets for the price of 1 or 30% off.",
            costXp = P.NIBIRU_MUSEUM, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Show the QR at the attraction's ticket office. Valid for 2 people on the same visit.",
            sortOrder = 130,
        ),
        RewardEntity(
            id = "nibiru_shopping", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🛍️",
            title = "Nibiru Shopping District",
            description = "A 15–20% off voucher at partner shops.",
            costXp = P.NIBIRU_SHOPPING, redeemMethod = RedeemMethod.STAFF_PIN,
            usageInstructions = "The exact discount is shown in store. Show the code at the till; the cashier enters the PIN.",
            sortOrder = 140,
        ),
        RewardEntity(
            id = "nibiru_arena", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🎧",
            title = "Nibiru Arena / Club Night",
            description = "A 25% off code for nights and events at Nibiru.",
            costXp = P.NIBIRU_ARENA, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Use the code when buying your ticket (online or at the box office). Show the QR at the entrance.",
            sortOrder = 150,
        ),

        // ---------- 3. Legendary Drops & Raffles ----------
        RewardEntity(
            id = "raffle_golden_pass", category = LEGENDARY, kind = RewardKind.RAFFLE, emoji = "🎟️",
            title = "Raffle: Golden Summer Pass",
            description = "Access to Nibiru nights/events or next year's BP. More tickets = better odds.",
            costXp = P.RAFFLE_GOLDEN_PASS, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "The draw takes place on the last night of the festival. Winners are announced in the app.",
            sortOrder = 210,
        ),
        RewardEntity(
            id = "raffle_hq_tour", category = LEGENDARY, kind = RewardKind.RAFFLE, emoji = "🏢",
            title = "Raffle: Office / HQ Tour",
            description = "A short tour of the office, the creative space or the control room.",
            costXp = P.RAFFLE_HQ_TOUR, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "The draw takes place on the last night of the festival. Winners are contacted through the app.",
            disclaimer = HQ_DISCLAIMER,
            sortOrder = 220,
        ),
        RewardEntity(
            id = "legend_vault_box", category = LEGENDARY, kind = RewardKind.CLAIM, emoji = "🧰",
            title = "\"The Vault\" Mystery Box",
            description = "A surprise box with merch and goodies. Limited stock per drop.",
            costXp = P.VAULT_MYSTERY_BOX, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Pick it up at the Merch Tent. Open the animated screen; staff check the live clock and confirm with their PIN.",
            stockRemaining = 25, dropWindowStartMin = 20 * 60, dropWindowEndMin = 22 * 60,
            sortOrder = 230,
        ),
        RewardEntity(
            id = "legend_hq_tour_direct", category = LEGENDARY, kind = RewardKind.CLAIM, emoji = "🛰️",
            title = "HQ Tour: Direct Claim",
            description = "A direct pass for the office / HQ tour, no raffle. Rare drop, ultra-limited stock.",
            costXp = P.HQ_TOUR_DIRECT, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Come to the Info Point with the animated screen open. The team confirms your tour date.",
            disclaimer = HQ_DISCLAIMER,
            stockRemaining = 3, dropWindowStartMin = 18 * 60, dropWindowEndMin = 19 * 60,
            sortOrder = 240,
        ),
        RewardEntity(
            id = "legend_signed_merch", category = LEGENDARY, kind = RewardKind.CLAIM, emoji = "✍️",
            title = "Limited Drop Merch / Signed Item",
            description = "Limited-drop merch or a signed item. Extremely limited stock.",
            costXp = P.LIMITED_MERCH, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Pick it up at the Merch Tent with the animated screen open and a photo ID.",
            stockRemaining = 5,
            sortOrder = 250,
        ),
    )
}
