package com.safedeepseek.app.gateway

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JVM TCP mediation gateway equivalent to `gateway_2fa.py`.
 * - Binds strictly to 127.0.0.1
 * - Generates a 6-digit ephemeral 2FA token
 * - Enforces a hard self-destruct expiration (default 2 hours / 7200s)
 * - Physically closes all active socket streams on expiry or panic kill
 */
class GatewayEngine(
    private val durationMs: Long = GatewayDefaults.VALID_DURATION_MS,
    private val localSshPort: Int = GatewayDefaults.LOCAL_SSH_PORT,
    private val localDbPort: Int = GatewayDefaults.LOCAL_DB_PORT,
    private val localRedisPort: Int = GatewayDefaults.LOCAL_REDIS_PORT,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onStatusChanged: (GatewayStatus) -> Unit = {},
    private val onExpiredOrStopped: (reason: String) -> Unit = {}
) {
    private val random = SecureRandom()
    private val running = AtomicBoolean(false)
    private val serverSockets = ConcurrentHashMap.newKeySet<ServerSocket>()
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val activeCount = AtomicInteger(0)

    @Volatile
    private var executor: ExecutorService? = null

    @Volatile
    private var token: String = ""

    @Volatile
    private var startedAtMs: Long = 0L

    @Volatile
    private var expiresAtMs: Long = 0L

    @Volatile
    private var boundPorts = BoundPorts(0, 0, 0)

    data class BoundPorts(val sshPort: Int, val dbPort: Int, val redisPort: Int)

    fun isRunning(): Boolean = running.get() && !isExpired()

    fun isExpired(): Boolean {
        val exp = expiresAtMs
        return exp > 0L && clockMs() >= exp
    }

    fun getBoundPorts(): BoundPorts = boundPorts

    fun currentToken(): String = token

    fun start(targets: GatewayTargets): GatewayStatus {
        if (running.get()) {
            stop("Restarting gateway session")
        }

        token = generate6DigitToken()
        startedAtMs = clockMs()
        expiresAtMs = startedAtMs + durationMs
        running.set(true)

        val pool = Executors.newCachedThreadPool()
        executor = pool

        val loopback = InetAddress.getByName(GatewayDefaults.LOCAL_GATEWAY_HOST)
        val sshServer = bindIfConfigured(loopback, localSshPort, targets.ssh)
        val dbServer = bindIfConfigured(loopback, localDbPort, targets.db)
        val redisServer = bindIfConfigured(loopback, localRedisPort, targets.redis)

        boundPorts = BoundPorts(
            sshPort = sshServer?.localPort ?: localSshPort,
            dbPort = dbServer?.localPort ?: localDbPort,
            redisPort = redisServer?.localPort ?: localRedisPort
        )

        sshServer?.let { server ->
            pool.submit { acceptLoop(server, targets.ssh) }
        }
        dbServer?.let { server ->
            pool.submit { acceptLoop(server, targets.db) }
        }
        redisServer?.let { server ->
            pool.submit { acceptLoop(server, targets.redis) }
        }

        // Watchdog thread to enforce physical circuit break at exact expiry
        pool.submit { watchdogLoop() }

        val status = snapshot("2FA Gateway online (2h self-destruct armed)")
        onStatusChanged(status)
        return status
    }

    fun stop(reason: String = "Gateway stopped by user"): GatewayStatus {
        val wasRunning = running.getAndSet(false)
        serverSockets.forEach { runCatching { it.close() } }
        serverSockets.clear()

        // Physical circuit break: close every open client & remote socket
        activeSockets.forEach { runCatching { it.close() } }
        activeSockets.clear()
        activeCount.set(0)

        executor?.shutdownNow()
        executor = null

        token = ""
        expiresAtMs = 0L

        val status = GatewayStatus(
            isRunning = false,
            token = "",
            startedAtMs = startedAtMs,
            expiresAtMs = 0L,
            remainingSeconds = 0L,
            activeConnections = 0,
            lastEvent = reason,
            envInjected = false
        )
        if (wasRunning) {
            onExpiredOrStopped(reason)
            onStatusChanged(status)
        }
        return status
    }

    fun snapshot(event: String? = null): GatewayStatus {
        val now = clockMs()
        val remaining = if (running.get() && expiresAtMs > now) {
            (expiresAtMs - now) / 1000L
        } else {
            0L
        }
        return GatewayStatus(
            isRunning = isRunning(),
            token = if (isRunning()) token else "",
            startedAtMs = startedAtMs,
            expiresAtMs = expiresAtMs,
            remainingSeconds = remaining,
            activeConnections = activeCount.get(),
            lastEvent = event ?: if (isRunning()) "Active" else "Offline",
            envInjected = isRunning()
        )
    }

    private fun bindIfConfigured(
        loopback: InetAddress,
        localPort: Int,
        target: TargetEndpoint
    ): ServerSocket? {
        if (!target.isConfigured) return null
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.soTimeout = 1000
        ss.bind(InetSocketAddress(loopback, localPort), 16)
        serverSockets.add(ss)
        return ss
    }

    private fun acceptLoop(server: ServerSocket, target: TargetEndpoint) {
        while (running.get() && !isExpired() && !server.isClosed) {
            try {
                val client = server.accept()
                if (!running.get() || isExpired()) {
                    runCatching { client.close() }
                    break
                }
                executor?.submit { handleClient(client, target) }
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: Exception) {
                if (!running.get() || server.isClosed) break
            }
        }
    }

    private fun handleClient(client: Socket, target: TargetEndpoint) {
        if (!running.get() || isExpired()) {
            runCatching { client.close() }
            return
        }
        var remote: Socket? = null
        try {
            remote = Socket()
            remote.connect(InetSocketAddress(target.host, target.port), 5000)

            activeSockets.add(client)
            activeSockets.add(remote)
            activeCount.incrementAndGet()
            onStatusChanged(snapshot("Bridged connection opened"))

            val r = remote
            val t1 = executor?.submit { forward(client.getInputStream(), r.getOutputStream(), client, r) }
            forward(r.getInputStream(), client.getOutputStream(), r, client)
            runCatching { t1?.get() }
        } catch (_: Exception) {
            runCatching { client.close() }
            runCatching { remote?.close() }
        } finally {
            activeSockets.remove(client)
            remote?.let { activeSockets.remove(it) }
            runCatching { client.close() }
            runCatching { remote?.close() }
            val left = activeCount.decrementAndGet().coerceAtLeast(0)
            activeCount.set(left)
            if (running.get()) {
                onStatusChanged(snapshot("Bridged connection closed"))
            }
        }
    }

    private fun forward(
        src: InputStream,
        dst: OutputStream,
        srcSock: Socket,
        dstSock: Socket
    ) {
        val buf = ByteArray(4096)
        try {
            while (running.get() && !isExpired()) {
                val read = src.read(buf)
                if (read == -1) break
                dst.write(buf, 0, read)
                dst.flush()
            }
        } catch (_: Exception) {
            // Expected when socket closes or session expires
        } finally {
            runCatching { srcSock.close() }
            runCatching { dstSock.close() }
        }
    }

    private fun watchdogLoop() {
        while (running.get()) {
            if (isExpired()) {
                stop("2FA session expired (2-hour hard limit reached)")
                break
            }
            onStatusChanged(snapshot())
            try {
                Thread.sleep(1000L)
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    private fun generate6DigitToken(): String {
        val sb = StringBuilder(6)
        repeat(6) {
            sb.append(random.nextInt(10))
        }
        return sb.toString()
    }
}
