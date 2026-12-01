package com.safedeepseek.app.gateway

data class TargetEndpoint(
    val host: String,
    val port: Int
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() && port in 1..65535
}

data class GatewayTargets(
    val ssh: TargetEndpoint = TargetEndpoint("", 22),
    val db: TargetEndpoint = TargetEndpoint("", 3306),
    val redis: TargetEndpoint = TargetEndpoint("", 6379)
)

object GatewayDefaults {
    const val LOCAL_GATEWAY_HOST = "127.0.0.1"
    const val LOCAL_SSH_PORT = 2222
    const val LOCAL_DB_PORT = 33060
    const val LOCAL_REDIS_PORT = 63790
    const val VALID_DURATION_SECONDS = 7200L // 2 hours self-destruct countdown
    const val VALID_DURATION_MS = VALID_DURATION_SECONDS * 1000L
}

data class GatewayStatus(
    val isRunning: Boolean = false,
    val token: String = "",
    val startedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    val remainingSeconds: Long = 0L,
    val activeConnections: Int = 0,
    val lastEvent: String = "Gateway offline",
    val envInjected: Boolean = false
)
