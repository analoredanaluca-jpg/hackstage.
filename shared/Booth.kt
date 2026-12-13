package ro.hackstage.band

/** Stable event assignments. Keep these aligned with Mission Control's sponsor bits. */
enum class Booth(val bit: Int, val label: String) {
    AQUA_ZERO(0, "Booth 1 · AquaZero"),
    BEACH_PLEASE(1, "Booth 2 · Beach, Please!"),
    SPONSOR_X(2, "Booth 3 · Sponsor X");

    val questId get() = 1000 + bit
    val creditKey get() = "booth:$bit"

    fun visited(mask: Long): Boolean = mask >= 0 && (mask and (1L shl bit)) != 0L

    companion object {
        fun labelFor(bit: Int) = entries.find { it.bit == bit }?.label ?: "Sponsor bit $bit"
    }
}
