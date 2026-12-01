package com.safedeepseek.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.safedeepseek.app.gateway.*

@Composable
fun GatewayScreen() {
    val context = LocalContext.current
    val store = remember { SecureTargetStore(context) }
    val status by Gateway2faService.status.collectAsState()

    var targets by remember { mutableStateOf(store.loadTargets()) }
    var sshHost by remember { mutableStateOf(targets.ssh.host) }
    var sshPort by remember { mutableStateOf(targets.ssh.port.toString()) }
    var dbHost by remember { mutableStateOf(targets.db.host) }
    var dbPort by remember { mutableStateOf(targets.db.port.toString()) }
    var redisHost by remember { mutableStateOf(targets.redis.host) }
    var redisPort by remember { mutableStateOf(targets.redis.port.toString()) }
    var savedBanner by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Status Card
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (status.isRunning) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Security, contentDescription = null)
                    Text(
                        text = if (status.isRunning) "2FA Gateway ONLINE" else "2FA Gateway OFFLINE",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (status.isRunning) {
                    Text(
                        text = "DYNAMIC_2FA_TOKEN: ${status.token}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "Self-destruct in: ${formatDuration(status.remainingSeconds)}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "Active streams: ${status.activeConnections} | .env.harness: ${if (status.envInjected) "Injected" else "Pending"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Text(
                        text = status.lastEvent,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Button(
                        onClick = {
                            val updated = GatewayTargets(
                                ssh = TargetEndpoint(sshHost, sshPort.toIntOrNull() ?: 22),
                                db = TargetEndpoint(dbHost, dbPort.toIntOrNull() ?: 3306),
                                redis = TargetEndpoint(redisHost, redisPort.toIntOrNull() ?: 6379)
                            )
                            store.saveTargets(updated)
                            targets = updated
                            Gateway2faService.startGateway(context)
                        }
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (status.isRunning) "Rotate 2FA" else "Start 2h Session")
                    }

                    if (status.isRunning) {
                        Button(
                            onClick = { Gateway2faService.stopGateway(context) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Panic Kill")
                        }
                    }
                }
            }
        }

        // Local Bridge Info
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "Local Loopback Bridges (Visible to AI)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "SSH   -> ${GatewayDefaults.LOCAL_GATEWAY_HOST}:${GatewayDefaults.LOCAL_SSH_PORT}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "MySQL -> ${GatewayDefaults.LOCAL_GATEWAY_HOST}:${GatewayDefaults.LOCAL_DB_PORT}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Redis -> ${GatewayDefaults.LOCAL_GATEWAY_HOST}:${GatewayDefaults.LOCAL_REDIS_PORT}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // Real Production Targets (Hidden from AI)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null)
                    Text(
                        "Production Targets (Keystore Isolated)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    "Stored in Android EncryptedSharedPreferences. Never exposed to PRoot or DeepSeek Harness.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                EndpointRow("VPS SSH", sshHost, { sshHost = it }, sshPort, { sshPort = it })
                EndpointRow("MySQL DB", dbHost, { dbHost = it }, dbPort, { dbPort = it })
                EndpointRow("Redis", redisHost, { redisHost = it }, redisPort, { redisPort = it })

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val updated = GatewayTargets(
                                ssh = TargetEndpoint(sshHost, sshPort.toIntOrNull() ?: 22),
                                db = TargetEndpoint(dbHost, dbPort.toIntOrNull() ?: 3306),
                                redis = TargetEndpoint(redisHost, redisPort.toIntOrNull() ?: 6379)
                            )
                            store.saveTargets(updated)
                            targets = updated
                            savedBanner = true
                        }
                    ) {
                        Text("Save Encrypted Targets")
                    }
                    if (savedBanner) {
                        Text(
                            "Saved",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EndpointRow(
    label: String,
    host: String,
    onHostChange: (String) -> Unit,
    port: String,
    onPortChange: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = host,
            onValueChange = onHostChange,
            label = { Text("$label Host/IP") },
            singleLine = true,
            modifier = Modifier.weight(0.68f)
        )
        OutlinedTextField(
            value = port,
            onValueChange = onPortChange,
            label = { Text("Port") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(0.32f)
        )
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hrs = totalSeconds / 3600
    val mins = (totalSeconds % 3600) / 60
    val secs = totalSeconds % 60
    return "%02d:%02d:%02d".format(hrs, mins, secs)
}
