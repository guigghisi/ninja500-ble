package br.ninja500.dash

import java.util.UUID

/**
 * Protocolo BLE do painel Kawasaki (app Rideology), conforme
 * github.com/Zen3515/homeassistant-kawasaki-rideology-ble (Apache-2.0)
 * e validado numa Ninja 500 2026.
 */
object Kawi {
    val SERVICE: UUID = UUID.fromString("92faec07-c075-4b7c-a6c2-bbd1d1a150f5")
    val CONTROL: UUID = UUID.fromString("acf1b15c-10f9-4942-a32d-f9e019b95402")
    val NOTIFY: List<UUID> = listOf(
        "3aabbb34-eac0-40f5-9d50-3a1ee6787136",
        "02fad1bd-358e-441c-b296-fe874af38a7e",
        "5e119eba-35a7-4463-a7af-7fa40a302350",
    ).map(UUID::fromString)
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    val STARTUP = intArrayOf(0x03, 0x40, 0x1A, 0x1D, 0x47, 0x0B, 0x41, 0x1B, 0x48, 0x1E, 0x08, 0x45, 0x42)

    fun simple(id: Int, tail: Int = 0) = byteArrayOf(id.toByte(), 0, tail.toByte())

    private fun filled(n: Int, head: IntArray, vararg sets: Pair<Int, IntArray>): ByteArray {
        val f = ByteArray(n) { 0xFF.toByte() }
        head.forEachIndexed { i, v -> f[i] = v.toByte() }
        for ((i, v) in sets) v.forEachIndexed { j, x -> f[i + j] = x.toByte() }
        return f
    }

    private fun phoneModel(m: String): ByteArray {
        val d = ByteArray(35)
        intArrayOf(0x0B, 0x20, 0x00, 0xFF, 0xFF).forEachIndexed { i, v -> d[i] = v.toByte() }
        val raw = m.toByteArray(Charsets.US_ASCII)
        for (i in 0 until 3) {
            val s = i * 8
            if (s >= raw.size) break
            val c = raw.copyOfRange(s, minOf(s + 8, raw.size))
            val b = 5 + i * 10
            d[b] = 0x05
            d[b + 1] = (i + 1).toByte()
            c.copyInto(d, b + 2)
        }
        return d
    }

    fun build(id: Int): ByteArray = when (id) {
        0x0B -> phoneModel("Android")
        0x1B -> filled(15, intArrayOf(0x1B, 0x0C, 0x00), 5 to intArrayOf(0x05, 0x0A, 0x00))
        0x48 -> filled(45, intArrayOf(0x48, 0x2A, 0x00), 5 to intArrayOf(0x05, 0x09, 0x00))
        0x1E -> filled(
            45, intArrayOf(0x1E, 0x2A, 0x01),
            5 to intArrayOf(0x05, 0x0C, 0x00), 15 to intArrayOf(0x05, 0x0D, 0x00), 25 to intArrayOf(0x05, 0x0E, 0x00)
        )
        0x08 -> intArrayOf(0x08, 0x0C, 0x00, 0xFF, 0xFF, 0x0A, 0x08, 0x01, 0x78, 0x03, 0xE8, 0x00, 0xC8, 0x00, 0x64)
            .map { it.toByte() }.toByteArray()
        0x42 -> simple(0x42, 0x01)
        else -> simple(id)
    }

    fun isResponse(cmd: Int, f: ByteArray): Boolean {
        if (f.isEmpty()) return false
        fun u(i: Int) = f[i].toInt() and 0xFF
        val ack = f.size > 3 && u(0) == 0x20
        return when (cmd) {
            0x08 -> ack && (u(3) == 0x08 || u(3) == 0x13)
            0x45, 0x42 -> ack && u(3) == cmd
            0x0B -> u(0) == 0x20
            else -> u(0) == cmd || (ack && u(3) == cmd)
        }
    }

    /** Quadro 0x03: trechos ASCII 0x02 <tag> <texto>; tags 0x71/0x72/0x73 formam o VIN. */
    fun parseVin(d: ByteArray): String? {
        val parts = HashMap<Int, String>()
        var i = 5
        while (i + 2 < d.size) {
            if (d[i].toInt() != 0x02) { i++; continue }
            val tag = d[i + 1].toInt() and 0xFF
            var e = i + 2
            while (e < d.size && d[e].toInt() != 0x02 && (d[e].toInt() and 0xFF) != 0xFF) e++
            val t = String(d.copyOfRange(i + 2, e), Charsets.US_ASCII).replace("\u0000", "").trim()
            if (t.isNotEmpty()) parts[tag] = t
            i = e
        }
        val vin = listOf(0x71, 0x72, 0x73).joinToString("") { parts[it] ?: "" }
        return vin.ifEmpty { null }
    }
}
