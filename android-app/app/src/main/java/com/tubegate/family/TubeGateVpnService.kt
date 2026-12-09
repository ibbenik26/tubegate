package com.tubegate.family

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class TubeGateVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    @Volatile private var running = false
    private lateinit var store: GateStateStore

    override fun onCreate() {
        super.onCreate()
        store = GateStateStore(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        if (!running) {
            running = true
            Thread { runDnsLoop() }.start()
        }
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "tubegate_school_vpn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "TubeGate School Guard",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("TubeGate School Guard Active")
                .setContentText("Managing earned YouTube & social media time")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("TubeGate School Guard Active")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .build()
        }
        startForeground(101, notif)
    }

    private fun runDnsLoop() {
        try {
            val builder = Builder()
                .setSession("TubeGateSchoolGuard")
                .addAddress("10.0.0.2", 32)
                .addDnsServer("10.0.0.1")
                .addRoute("10.0.0.1", 32)

            vpnInterface = builder.establish() ?: return
            val input = FileInputStream(vpnInterface!!.fileDescriptor)
            val output = FileOutputStream(vpnInterface!!.fileDescriptor)
            val packet = ByteArray(32767)
            val upstreamDns = InetAddress.getByName("1.1.1.1")

            while (running) {
                val len = input.read(packet)
                if (len <= 0) continue

                val ipHeaderLen = (packet[0].toInt() and 0x0F) * 4
                val protocol = packet[9].toInt() and 0xFF
                if (protocol != 17 || len < ipHeaderLen + 8) continue

                val dnsOffset = ipHeaderLen + 8
                val dnsLen = len - dnsOffset
                val domain = extractDnsQueryDomain(packet, dnsOffset, len).lowercase()

                val isBlocked = store.lockedPlatforms.any { platform ->
                    val domains = GateStateStore.PLATFORM_DOMAINS[platform] ?: emptySet()
                    domains.any { d -> domain == d || domain.endsWith(".$d") }
                }

                val dnsResponse: ByteArray = if (isBlocked) {
                    buildNxDomainResponse(packet, dnsOffset, dnsLen)
                } else {
                    forwardDnsQuery(packet, dnsOffset, dnsLen, upstreamDns) ?: continue
                }

                val fullResp = wrapIpv4UdpResponse(packet, ipHeaderLen, dnsResponse)
                output.write(fullResp)
            }
        } catch (_: Exception) {
        }
    }

    private fun extractDnsQueryDomain(buf: ByteArray, offset: Int, limit: Int): String {
        var pos = offset + 12
        val sb = StringBuilder()
        while (pos < limit) {
            val labelLen = buf[pos].toInt() and 0xFF
            if (labelLen == 0) break
            pos++
            if (pos + labelLen > limit) break
            if (sb.isNotEmpty()) sb.append('.')
            for (i in 0 until labelLen) {
                sb.append(buf[pos + i].toInt().toChar())
            }
            pos += labelLen
        }
        return sb.toString()
    }

    private fun buildNxDomainResponse(req: ByteArray, dnsOffset: Int, dnsLen: Int): ByteArray {
        val resp = req.copyOfRange(dnsOffset, dnsOffset + dnsLen)
        resp[2] = (resp[2].toInt() or 0x80).toByte()
        resp[3] = ((resp[3].toInt() and 0xF0) or 0x03).toByte()
        return resp
    }

    private fun forwardDnsQuery(req: ByteArray, dnsOffset: Int, dnsLen: Int, dnsServer: InetAddress): ByteArray? {
        return try {
            DatagramSocket().use { socket ->
                protect(socket)
                socket.soTimeout = 3000
                val query = req.copyOfRange(dnsOffset, dnsOffset + dnsLen)
                socket.send(DatagramPacket(query, query.size, dnsServer, 53))
                val recvBuf = ByteArray(2048)
                val recvPacket = DatagramPacket(recvBuf, recvBuf.size)
                socket.receive(recvPacket)
                recvBuf.copyOfRange(0, recvPacket.length)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun wrapIpv4UdpResponse(origIp: ByteArray, ipHeaderLen: Int, udpPayload: ByteArray): ByteArray {
        val udpLen = 8 + udpPayload.size
        val totalLen = 20 + udpLen
        val out = ByteArray(totalLen)

        out[0] = 0x45.toByte()
        out[2] = (totalLen shr 8).toByte()
        out[3] = (totalLen and 0xFF).toByte()
        out[8] = 64.toByte()
        out[9] = 17.toByte()

        System.arraycopy(origIp, 16, out, 12, 4)
        System.arraycopy(origIp, 12, out, 16, 4)

        var sum = 0
        for (i in 0 until 20 step 2) {
            sum += ((out[i].toInt() and 0xFF) shl 8) or (out[i + 1].toInt() and 0xFF)
        }
        while ((sum shr 16) != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val checksum = sum.inv() and 0xFFFF
        out[10] = (checksum shr 8).toByte()
        out[11] = (checksum and 0xFF).toByte()

        out[20] = origIp[ipHeaderLen + 2]
        out[21] = origIp[ipHeaderLen + 3]
        out[22] = origIp[ipHeaderLen]
        out[23] = origIp[ipHeaderLen + 1]
        out[24] = (udpLen shr 8).toByte()
        out[25] = (udpLen and 0xFF).toByte()

        System.arraycopy(udpPayload, 0, out, 28, udpPayload.size)
        return out
    }

    override fun onDestroy() {
        running = false
        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
