cat << 'EOF' > ~/hcw-android-app/app/src/main/java/com/hcw/mobile/HcwEngine.kt
package com.hcw.mobile

import android.content.Context
import org.bouncycastle.jce.ECNamedCurveTable
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.*
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

data class Tx(
    val type: String,
    val asset: String,
    val sender: String,
    val receiver: String,
    val amount: Long,
    val pubkeyHex: String,
    val sigHex: String
)

data class Block(
    val index: Long,
    val timestamp: Long,
    val difficulty: Int,
    var nonce: Long,
    val prevHash: String,
    var hash: String,
    val txs: List<Tx>
) {
    fun headerStr(): String {
        val sb = StringBuilder()
        sb.append("$index|$timestamp|$difficulty|$prevHash|$nonce|")
        for (t in txs) {
            sb.append("${t.type}:${t.asset}:${t.sender}:${t.receiver}:${t.amount}:${t.sigHex};")
        }
        return sb.toString()
    }

    fun serialize(): String {
        val sb = StringBuilder()
        sb.append("BLOCK|$index|$timestamp|$difficulty|$nonce|$prevHash|$hash\n")
        for (t in txs) {
            sb.append("TX|${t.type}|${t.asset}|${t.sender}|${t.receiver}|${t.amount}|${t.pubkeyHex}|${t.sigHex}\n")
        }
        return sb.toString()
    }
}

object HcwEngine {
    const val CHAIN_PER_HCW = 100_000_000L
    const val TRANSFER_FEE = 1000L
    const val GENESIS_TIME = 1766534400L
    const val TWELVE_YEARS_SEC = 378432000L
    const val EMERGENCY_DROP_SEC = 7200L
    const val TARGET_SPACING_SEC = 600L
    const val ASERT_HALF_LIFE_SEC = 172800.0
    const val BASE_DIFFICULTY = 3

    // --- 10 लाख+ माइनर्स के लिए सर्वर सुरक्षा व फीस सेटिंग्स ---
    const val SERVER_FEE_PERCENT = 2L
    const val SERVER_MAINTENANCE_WALLET = "hc1_YAHAN_APNA_WALLET_ADDRESS_DALEN"
    const val BASE_COOLDOWN_MS = 30000L   // कम से कम 30 सेकंड का अंतराल
    const val MAX_JITTER_MS = 10000L      // 0-10 सेकंड रैंडम देरी ताकि 10 लाख फ़ोन एक साथ न टकराएँ

    private var nextAllowedFetchTime = 0L
    private var cachedChain: List<Block> = emptyList()

    init {
        Security.removeProvider("BC")
        Security.addProvider(BouncyCastleProvider())
    }

    fun sha256Raw(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data)

    fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    fun loadOrCreateWallet(context: Context): KeyPair {
        val privFile = File(context.filesDir, "hcw_priv.der")
        val pubFile = File(context.filesDir, "hcw_pub.der")
        val kf = KeyFactory.getInstance("EC", "BC")

        if (privFile.exists() && pubFile.exists()) {
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
            val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
            return KeyPair(pub, priv)
        }

        val kpg = KeyPairGenerator.getInstance("EC", "BC")
        kpg.initialize(ECNamedCurveTable.getParameterSpec("secp256k1"), SecureRandom())
        val kp = kpg.generateKeyPair()
        privFile.writeBytes(kp.private.encoded)
        pubFile.writeBytes(kp.public.encoded)
        return kp
    }

    fun getPubKeyHex(kp: KeyPair): String = toHex(kp.public.encoded)

    fun getAddress(pubHex: String): String =
        "hc1" + toHex(sha256Raw(pubHex.toByteArray(Charsets.UTF_8))).substring(0, 38)

    fun signMessage(privKey: PrivateKey, msg: String): String {
        val sig = Signature.getInstance("SHA256withECDSA", "BC")
        sig.initSign(privKey)
        sig.update(msg.toByteArray(Charsets.UTF_8))
        return toHex(sig.sign())
    }

    fun createCoinbaseTxs(height: Long, minerAddress: String): List<Tx> {
        val totalReward = getBlockReward(height)
        if (totalReward <= 0L) return emptyList()
        val serverShare = (totalReward * SERVER_FEE_PERCENT) / 100L
        val minerShare = totalReward - serverShare
        return listOf(
            Tx("COINBASE", "HCW", "COINBASE", minerAddress, minerShare, "", ""),
            Tx("COINBASE", "HCW", "COINBASE", SERVER_MAINTENANCE_WALLET, serverShare, "", "")
        )
    }

    fun hcwHash(header: String, timestamp: Long): String {
        val seed = sha256Raw(header.toByteArray(Charsets.UTF_8))
        if (timestamp < (GENESIS_TIME + TWELVE_YEARS_SEC)) {
            val memBlocks = 65536
            val scratchpad = LongArray(memBlocks * 4)
            val buf = ByteBuffer.wrap(seed).order(ByteOrder.LITTLE_ENDIAN)
            var s0 = buf.long
            var s1 = buf.long
            var s2 = buf.long
            var s3 = buf.long

            for (i in 0 until memBlocks) {
                val idxLong = i.toLong()
                s0 = s0 xor (idxLong * -7046029254386353131L)
                s1 = (s1 shl 13) or (s1 ushr 51)
                s2 += (s0 xor s3)
                s3 = s3 xor (s1 + idxLong)
                val base = i * 4
                scratchpad[base] = s0
                scratchpad[base + 1] = s1
                scratchpad[base + 2] = s2
                scratchpad[base + 3] = s3
            }

            for (round in 0 until 2048) {
                val idx = ((s0 xor s2).toULong() % memBlocks.toULong()).toInt()
                val base = idx * 4
                s0 = s0 xor scratchpad[base]
                s1 += scratchpad[base + 1]
                s2 = s2 xor scratchpad[base + 2]
                s3 += scratchpad[base + 3]
                scratchpad[base] = s1 xor round.toLong()
            }

            val outBuf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
            outBuf.putLong(s0).putLong(s1).putLong(s2).putLong(s3)
            val combined = seed + outBuf.array() + "HCW_MEMHARD_V2".toByteArray(Charsets.UTF_8)
            return toHex(sha256Raw(combined))
        }
        return toHex(sha256Raw(seed))
    }

    fun getAsertDifficulty(nextHeight: Long, curTs: Long, prevBlock: Block, genesisTs: Long): Int {
        if (curTs > prevBlock.timestamp + EMERGENCY_DROP_SEC) return 1
        val timeDiff = curTs - genesisTs
        val idealTime = nextHeight * TARGET_SPACING_SEC
        val exponent = (idealTime - timeDiff).toDouble() / ASERT_HALF_LIFE_SEC
        val diff = (BASE_DIFFICULTY.toDouble() + (exponent * 0.25)).roundToInt()
        return min(8, max(1, diff))
    }

    fun getBlockReward(height: Long): Long {
        val halvings = (height / 210000L).toInt()
        return if (halvings >= 64) 0L else ((50L * CHAIN_PER_HCW) ushr halvings)
    }

    fun validPow(hash: String, diff: Int): Boolean {
        for (i in 0 until min(diff, hash.length)) {
            if (hash[i] != '0') return false
        }
        return true
    }

    fun fetchChain(serverIp: String): List<Block> {
        val now = System.currentTimeMillis()
        if (cachedChain.isNotEmpty() && now < nextAllowedFetchTime) {
            return cachedChain
        }

        return try {
            // 1. पहले हल्का /tip चेक करें (अगर सर्वर पर उपलब्ध है) ताकि पूरी चेन बार-बार डाउनलोड न हो
            if (cachedChain.isNotEmpty()) {
                val tipHeight = fetchTipHeight(serverIp)
                if (tipHeight != null && tipHeight == cachedChain.last().index) {
                    nextAllowedFetchTime = now + BASE_COOLDOWN_MS + Random.nextLong(MAX_JITTER_MS)
                    return cachedChain
                }
            }

            // 2. नया ब्लॉक आने पर ही पूरी चेन डाउनलोड करें (GZIP संपीड़न के साथ)
            val url = URL("http://$serverIp:9333/chain")
            val conn = url.openConnection() as HttpURLConnection
            conn.setRequestProperty("Accept-Encoding", "gzip")
            conn.connectTimeout = 5000
            conn.readTimeout = 8000

            val text = conn.inputStream.bufferedReader().readText()
            val parsed = parseChain(text)
            if (parsed.isNotEmpty()) {
                cachedChain = parsed
            }
            nextAllowedFetchTime = now + BASE_COOLDOWN_MS + Random.nextLong(MAX_JITTER_MS)
            cachedChain
        } catch (e: Exception) {
            // सर्वर व्यस्त होने पर 60 सेकंड का ऑटो-बैकऑफ़
            nextAllowedFetchTime = now + 60000L + Random.nextLong(MAX_JITTER_MS)
            cachedChain
        }
    }

    private fun fetchTipHeight(serverIp: String): Long? {
        return try {
            val url = URL("http://$serverIp:9333/tip")
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().readText().trim().toLongOrNull()
        } catch (e: Exception) {
            null
        }
    }

    fun submitBlock(serverIp: String, block: Block): Boolean {
        return try {
            val url = URL("http://$serverIp:9333/submit")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 5000
            conn.outputStream.use { it.write(block.serialize().toByteArray(Charsets.UTF_8)) }
            val ok = conn.responseCode == 200
            if (ok) nextAllowedFetchTime = 0L
            ok
        } catch (e: Exception) {
            false
        }
    }

    fun parseChain(raw: String): List<Block> {
        val chain = mutableListOf<Block>()
        var curBlock: Block? = null
        var curTxs = mutableListOf<Tx>()

        for (line in raw.lines()) {
            if (line.isBlank()) continue
            val p = line.split("|")
            if (p[0] == "BLOCK" && p.size >= 7) {
curBlock?.let { chain.add(it.copy(txs = curTxs.toList())) }
curTxs = mutableListOf()
curBlock = Block(
index = p[1].toLong(),
timestamp = p[2].toLong(),
difficulty = p[3].toInt(),
nonce = p[4].toLong(),
prevHash = p[5],
hash = p[6],
txs = emptyList()
)
} else if (p[0] == "TX" && p.size >= 8) {
curTxs.add(Tx(p[1], p[2], p[3], p[4], p[5].toLong(), p[6], p[7]))
}
}
curBlock?.let { chain.add(it.copy(txs = curTxs.toList())) }
return chain
}
fun calculateBalance(chain: List, address: String): Long {
val ledger = mutableMapOf<String, Long>()
for (b in chain) {
for (t in b.txs) {
if (t.asset != "HCW") continue
when (t.type) {
"COINBASE" -> ledger[t.receiver] = (ledger[t.receiver] ?: 0L) + t.amount
"TRANSFER" -> {
ledger[t.sender] = (ledger[t.sender] ?: 0L) - (t.amount + TRANSFER_FEE)
ledger[t.receiver] = (ledger[t.receiver] ?: 0L) + t.amount
}
}
}
}
return ledger[address] ?: 0L
}
}
EOF
echo "HCW_ENGINE_10_LAKH_READY!"
