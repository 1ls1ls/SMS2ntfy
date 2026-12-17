package io.github.sms2ntfy.data

const val UNKNOWN_SLOT = -1

data class Topics(val sim1: String = "", val sim2: String = "") {
    val configured: Boolean get() = sim1.isNotEmpty() || sim2.isNotEmpty()

    fun forSlot(slot: Int): String? = when (slot) {
        0 -> sim1
        1 -> sim2
        UNKNOWN_SLOT -> sim1.takeIf { it == sim2 }
        else -> null
    }?.takeIf { it.isNotEmpty() }

    companion object {
        private val format = Regex("[-_a-zA-Z0-9]{1,64}")
        private val reserved = setOf(
            "docs", "static", "file", "app", "metrics", "account", "settings", "signup", "login", "v1"
        )

        fun valid(topic: String) = format.matches(topic) && topic !in reserved
    }
}

fun simLabel(slot: Int) = if (slot == UNKNOWN_SLOT) "Unknown SIM" else "SIM ${slot + 1}"
