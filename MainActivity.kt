cat << 'EOF' > ~/hcw-android-app/app/src/main/java/com/hcw/mobile/MainActivity.kt
package com.hcw.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kp = HcwEngine.loadOrCreateWallet(this)
        val pubHex = HcwEngine.getPubKeyHex(kp)
        val myAddress = HcwEngine.getAddress(pubHex)

        setContent {
            MaterialTheme {
                HcwMinerScreen(kp, pubHex, myAddress)
            }
        }
    }
}

@Composable
fun HcwMinerScreen(kp: java.security.KeyPair, pubHex: String, myAddress: String) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var serverIp by remember { mutableStateOf("127.0.0.1") }
    var balanceHcw by remember { mutableStateOf(0.0) }
    var chainHeight by remember { mutableStateOf(0L) }
    var isMining by remember { mutableStateOf(false) }
    var statusLog by remember { mutableStateOf("Ready. Enter Server IP & Sync.") }
    var toAddress by remember { mutableStateOf("") }
    var sendAmount by remember { mutableStateOf("") }
    var miningJob by remember { mutableStateOf<Job?>(null) }

    fun syncChain() {
        scope.launch(Dispatchers.IO) {
            try {
                val chain = HcwEngine.fetchChain(serverIp.trim())
                val bal = HcwEngine.calculateBalance(chain, myAddress)
                withContext(Dispatchers.Main) {
                    chainHeight = if (chain.isEmpty()) 0L else chain.last().index
                    balanceHcw = bal.toDouble() / HcwEngine.CHAIN_PER_HCW
                    statusLog = "Synced! Height: #$chainHeight"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    statusLog = "Sync Error: ${e.message}"
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Honest Chain World (HCW)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Wallet Address:", fontWeight = FontWeight.Bold)
                Text(myAddress, style = MaterialTheme.typography.bodySmall)
                Button(onClick = {
                    clipboard.setText(AnnotatedString(myAddress))
                    statusLog = "Address Copied!"
                }) { Text("Copy Address") }

                HorizontalDivider()
                Text("Balance: %.8f HCW".format(balanceHcw), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Value (@ ₹40): ₹%.2f".format(balanceHcw * 40.0))
                Text("Blockchain Height: #$chainHeight")
            }
        }

        OutlinedTextField(
            value = serverIp,
            onValueChange = { serverIp = it },
            label = { Text("Seed Server IP (e.g. 143.110.xxx.xxx)") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { syncChain() }, modifier = Modifier.weight(1f)) {
                Text("Sync Node")
            }
            Button(
                onClick = {
                    if (isMining) {
                        isMining = false
                        miningJob?.cancel()
                        statusLog = "Mining Stopped."
                    } else {
                        isMining = true
                        miningJob = scope.launch(Dispatchers.Default) {
                            while (isActive && isMining) {
                                try {
                                    val chain = HcwEngine.fetchChain(serverIp.trim())
                                    if (chain.isEmpty()) continue
                                    val prev = chain.last()
                                    val genesisTs = chain.first().timestamp
                                    val nextIdx = prev.index + 1
                                    val nowTs = System.currentTimeMillis() / 1000L
                                    val diff = HcwEngine.getAsertDifficulty(nextIdx, nowTs, prev, genesisTs)
                                    val reward = HcwEngine.getBlockReward(nextIdx)

                                    val coinbase = Tx("COINBASE", "HCW", "BLOCK_REWARD", myAddress, reward, "COINBASE", "COINBASE_SIG")
                                    val candidate = Block(nextIdx, nowTs, diff, 0L, prev.hash, "", listOf(coinbase))

                                    withContext(Dispatchers.Main) {
                                        statusLog = "Mining Block #$nextIdx (Diff: $diff)..."
                                    }

                                    while (isActive && isMining) {
                                        val h = HcwEngine.hcwHash(candidate.headerStr(), candidate.timestamp)
                                        if (HcwEngine.validPow(h, diff)) {
                                            candidate.hash = h
                                            val ok = HcwEngine.submitBlock(serverIp.trim(), candidate)
                                            withContext(Dispatchers.Main) {
                                                statusLog = if (ok) "Block #$nextIdx Mined & Accepted!" else "Block Rejected (Chain updated)"
                                            }
                                            syncChain()
                                            break
                                        }
                                        candidate.nonce++
                                    }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) { statusLog = "Miner Error: ${e.message}" }
                                    delay(3000)
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isMining) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            ) {
                Text(if (isMining) "Stop Mining" else "Start Mining")
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Send HCW", fontWeight = FontWeight.Bold)
                OutlinedTextField(value = toAddress, onValueChange = { toAddress = it }, label = { Text("Receiver Address (hc1...)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = sendAmount, onValueChange = { sendAmount = it }, label = { Text("Amount (HCW)") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    scope.launch(Dispatchers.IO) {
                        try {
                            val amtChain = (sendAmount.toDouble() * HcwEngine.CHAIN_PER_HCW).toLong()
                            val chain = HcwEngine.fetchChain(serverIp.trim())
                            val prev = chain.last()
                            val nextIdx = prev.index + 1
                            val nowTs = System.currentTimeMillis() / 1000L
                            val diff = HcwEngine.getAsertDifficulty(nextIdx, nowTs, prev, chain.first().timestamp)

                            val payload = "TRANSFER:HCW:$myAddress:${toAddress.trim()}:$amtChain"
                            val sig = HcwEngine.signMessage(kp.private, payload)
                            val tx = Tx("TRANSFER", "HCW", myAddress, toAddress.trim(), amtChain, pubHex, sig)
                            val cb = Tx("COINBASE", "HCW", "BLOCK_REWARD", myAddress, HcwEngine.getBlockReward(nextIdx) + HcwEngine.TRANSFER_FEE, "COINBASE", "COINBASE_SIG")

                            val block = Block(nextIdx, nowTs, diff, 0L, prev.hash, "", listOf(tx, cb))
                            while (true) {
                                val h = HcwEngine.hcwHash(block.headerStr(), block.timestamp)
                                if (HcwEngine.validPow(h, diff)) {
                                    block.hash = h
                                    break
                                }
                                block.nonce++
                            }
                            val ok = HcwEngine.submitBlock(serverIp.trim(), block)
                            withContext(Dispatchers.Main) {
                                statusLog = if (ok) "Sent $sendAmount HCW!" else "Transfer Failed"
                            }
                            syncChain()
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) { statusLog = "Send Error: ${e.message}" }
                        }
                    }
                }) { Text("Send HCW") }
            }
        }

Text("Status: $statusLog", style = MaterialTheme.typography.bodyMedium)
}
}
EOF
echo "MAIN_ACTIVITY_OK!"
