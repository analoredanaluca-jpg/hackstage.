package com.example.questsapp.rewards.data

import java.security.SecureRandom

object VoucherCodes {
    /** Fără caractere ușor de confundat la citit de pe ecran (0/O, 1/I/L). */
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private val random = SecureRandom()

    fun prefixFor(category: RewardCategory): String = when (category) {
        RewardCategory.INSTANT_PERKS -> "BP"
        RewardCategory.NIBIRU_DEALS -> "NIB"
        RewardCategory.LEGENDARY -> "LGD"
    }

    /** Ex: NIB-7KQ4-M2XP */
    fun generate(prefix: String): String {
        fun block() = buildString { repeat(4) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
        return "$prefix-${block()}-${block()}"
    }
}
