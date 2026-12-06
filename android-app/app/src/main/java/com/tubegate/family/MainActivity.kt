package com.tubegate.family

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.getCustomerInfoWith
import com.revenuecat.purchases.ui.revenuecatui.PaywallDialog
import com.revenuecat.purchases.ui.revenuecatui.PaywallDialogOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF020617)) {
                    TubeGateRootScreen()
                }
            }
        }
    }
}

@Composable
fun TubeGateRootScreen() {
    val context = LocalContext.current
    var role by remember { mutableStateOf(GateStateStore.getRole(context)) }

    when (role) {
        "kid" -> KidDashboardScreen(onExitKidMode = {
            GateStateStore.clearRole(context)
            role = null
        })
        "parent" -> ParentDashboardScreen(onLogout = { role = null })
        else -> RoleOnboardingScreen(
            onParentSelected = { role = "parent" },
            onKidPaired = { role = "kid" }
        )
    }
}

@Composable
fun RoleOnboardingScreen(onParentSelected: () -> Unit, onKidPaired: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pairingCode by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("TubeGate Family", fontSize = 30.sp, fontWeight = FontWeight.Black, color = Color.White)
        Spacer(Modifier.height(8.dp))
        Text("Choose who is using this device", color = Color(0xFF94A3B8))
        Spacer(Modifier.height(32.dp))

        Button(
            onClick = onParentSelected,
            modifier = Modifier.fillMaxWidth().height(54.dp)
        ) {
            Text("I'm a Parent (Manage Family)", fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(28.dp))
        HorizontalDivider(color = Color(0xFF1E293B))
        Spacer(Modifier.height(24.dp))

        Text("Pair a Child's Device", color = Color.White, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = pairingCode,
            onValueChange = { if (it.length <= 6) pairingCode = it },
            label = { Text("6-Digit Family Code") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (pairingCode.length != 6) return@Button
                loading = true
                scope.launch(Dispatchers.IO) {
                    try {
                        val res = URL("${GateStateStore.API_BASE}?pairingCode=$pairingCode").readText()
                        val json = JSONObject(res)
                        val childId = json.getJSONObject("child").getString("id")
                        GateStateStore.saveKidPairing(context, childId, "1234")
                        withContext(Dispatchers.Main) {
                            loading = false
                            onKidPaired()
                        }
                    } catch (_: Exception) {
                        withContext(Dispatchers.Main) {
                            loading = false
                            Toast.makeText(context, "Invalid 6-digit code", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            enabled = !loading && pairingCode.length == 6,
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Text(if (loading) "Pairing..." else "Activate Kid Mode")
        }
    }
}

@Composable
fun ParentDashboardScreen(onLogout: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var familyId by remember { mutableStateOf<String?>(null) }
    var children by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var newChildName by remember { mutableStateOf("") }
    var isPro by remember { mutableStateOf(false) }
    var showPaywall by remember { mutableStateOf(false) }

    // Check RevenueCat Pro Family entitlement
    LaunchedEffect(Unit) {
        Purchases.sharedInstance.getCustomerInfoWith { info ->
            isPro = info.entitlements["pro_family"]?.isActive == true
        }
    }

    fun refreshFamily() {
        if (email.isBlank()) return
        scope.launch(Dispatchers.IO) {
            try {
                val res = URL("${GateStateStore.API_BASE}?email=${email.trim()}").readText()
                val json = JSONObject(res)
                val fId = json.getJSONObject("family").getString("id")
                val arr = json.getJSONArray("children")
                val list = (0 until arr.length()).map { arr.getJSONObject(it) }
                withContext(Dispatchers.Main) {
                    familyId = fId
                    children = list
                }
            } catch (_: Exception) {}
        }
    }

    if (showPaywall) {
        PaywallDialog(
            PaywallDialogOptions.Builder()
                .setDismissRequest {
                    showPaywall = false
                    Purchases.sharedInstance.getCustomerInfoWith { info ->
                        isPro = info.entitlements["pro_family"]?.isActive == true
                    }
                }
                .build()
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Parent Control", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Row {
                if (!isPro) {
                    TextButton(onClick = { showPaywall = true }) {
                        Text("Upgrade Pro", color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(onClick = onLogout) { Text("Switch Role") }
            }
        }

        if (familyId == null) {
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Parent Email") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { refreshFamily() }, modifier = Modifier.fillMaxWidth()) {
                Text("Load Family Profiles")
            }
        } else {
            // Create New Child Profile (Pro required after 1st child)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newChildName,
                    onValueChange = { newChildName = it },
                    label = { Text("New Child Name") },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (newChildName.isBlank()) return@Button
                    if (!isPro && children.isNotEmpty()) {
                        showPaywall = true
                        return@Button
                    }
                    scope.launch(Dispatchers.IO) {
                        val payload = JSONObject().apply {
                            put("action", "create_child")
                            put("familyId", familyId)
                            put("name", newChildName.trim())
                        }
                        GateStateStore.postAction(payload)
                        withContext(Dispatchers.Main) { newChildName = "" }
                        refreshFamily()
                    }
                }) {
                    Text("+ Add")
                }
            }

            Spacer(Modifier.height(16.dp))

            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(children) { child ->
                    val childId = child.getString("id")
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A))) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${child.optString("avatar", "🦁")} ${child.getString("name")}",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    "Code: ${child.getString("pairing_code")}",
                                    color = Color(0xFF38BDF8),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Coins: ${child.getInt("coins")}  •  Mode: ${child.getString("global_override")}",
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(12.dp))

                            // Instant Parent Overrides (Zero chores/coins needed)
                            Text("Instant Allow (No Chores Needed):", color = Color(0xFFCBD5E1), fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        GateStateStore.postAction(JSONObject().apply {
                                            put("action", "parent_grant_time")
                                            put("childId", childId)
                                            put("platformKey", "all")
                                            put("minutes", 30)
                                        })
                                        refreshFamily()
                                    }
                                }) { Text("+30m All Apps") }

                                OutlinedButton(onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        GateStateStore.postAction(JSONObject().apply {
                                            put("action", "parent_set_override")
                                            put("childId", childId)
                                            put("override", "free_allow_all")
                                        })
                                        refreshFamily()
                                    }
                                }) { Text("Free Mode") }

                                OutlinedButton(onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        GateStateStore.postAction(JSONObject().apply {
                                            put("action", "parent_set_override")
                                            put("childId", childId)
                                            put("override", "lock_all")
                                        })
                                        refreshFamily()
                                    }
                                }) { Text("Lock Now") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun KidDashboardScreen(onExitKidMode: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var childName by remember { mutableStateOf("Kid") }
    var coins by remember { mutableIntStateOf(0) }
    var lockedList by remember { mutableStateOf(GateStateStore.lockedPlatforms) }
    var pinInput by remember { mutableStateOf("") }
    var showPinDialog by remember { mutableStateOf(false) }

    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            context.startForegroundService(Intent(context, TubeGateVpnService::class.java))
        }
    }

    // Start local DNS VPN + poll live status every 3 seconds
    LaunchedEffect(Unit) {
        val prepIntent = VpnService.prepare(context)
        if (prepIntent != null) {
            vpnLauncher.launch(prepIntent)
        } else {
            context.startForegroundService(Intent(context, TubeGateVpnService::class.java))
        }

        while (true) {
            withContext(Dispatchers.IO) { GateStateStore.syncChildFromServer(context) }
            childName = GateStateStore.childName
            coins = GateStateStore.childCoins
            lockedList = GateStateStore.lockedPlatforms
            delay(3000)
        }
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Enter Parent PIN") },
            text = {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    label = { Text("Parent PIN") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (pinInput == GateStateStore.getParentPin(context)) {
                        showPinDialog = false
                        onExitKidMode()
                    } else {
                        Toast.makeText(context, "Wrong PIN", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Unlock") }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Hi, $childName!", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
            TextButton(onClick = { showPinDialog = true }) { Text("Parent Exit") }
        }

        Spacer(Modifier.height(12.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))) {
            Column(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
                Text("Available Balance: $coins Coins", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFBBF24))
                Spacer(Modifier.height(8.dp))
                Text(
                    "Locked Apps: ${if (lockedList.isEmpty()) "None (All Unlocked!)" else lockedList.joinToString(", ")}",
                    color = Color(0xFF94A3B8)
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Quick Unlock Buttons for YouTube, TikTok, Facebook, Instagram
        listOf("youtube" to "YouTube", "tiktok" to "TikTok", "facebook" to "Facebook", "instagram" to "Instagram").forEach { (key, label) ->
            val isLocked = key in lockedList
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("$label — ${if (isLocked) "LOCKED" else "UNLOCKED"}", color = Color.White, fontWeight = FontWeight.SemiBold)
                Button(
                    enabled = isLocked && coins >= 50,
                    onClick = {
                        val childId = GateStateStore.getChildId(context) ?: return@Button
                        scope.launch(Dispatchers.IO) {
                            GateStateStore.postAction(JSONObject().apply {
                                put("action", "kid_buy_minutes")
                                put("childId", childId)
                                put("platformKey", key)
                                put("minutes", 5)
                            })
                            GateStateStore.syncChildFromServer(context)
                        }
                    }
                ) {
                    Text(if (isLocked) "Unlock 5m (50c)" else "Active")
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        OutlinedButton(
            onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("1. Enable App Blocker Service")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                val adminComp = ComponentName(context, AdminReceiver::class.java)
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                    putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComp)
                }
                context.startActivity(intent)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("2. Enable Anti-Uninstall Guard")
        }
    }
}