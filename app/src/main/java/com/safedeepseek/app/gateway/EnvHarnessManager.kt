package com.safedeepseek.app.gateway

import java.io.File

/**
 * Manages `.env.harness`, `.gitignore`, and the DeepSeek-Harness 2FA sandbox rules
 * inside the PRoot workspace directory.
 */
object EnvHarnessManager {

    const val ENV_FILENAME = ".env.harness"
    const val RULES_FILENAME = "HARNESS_2FA_RULES.md"

    fun writeEnvHarness(
        workspaceDir: File,
        token: String,
        sshPort: Int = GatewayDefaults.LOCAL_SSH_PORT,
        dbPort: Int = GatewayDefaults.LOCAL_DB_PORT,
        redisPort: Int = GatewayDefaults.LOCAL_REDIS_PORT
    ): File {
        if (!workspaceDir.exists()) {
            workspaceDir.mkdirs()
        }
        ensureGitIgnore(workspaceDir)

        val envFile = File(workspaceDir, ENV_FILENAME)
        val content = buildString {
            appendLine("# .env.harness")
            appendLine("HARNESS_LOCAL_GATEWAY=${GatewayDefaults.LOCAL_GATEWAY_HOST}")
            appendLine("HARNESS_SSH_PORT=$sshPort")
            appendLine("HARNESS_DB_PORT=$dbPort")
            appendLine("HARNESS_REDIS_PORT=$redisPort")
            appendLine()
            appendLine("# This dynamic token rotates every session and self-destructs in 2 hours")
            appendLine("DYNAMIC_2FA_TOKEN=$token")
        }
        envFile.writeText(content)
        return envFile
    }

    fun wipeEnvHarness(workspaceDir: File) {
        val envFile = File(workspaceDir, ENV_FILENAME)
        if (envFile.exists()) {
            // Overwrite with zeros/empty before deleting so no token residue remains
            runCatching {
                envFile.writeText("# EXPIRED - 2FA SESSION TERMINATED\n")
                envFile.delete()
            }
        }
    }

    fun ensureGitIgnore(workspaceDir: File) {
        val gitignore = File(workspaceDir, ".gitignore")
        val existing = if (gitignore.exists()) gitignore.readLines() else emptyList()
        if (existing.none { it.trim() == ENV_FILENAME }) {
            val updated = (existing + ENV_FILENAME).joinToString("\n") + "\n"
            gitignore.writeText(updated)
        }
    }

    fun writeSandboxPrompt(workspaceDir: File): File {
        if (!workspaceDir.exists()) {
            workspaceDir.mkdirs()
        }
        val file = File(workspaceDir, RULES_FILENAME)
        file.writeText(SANDBOX_SYSTEM_PROMPT)
        return file
    }

    val SANDBOX_SYSTEM_PROMPT: String = """
        # Role & Context
        You are an advanced automation assistant running inside the DeepSeek-Harness execution environment. You are tasked with assisting the user in managing, debugging, and executing commands on a remote VPS, MySQL Database, and Redis server.

        # Crucial Security Constraint: 2FA Gateway & Isolation
        To maintain absolute security and zero-trust credentials visibility, you DO NOT have access to the real production credentials, main passphrases, or production IPs of the public servers. Instead, a local 2FA-secured mediation gateway runs on the Android host outside this sandbox.
        - You will interact ONLY with local localhost (127.0.0.1) bridged ports.
        - You must authenticate your session requests using the 2-Hour Ephemeral 2FA Token provided in `.env.harness`.
        - All connections will hard-expire and auto-destruct exactly 2 hours from the session initiation.

        ## DeepSeek-Harness Execution Rules
        1. **Host Redirection**: Always parse and route all connections (SSH/MySQL/Redis) to `HARNESS_LOCAL_GATEWAY` (`127.0.0.1`) on their respective custom ports (`2222`, `33060`, `63790`). Never attempt to resolve or scan public external addresses.
        2. **Token Assertion**: Append the `DYNAMIC_2FA_TOKEN` value to your session metadata or temporary authentication payloads where requested. Do not attempt to guess or brute-force any underlying permanent system passwords.
        3. **Volatile Memory**: Never store the `DYNAMIC_2FA_TOKEN` or any connection configuration into persistent configs or shared repositories. All connection endpoints must remain runtime-bound.
        4. **Graceful Disconnection**: Be aware that exactly 2 hours after the gateway was spun up, all local ports will trigger a physical circuit break. If you encounter unexpected connection drops after this timeframe, report to the user that the 2FA token has expired and a new validation session needs to be provisioned.

        # Initial Request
        Please read the `.env.harness` file now. Once initialized, state that you are ready to operate within the 2-Hour 2FA safety sandbox, and await the user's specific operational commands.
    """.trimIndent() + "\n"
}
