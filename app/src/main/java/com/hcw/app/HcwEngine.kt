package com.hcw.app

class HcwEngine {

    private val coinName = "Honest Chain World"
    private val coinSymbol = "HCW"
    private val maxSupply = "21,000,000 HCW"

    fun getNetworkInfo(): String {
        return """
            Coin: $coinName ($coinSymbol)
            Max Supply: $maxSupply
            Status: Connected to HCW Network
        """.trimIndent()
    }
}
