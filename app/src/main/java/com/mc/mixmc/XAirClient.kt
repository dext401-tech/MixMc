package com.mc.mixmc

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Comunicacion OSC por UDP con la XR18 (puerto 10024).
 * Solo manda parametros de mezcla: nunca comandos de red ni de firmware.
 */
class XAirClient(private val onMsg: (OscMessage, InetAddress) -> Unit) {
    companion object { const val PORT = 10024 }

    @Volatile var host: InetAddress? = null
    @Volatile var lastRx = 0L
    @Volatile var wantRta = false
    @Volatile var wantGr = false

    private var socket: DatagramSocket? = null
    @Volatile private var running = false
    private val sender = Executors.newSingleThreadExecutor()
    private val sched = Executors.newSingleThreadScheduledExecutor()

    val connected: Boolean get() = host != null && System.currentTimeMillis() - lastRx < 3000

    fun start() {
        if (running) return
        running = true
        val s = DatagramSocket()
        s.broadcast = true
        socket = s
        Thread({ rxLoop() }, "osc-rx").start()
        sched.scheduleAtFixedRate({
            try { keepAlive() } catch (_: Exception) { }
        }, 300, 4000, TimeUnit.MILLISECONDS)
    }

    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) { }
        sched.shutdownNow()
        sender.shutdownNow()
    }

    private fun rxLoop() {
        val buf = ByteArray(16384)
        val p = DatagramPacket(buf, buf.size)
        while (running) {
            try {
                p.length = buf.size
                socket?.receive(p) ?: break
                val m = Osc.decode(buf, p.length)
                if (m != null) {
                    lastRx = System.currentTimeMillis()
                    onMsg(m, p.address)
                }
            } catch (e: Exception) {
                if (!running) break
                try { Thread.sleep(50) } catch (_: Exception) { }
            }
        }
    }

    private fun raw(data: ByteArray, to: InetAddress) {
        try {
            sender.execute {
                try { socket?.send(DatagramPacket(data, data.size, to, PORT)) } catch (_: Exception) { }
            }
        } catch (_: Exception) { }
    }

    fun send(addr: String, vararg args: Any) {
        val h = host ?: return
        raw(Osc.encode(addr, *args), h)
    }

    fun discover(extraBroadcast: InetAddress?) {
        val d = Osc.encode("/xinfo")
        try { raw(d, InetAddress.getByName("255.255.255.255")) } catch (_: Exception) { }
        if (extraBroadcast != null) raw(d, extraBroadcast)
    }

    /** Pide muchos parametros sin saturar la red. */
    fun queryBatch(addrs: List<String>) {
        val h = host ?: return
        try {
            sender.execute {
                for (a in addrs) {
                    if (!running) break
                    try {
                        val d = Osc.encode(a)
                        socket?.send(DatagramPacket(d, d.size, h, PORT))
                        Thread.sleep(3)
                    } catch (_: Exception) { }
                }
            }
        } catch (_: Exception) { }
    }

    /** Manda muchos valores (restaurar respaldo). */
    fun sendBatch(items: List<Pair<String, Any>>) {
        val h = host ?: return
        try {
            sender.execute {
                for ((a, v) in items) {
                    if (!running) break
                    try {
                        val d = Osc.encode(a, v)
                        socket?.send(DatagramPacket(d, d.size, h, PORT))
                        Thread.sleep(4)
                    } catch (_: Exception) { }
                }
            }
        } catch (_: Exception) { }
    }

    private fun keepAlive() {
        if (host == null) return
        send("/xremote")
        send("/meters", "/meters/1")
        if (wantRta) send("/meters", "/meters/4")
        if (wantGr) send("/meters", "/meters/5")
    }

    fun requestRtaNow() {
        send("/meters", "/meters/4")
    }

    fun refreshNow() {
        send("/xremote")
        send("/meters", "/meters/1")
        if (wantRta) send("/meters", "/meters/4")
    }
}
