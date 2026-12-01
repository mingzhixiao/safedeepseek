package com.safedeepseek.app.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.safedeepseek.app.gateway.EnvHarnessManager
import com.safedeepseek.app.runtime.EnginePhase
import com.safedeepseek.app.runtime.HarnessRuntimeService
import com.safedeepseek.app.runtime.ProotPaths

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HarnessScreen() {
    val context = LocalContext.current
    val runtimeStatus by HarnessRuntimeService.status.collectAsState()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var copiedPrompt by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        HarnessRuntimeService.refreshInitialState(context)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Control Bar
        Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DeepSeek Harness (${runtimeStatus.phase.name})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = runtimeStatus.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (runtimeStatus.phase == EnginePhase.RUNNING) {
                        IconButton(onClick = { webViewRef?.reload() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reload")
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (runtimeStatus.phase) {
                        EnginePhase.NOT_INSTALLED, EnginePhase.ERROR -> {
                            Button(onClick = { HarnessRuntimeService.installLinux(context) }) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Bootstrap Linux")
                            }
                        }
                        EnginePhase.INSTALLING -> {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                        EnginePhase.STOPPED -> {
                            Button(onClick = { HarnessRuntimeService.startHarness(context) }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Start Harness")
                            }
                        }
                        EnginePhase.RUNNING -> {
                            Button(
                                onClick = { HarnessRuntimeService.stopHarness(context) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Stop")
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(
                                ClipData.newPlainText("2FA Rules", EnvHarnessManager.SANDBOX_SYSTEM_PROMPT)
                            )
                            copiedPrompt = true
                        }
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (copiedPrompt) "Copied Prompt" else "Copy 2FA Prompt")
                    }
                }
            }
        }

        // WebView for dsh web
        if (runtimeStatus.phase == EnginePhase.RUNNING) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        loadUrl(ProotPaths.HARNESS_URL)
                        webViewRef = this
                    }
                }
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Start the PRoot Linux + DeepSeek Harness runtime above to open the local Web UI (${ProotPaths.HARNESS_URL}).\n\n" +
                        "The 2FA Gateway injects `.env.harness` and `HARNESS_2FA_RULES.md` directly into `/root/workspace`.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
