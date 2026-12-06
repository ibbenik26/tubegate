package com.tubegate.family

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer

class TubeGateVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    @Volatile private var running = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        if (running) return START_STICKY

        vpnInterface = Builder()
            .setSession("TubeGate Shield")
            .addAddress("10.0.0.1", 32)
            .addDnsServer("10.0.0.2")
            .addRoute("10.0.0.2", 32)
            .setBlocking(true)
            .establish()

        running = true
        Thread({ runDnsLoop() }, "TubeGate-DNS").start()
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "tubegate_vpn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "TubeGate Family Shield",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("TubeGate Protection Active")
            .setContentText("Screen time & app schedule enforced")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()
        startForeground(101, notif)
    }

    private fun runDnsLoop() {
        val fd = vpnInterface?.fileDescriptor ?: return
        val input = FileInputStream(fd)
        val output = FileOutputStream(fd)
        val packet = ByteArray(32767)

        while (running) {
            val len = try { input.read(packet) } catch (_: Exception) { break }
            if (len <= 28) continue

            // IPv4 header length & UDP check (protocol == 17)
            val ipHeaderLen = (packet[0].toInt() and 0x0F) * 4
            val protocol = packet[9].toInt() and 0xFF
            if (protocol != 17 || len <= ipHeaderLen + 8) continue

            val dnsOffset = ipHeaderLen + 8
            val dnsLen = len - dnsOffset
            val dnsQuery = packet.copyOfRange(dnsOffset, dnsOffset + dnsLen)
            val domain = parseQName(dnsQuery).lowercase()

            val dnsResponse = if (isDomainLocked(domain)) {
                buildNxDomainResponse(dnsQuery)
            } else {
                forwardToUpstreamDns(dnsQuery)
            }

            if (dnsResponse != null) {
                val replyPacket = buildIpv4UdpReply(packet, ipHeaderLen, dnsResponse)
                synchronized(output) {
                    output.write(replyPacket)
                }
            }
        }
    }

    private fun isDomainLocked(domain: String): Boolean {
        if (domain.isEmpty()) return false
        for (platformKey in GateStateStore.lockedPlatforms) {
            val domains = GateStateStore.PLATFORM_DOMAINS[platformKey] ?: continue
            if (domains.any { domain == it || domain.endsWith(".$it") }) {
                return true
            }
        }
        return false
    }

    private fun parseQName(dns: ByteArray): String {
        if (dns.size < 13) return ""
        val sb = StringBuilder()
        var idx = 12
        while (idx < dns.size) {
            val labelLen = dns[idx].toInt() and 0xFF
            if (labelLen == 0) break
            if (idx + 1 + labelLen > dns.size) break
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(dns, idx + 1, labelLen, Charsets.UTF_8))
            idx += 1 + labelLen
        }
        return sb.toString()
    }

    private fun buildNxDomainResponse(query: ByteArray): ByteArray {
        val resp = query.copyOf()
        if (resp.size >= 4) {
            resp[2] = (resp[2].toInt() or 0x80).toByte() // QR = 1 (Response)
            resp[3] = ((resp[3].toInt() and 0xF0) or 0x03).toByte() // RCODE = 3 (NXDOMAIN)
        }
        return resp
    }

    private fun forwardToUpstreamDns(query: ByteArray): ByteArray? {
        return try {
            DatagramSocket().use { socket ->
                protect(socket) // Bypass VPN tunnel for upstream DNS lookup
                socket.soTimeout = 2500
                val upstream = InetAddress.getByName("1.1.1.1")
                socket.send(DatagramPacket(query, query.size, upstream, 53))
                val buf = ByteArray(2048)
                val reply = DatagramPacket(buf, buf.size)
                socket.receive(reply)
                buf.copyOf(reply.length)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildIpv4UdpReply(req: ByteArray, ipLen: Int, dnsPayload: ByteArray): ByteArray {
        val udpLen = 8 + dnsPayload.size
        val totalLen = ipLen + udpLen
        val out = ByteArray(totalLen)

        // Copy IP header, swap src/dst IPs, set new length & zero checksum
        System.arraycopy(req, 0, out, 0, ipLen)
        out[2] = (totalLen shr 8).toByte()
        out[3] = totalLen.toByte()
        out[10] = 0
        out[11] = 0
        System.arraycopy(req, 16, out, 12, 4) // dst -> src
        System.arraycopy(req, 12, out, 16, 4) // src -> dst

        val ipChecksum = computeChecksum(out, 0, ipLen)
        out[10] = (ipChecksum shr 8).toByte()
        out[11] = ipChecksum.toByte()

        // Swap UDP ports & set length
        out[ipLen] = req[ipLen + 2]
        out[ipLen + 1] = req[ipLen + 3]
        out[ipLen + 2] = req[ipLen]
        out[ipLen + 3] = req[ipLen + 1]
        out[ipLen + 4] = (udpLen shr 8).toByte()
        out[ipLen + 5] = udpLen.toByte()
        out[ipLen + 6] = 0
        out[ipLen + 7] = 0

        System.arraycopy(dnsPayload, 0, out, ipLen + 8, dnsPayload.size)
        return out
    }

    private fun computeChecksum(buf: ByteArray, offset: Int, len: Int): Int {
        var sum = 0
        var i = offset
        while (i < offset + len) {
            val word = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        while ((sum shr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum shr 16)
        }
        return sum.inv() and 0xFFFF
    }

    override fun onDestroy() {
        running = false
        vpnInterface?.close()
        super.onDestroy()
    }
}