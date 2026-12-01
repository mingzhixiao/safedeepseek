package com.safedeepseek.app.gateway

import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class GatewayEngineTest {

    @Test
    fun `forwards loopback traffic and enforces expiry circuit break`() {
        // Start a mock echo backend on an ephemeral loopback port
        val backend = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val backendPort = backend.localPort
        val backendThread = Thread {
            while (!backend.isClosed) {
                try {
                    val s = backend.accept()
                    Thread {
                        s.use { sock ->
                            val buf = ByteArray(1024)
                            val n = sock.getInputStream().read(buf)
                            if (n > 0) {
                                sock.getOutputStream().write(buf, 0, n)
                                sock.getOutputStream().flush()
                            }
                        }
                    }.start()
                } catch (_: Exception) {
                    break
                }
            }
        }
        backendThread.isDaemon = true
        backendThread.start()

        val fakeClock = AtomicLong(1_000_000L)
        val expiredLatch = CountDownLatch(1)

        val engine = GatewayEngine(
            durationMs = 5_000L,
            localSshPort = 0, // ephemeral port
            localDbPort = 0,
            localRedisPort = 0,
            clockMs = { fakeClock.get() },
            onExpiredOrStopped = { expiredLatch.countDown() }
        )

        try {
            val status = engine.start(
                GatewayTargets(
                    ssh = TargetEndpoint("127.0.0.1", backendPort)
                )
            )
            assertTrue(status.isRunning)
            assertTrue(status.token.matches(Regex("^\\d{6}$")))

            val localPort = engine.getBoundPorts().sshPort
            assertTrue(localPort > 0)

            // Verify TCP forwarding through 127.0.0.1
            Socket("127.0.0.1", localPort).use { client ->
                client.getOutputStream().write("ping-2fa".toByteArray())
                client.getOutputStream().flush()
                val reply = ByteArray(16)
                val read = client.getInputStream().read(reply)
                assertEquals("ping-2fa", String(reply, 0, read))
            }

            // Advance clock past 2FA expiration and verify physical circuit break
            fakeClock.addAndGet(6_000L)
            assertTrue(expiredLatch.await(3, TimeUnit.SECONDS))
            assertFalse(engine.isRunning())
        } finally {
            engine.stop("test cleanup")
            backend.close()
        }
    }
}
