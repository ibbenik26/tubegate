package com.tubegate.family

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.revenuecat.purchases.ui.revenuecatui.PaywallDialog
import com.revenuecat.purchases.ui.revenuecatui.PaywallDialogOptions
import kotlinx.coroutines.launch

const val WEB_DASHBOARD_URL = "https://tubegate-livid.vercel.app"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    TubeGateRootScreen()
                }
            }
        }
    }
}

@Composable
fun TubeGateRootScreen() {
    val context = LocalContext.current
    val store = remember { GateStateStore(context) }
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(store.getDeviceMode()) } // "unset", "parent", "child"
    var pairingCode by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("") }
    var showPaywall by remember { mutableStateOf(false) }

    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        context.startForegroundService(Intent(context, TubeGateVpnService::class.java))
    }

    if (showPaywall) {
        PaywallDialog(
            PaywallDialogOptions.Builder()
                .setDismissRequest { showPaywall = false }
                .build()
        )
    }

    when (mode) {
        "parent" -> {
            ParentWebDashboardScreen(
                url = WEB_DASHBOARD_URL,
                onSwitchRole = {
                    store.setDeviceMode("unset")
                    mode = "unset"
                },
                onUpgradeClick = { showPaywall = true }
            )
        }

        "child" -> {
            ChildProtectionScreen(
                store = store,
                onActivateVpn = {
                    val prep = VpnService.prepare(context)
                    if (prep != null) vpnLauncher.launch(prep)
                    else context.startForegroundService(Intent(context, TubeGateVpnService::class.java))
                },
                onOpenAccessibility = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                onEnableDeviceAdmin = {
                    val comp = ComponentName(context, AdminReceiver::class.java)
                    val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
                        putExtra(
                            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Prevents children from uninstalling TubeGate without parent approval."
                        )
                    }
                    context.startActivity(intent)
                }
            )
        }

        else -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "TubeGate Family",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Choose how this device will be used",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(28.dp))

                Button(
                    onClick = {
                        store.setDeviceMode("parent")
                        mode = "parent"
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("I'm a Parent (Open Dashboard)")
                }

                Spacer(Modifier.height(24.dp))
                HorizontalDivider()
                Spacer(Modifier.height(24.dp))

                OutlinedTextField(
                    value = pairingCode,
                    onValueChange = { if (it.length <= 6) pairingCode = it.uppercase() },
                    label = { Text("Child 6-Digit Pairing Code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        scope.launch {
                            statusMsg = "Linking device..."
                            val ok = store.pairChildDevice(pairingCode.trim())
                            if (ok) {
                                store.setDeviceMode("child")
                                mode = "child"
                                val prep = VpnService.prepare(context)
                                if (prep != null) vpnLauncher.launch(prep)
                                else context.startForegroundService(Intent(context, TubeGateVpnService::class.java))
                            } else {
                                statusMsg = "Invalid code or network error. Check code in Parent Dashboard."
                            }
                        }
                    },
                    enabled = pairingCode.length == 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("Activate Child Protection")
                }

                if (statusMsg.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(statusMsg, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ParentWebDashboardScreen(
    url: String,
    onSwitchRole: () -> Unit,
    onUpgradeClick: () -> Unit
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("TubeGate Parent", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onUpgradeClick) { Text("Pro") }
                TextButton(onClick = onSwitchRole) { Text("Switch Device") }
            }
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean = false

                        override fun doUpdateVisitedHistory(
                            view: WebView?,
                            url: String?,
                            isReload: Boolean
                        ) {
                            canGoBack = view?.canGoBack() == true
                        }
                    }
                    loadUrl(url)
                    webViewRef = this
                }
            },
            onRelease = { view ->
                webViewRef = null
                view.destroy()
            }
        )
    }
}

@Composable
fun ChildProtectionScreen(
    store: GateStateStore,
    onActivateVpn: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onEnableDeviceAdmin: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var syncStatus by remember { mutableStateOf("Active — syncing every 30s") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Kid Mode Active",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(syncStatus, style = MaterialTheme.typography.bodyMedium)

        Button(onClick = onActivateVpn, modifier = Modifier.fillMaxWidth()) {
            Text("1. Start Local DNS Blocker (VPN)")
        }
        Button(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) {
            Text("2. Enable App Blocker (Accessibility)")
        }
        Button(onClick = onEnableDeviceAdmin, modifier = Modifier.fillMaxWidth()) {
            Text("3. Enable Anti-Uninstall Guard")
        }
        OutlinedButton(
            onClick = {
                scope.launch {
                    syncStatus = "Syncing rules..."
                    store.syncNow()
                    syncStatus = "Synced with tubegate-livid.vercel.app"
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Sync Rules Now")
        }
    }
}
