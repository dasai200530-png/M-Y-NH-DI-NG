package com.tetherlut.edit.tablet

data class NetIf(val name: String, val ipv4: String, val up: Boolean, val loopback: Boolean)

/** Chọn địa chỉ IPv4 riêng của điểm phát/Wi-Fi để máy chủ màn khách bind vào. */
object LanAddress {
    private fun parse(ip: String): IntArray? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0 until 4) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
            val v = p.toInt()
            if (v > 255) return null
            out[i] = v
        }
        return out
    }

    /** 10/8, 172.16/12, 192.168/16, cùng loopback 127/8 và link-local 169.254/16. */
    fun isPrivate(ip: String): Boolean {
        val a = parse(ip) ?: return false
        return when (a[0]) {
            10, 127 -> true
            172 -> a[1] in 16..31
            192 -> a[1] == 168
            169 -> a[1] == 254
            else -> false
        }
    }

    private val excludedPrefixes = listOf("rmnet", "ccmni", "pdp", "tun", "ppp", "v4-", "clat", "dummy", "lo")
    private val hotspotPrefixes = listOf("ap", "swlan", "softap")

    private fun priority(name: String): Int = when {
        hotspotPrefixes.any { name.startsWith(it) } || name == "wlan1" -> 0
        name.startsWith("wlan") || name.startsWith("eth") -> 1
        else -> 2
    }

    fun pick(ifs: List<NetIf>): NetIf? {
        return ifs.filter { n ->
            val a = parse(n.ipv4)
            n.up && !n.loopback && a != null && isPrivate(n.ipv4) &&
                a[0] != 127 && !(a[0] == 169 && a[1] == 254) &&
                excludedPrefixes.none { n.name.startsWith(it) }
        }.sortedWith(compareBy<NetIf>({ priority(it.name) }, { it.name })).firstOrNull()
    }

    fun url(ip: String, port: Int): String = "http://$ip:$port/"
}
