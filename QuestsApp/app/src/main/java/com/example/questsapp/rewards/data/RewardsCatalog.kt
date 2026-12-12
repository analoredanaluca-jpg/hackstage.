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
        "Accesul este condiționat de regulile și aprobarea organizatorilor. Data și ora turului se stabilesc cu echipa BP."

    val defaults: List<RewardEntity> = listOf(
        // ---------- 1. Instant Festival Perks ----------
        RewardEntity(
            id = "perk_sticker_pack", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "🏷️",
            title = "Sticker Pack BP / App",
            description = "Pack de stickere fizice de lipit.",
            costXp = P.STICKER_PACK, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Mergi la Info Point / standul app-ului și arată QR-ul. Staff-ul confirmă cu PIN-ul.",
            sortOrder = 10,
        ),
        RewardEntity(
            id = "perk_hydration", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "💧",
            title = "Apă rece / Hydration Pass",
            description = "O apă rece la un punct partener de hidratare.",
            costXp = P.HYDRATION_PASS, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Arată QR-ul la orice punct partener de hidratare. Staff-ul confirmă cu PIN-ul.",
            sortOrder = 20,
        ),
        RewardEntity(
            id = "perk_coffee", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "☕",
            title = "Cafea / Iced Coffee / Energizant",
            description = "La alegere, la un stand partener.",
            costXp = P.COFFEE_ENERGY, redeemMethod = RedeemMethod.STAFF_PIN,
            usageInstructions = "Spune la stand că ai un voucher din app. Dă telefonul barista-ului ca să introducă PIN-ul.",
            sortOrder = 30,
        ),
        RewardEntity(
            id = "perk_polaroid", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "📸",
            title = "Photobooth / Polaroid Print",
            description = "Un print fizic de la photobooth.",
            costXp = P.POLAROID_PRINT, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Arată QR-ul operatorului de la photobooth înainte de poză.",
            sortOrder = 40,
        ),
        RewardEntity(
            id = "perk_snack", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "🍕",
            title = "Snack / Food Bite",
            description = "O felie de pizza sau o gustare rapidă la un partener.",
            costXp = P.SNACK_BITE, redeemMethod = RedeemMethod.STAFF_PIN,
            usageInstructions = "La casa partenerului, înainte de comandă. Staff-ul introduce PIN-ul în telefonul tău.",
            sortOrder = 50,
        ),
        RewardEntity(
            id = "perk_fast_lane", category = INSTANT_PERKS, kind = RewardKind.CLAIM, emoji = "⚡",
            title = "Fast-Lane / Skip-the-Line Token",
            description = "Acces rapid la un stand sau o activare parteneră.",
            costXp = P.FAST_LANE, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Mergi pe culoarul Fast-Lane și deschide ecranul animat. Staff-ul verifică ceasul live și confirmă.",
            sortOrder = 60,
        ),

        // ---------- 2. Nibiru Deals & Vouchers ----------
        RewardEntity(
            id = "nibiru_amusement", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🎢",
            title = "Nibiru Amusement Park",
            description = "25% reducere la un ride sau 1+1 tură bonus.",
            costXp = P.NIBIRU_AMUSEMENT, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "La casa parcului de distracții din Nibiru, arată QR-ul înainte de plată. O singură folosire.",
            sortOrder = 110,
        ),
        RewardEntity(
            id = "nibiru_food_beer", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🍺",
            title = "Nibiru Food & Beer Garden",
            description = "20% reducere sau 1+1 la băuturi.",
            costXp = P.NIBIRU_FOOD_BEER, redeemMethod = RedeemMethod.STAFF_PIN,
            usageInstructions = "Spune ospătarului înainte de nota de plată. Staff-ul introduce PIN-ul. Băuturile alcoolice doar 18+, cu act.",
            sortOrder = 120,
        ),
        RewardEntity(
            id = "nibiru_museum", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🪐",
            title = "Museum of Planets / Atracții Nibiru",
            description = "2 bilete la preț de 1 sau 30% reducere.",
            costXp = P.NIBIRU_MUSEUM, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Arată QR-ul la casa de bilete a atracției. Valabil pentru 2 persoane în aceeași vizită.",
            sortOrder = 130,
        ),
        RewardEntity(
            id = "nibiru_shopping", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🛍️",
            title = "Nibiru Shopping District",
            description = "Voucher de 15–20% reducere în magazinele partenere.",
            costXp = P.NIBIRU_SHOPPING, redeemMethod = RedeemMethod.STAFF_PIN,
            usageInstructions = "Procentul exact e afișat în magazin. Arată codul la casă; vânzătorul introduce PIN-ul.",
            sortOrder = 140,
        ),
        RewardEntity(
            id = "nibiru_arena", category = NIBIRU_DEALS, kind = RewardKind.CLAIM, emoji = "🎧",
            title = "Nibiru Arena / Club Night",
            description = "Cod de 25% reducere la seri și evenimente în Nibiru.",
            costXp = P.NIBIRU_ARENA, redeemMethod = RedeemMethod.QR_SCAN,
            usageInstructions = "Folosește codul la cumpărarea biletului (online sau la casă). La intrare arată QR-ul.",
            sortOrder = 150,
        ),

        // ---------- 3. Legendary Drops & Raffles ----------
        RewardEntity(
            id = "raffle_golden_pass", category = LEGENDARY, kind = RewardKind.RAFFLE, emoji = "🎟️",
            title = "Tombolă: Golden Summer Pass",
            description = "Acces la serile/evenimentele Nibiru sau la ediția următoare BP. Mai multe bilete = șanse mai mari.",
            costXp = P.RAFFLE_GOLDEN_PASS, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Extragerea are loc în ultima seară de festival. Câștigătorii sunt anunțați în app.",
            sortOrder = 210,
        ),
        RewardEntity(
            id = "raffle_hq_tour", category = LEGENDARY, kind = RewardKind.RAFFLE, emoji = "🏢",
            title = "Tombolă: Turul Biroului / HQ-ului",
            description = "Un tur scurt al biroului, al spațiului de creație sau al control room-ului.",
            costXp = P.RAFFLE_HQ_TOUR, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Extragerea are loc în ultima seară de festival. Câștigătorii sunt contactați prin app.",
            disclaimer = HQ_DISCLAIMER,
            sortOrder = 220,
        ),
        RewardEntity(
            id = "legend_vault_box", category = LEGENDARY, kind = RewardKind.CLAIM, emoji = "🧰",
            title = "„The Vault” Mystery Box",
            description = "Cutie surpriză cu merch și goodies. Stoc limitat pe fiecare drop.",
            costXp = P.VAULT_MYSTERY_BOX, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Ridic-o de la Merch Tent. Deschide ecranul animat; staff-ul verifică ceasul live și confirmă cu PIN-ul.",
            stockRemaining = 25, dropWindowStartMin = 20 * 60, dropWindowEndMin = 22 * 60,
            sortOrder = 230,
        ),
        RewardEntity(
            id = "legend_hq_tour_direct", category = LEGENDARY, kind = RewardKind.CLAIM, emoji = "🛰️",
            title = "Turul HQ-ului: Claim direct",
            description = "Pass direct pentru turul biroului / HQ-ului, fără tombolă. Drop rar, stoc ultra-limitat.",
            costXp = P.HQ_TOUR_DIRECT, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Prezintă-te la Info Point cu ecranul animat deschis. Echipa îți confirmă data turului.",
            disclaimer = HQ_DISCLAIMER,
            stockRemaining = 3, dropWindowStartMin = 18 * 60, dropWindowEndMin = 19 * 60,
            sortOrder = 240,
        ),
        RewardEntity(
            id = "legend_signed_merch", category = LEGENDARY, kind = RewardKind.CLAIM, emoji = "✍️",
            title = "Limited Drop Merch / Articol semnat",
            description = "Merch din drop limitat sau un articol semnat. Stoc extrem de limitat.",
            costXp = P.LIMITED_MERCH, redeemMethod = RedeemMethod.TIMER_CONFIRM,
            usageInstructions = "Ridică-l de la Merch Tent cu ecranul animat deschis și un act de identitate.",
            stockRemaining = 5,
            sortOrder = 250,
        ),
    )
}
