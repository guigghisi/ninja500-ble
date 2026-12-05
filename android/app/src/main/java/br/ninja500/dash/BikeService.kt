package br.ninja500.dash

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock

/** Serviço em primeiro plano que mantém a conexão BLE com o painel da moto. */
@SuppressLint("MissingPermission")
class BikeService : Service() {

    companion object {
        private const val CH = "bike"
        @Volatile var running = false

        fun start(c: Context) {
            c.startForegroundService(Intent(c, BikeService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, BikeService::class.java))
        }
    }

    private lateinit var thread: HandlerThread
    private lateinit var h: Handler
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var ctrl: BluetoothGattCharacteristic? = null
    private val ops = ArrayDeque<() -> Boolean>()
    private var busy = false
    private var opSeq = 0
    @Volatile private var stopping = false
    @Volatile private var collecting = false
    private val frames = ArrayList<ByteArray>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        startFg()
        thread = HandlerThread("ble").apply { start() }
        h = Handler(thread.looper)
        h.post { connect() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        stopping = true
        running = false
        h.removeCallbacksAndMessages(null)
        h.post {
            gatt?.disconnect()
            gatt?.close()
            gatt = null
            thread.quitSafely()
        }
        BikeState.clearLive()
        BikeState.setStatus("desconectado", false)
        super.onDestroy()
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Conexão com a moto", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = Notification.Builder(this, CH)
            .setContentTitle("Ninja 500 Dash")
            .setContentText("Conectado ao painel da moto")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(1, n)
        }
    }

    private fun status(s: String, conn: Boolean = false) = BikeState.setStatus(s, conn)

    private fun retry(ms: Long) {
        h.postDelayed({ if (!stopping && gatt == null) connect() }, ms)
    }

    private fun connect() {
        val mac = Prefs.mac(this)
        if (mac == null) { status("escolha a moto (botão Moto)"); return }
        val ad = getSystemService(BluetoothManager::class.java)?.adapter
        if (ad == null || !ad.isEnabled) { status("Bluetooth do celular desligado"); retry(5000); return }
        status("conectando…")
        try {
            val dev = ad.getRemoteDevice(mac)
            gatt = dev.connectGatt(this, false, cb, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, h)
        } catch (e: Exception) {
            status("erro ao conectar: ${e.message}")
            retry(5000)
        }
    }

    // ---------- fila de operações GATT (Android só aceita uma por vez)
    private fun enqueue(op: () -> Boolean) {
        h.post {
            ops.addLast(op)
            if (!busy) next()
        }
    }

    private fun next() {
        busy = false
        while (ops.isNotEmpty()) {
            val op = ops.removeFirst()
            if (op()) {
                busy = true
                val seq = ++opSeq
                h.postDelayed({ if (busy && seq == opSeq) next() }, 3000)
                return
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun writeDesc(g: BluetoothGatt, d: BluetoothGattDescriptor, v: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, v) == BluetoothStatusCodes.SUCCESS
        } else {
            d.value = v
            g.writeDescriptor(d)
        }

    @Suppress("DEPRECATION")
    private fun writeChar(v: ByteArray): Boolean {
        val g = gatt ?: return false
        val c = ctrl ?: return false
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, v, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            c.value = v
            g.writeCharacteristic(c)
        }
    }

    private fun send(v: ByteArray) = enqueue { writeChar(v) }

    private fun handle(v: ByteArray) {
        if (v.isEmpty()) return
        if (collecting) synchronized(frames) { frames.add(v.copyOf()) }
        BikeState.onFrame(v)
    }

    // ---------- sequência de inicialização (igual ao app oficial)
    private fun startup() {
        status("inicializando…", true)
        synchronized(frames) { frames.clear() }
        collecting = true
        Thread.sleep(1000)
        for (id in Kawi.STARTUP) {
            if (gatt == null || stopping) { collecting = false; return }
            for (attempt in 1..3) {
                val start = synchronized(frames) { frames.size }
                send(Kawi.build(id))
                if (id == 0x42) break
                val end = SystemClock.elapsedRealtime() + 3000
                var ok = false
                while (SystemClock.elapsedRealtime() < end && !ok) {
                    ok = synchronized(frames) { frames.drop(start).any { Kawi.isResponse(id, it) } }
                    if (!ok) Thread.sleep(50)
                }
                if (ok) break
                Thread.sleep(1000)
            }
            Thread.sleep(200)
        }
        collecting = false
        synchronized(frames) { frames.clear() }
        status("conectado ✓", true)
        h.removeCallbacks(poll)
        h.postDelayed(poll, 10_000)
    }

    /** Pede a bateria (0x41) a cada 10 s; os outros dados chegam sozinhos. */
    private val poll = object : Runnable {
        override fun run() {
            if (gatt != null && ctrl != null && !stopping) {
                send(Kawi.simple(0x41))
                h.postDelayed(this, 10_000)
            }
        }
    }

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, st: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                status("conectado, configurando…", true)
                g.requestMtu(517)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                g.close()
                if (gatt === g) gatt = null
                ctrl = null
                ops.clear()
                busy = false
                collecting = false
                h.removeCallbacks(poll)
                BikeState.clearLive()
                status(if (stopping) "desconectado" else "sem conexão, tentando de novo…")
                if (!stopping) retry(3000)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, st: Int) {
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
            val s = g.getService(Kawi.SERVICE)
            if (s == null) {
                status("este dispositivo não é a moto (sem serviço Rideology)")
                g.disconnect()
                return
            }
            ctrl = s.getCharacteristic(Kawi.CONTROL)
            for (u in Kawi.NOTIFY) {
                val c = s.getCharacteristic(u) ?: continue
                enqueue {
                    g.setCharacteristicNotification(c, true)
                    val d = c.getDescriptor(Kawi.CCCD)
                    d != null && writeDesc(g, d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                }
            }
            enqueue { Thread { startup() }.start(); false }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, st: Int) = next()

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, st: Int) = next()

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            handle(value)
        }

        @Deprecated("API < 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) c.value?.let { handle(it) }
        }
    }
}
