package com.safedeepseek.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safedeepseek.app.runtime.HarnessRuntimeService
import com.safedeepseek.app.runtime.LinuxBootstrap
import com.safedeepseek.app.runtime.ProotPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TerminalScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val runtimeStatus by HarnessRuntimeService.status.collectAsState()

    var command by remember { mutableStateOf("") }
    val terminalLines = remember { mutableStateListOf<String>() }
    var isExecuting by remember { mutableStateOf(false) }

    fun executeShell(cmd: String) {
        if (cmd.isBlank() || isExecuting) return
        terminalLines.add("$ $cmd")
        isExecuting = true
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    if (ProotPaths.prootBinary(context) == null) {
                        terminalLines.add("[error] libproot.so not bundled in nativeLibraryDir")
                    } else if (!ProotPaths.isRootfsInstalled(context)) {
                        terminalLines.add("[error] Linux rootfs not installed yet")
                    } else {
                        val exit = LinuxBootstrap.runInProot(context, cmd) { line ->
                            terminalLines.add(line)
                        }
                        terminalLines.add("[exit $exit]")
                    }
                } catch (e: Exception) {
                    terminalLines.add("[error] ${e.message}")
                }
            }
            isExecuting = false
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Quick commands
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistChip(onClick = { executeShell("cat .env.harness") }, label = { Text(".env.harness") })
            AssistChip(onClick = { executeShell("ls -la") }, label = { Text("ls -la") })
            AssistChip(onClick = { executeShell("node -v && which dsh") }, label = { Text("check dsh") })
        }

        // Output console
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF101318))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(runtimeStatus.logs) { line ->
                Text(
                    text = line,
                    color = Color(0xFF9FB0C3),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
            }
            items(terminalLines) { line ->
                Text(
                    text = line,
                    color = Color(0xFFE6EDF3),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
            }
        }

        // Command input
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                placeholder = { Text("PRoot Linux command...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    val toRun = command
                    command = ""
                    executeShell(toRun)
                },
                enabled = !isExecuting && command.isNotBlank()
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Run")
            }
        }
    }
}
