package br.ninja500.dash

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

@SuppressLint("MissingPermission", "SetTextI18n")
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var navIcon: ImageView
    private lateinit var navTitle: TextView
    private lateinit var navText: TextView
    private lateinit var navDebug: TextView
    private lateinit var gear: TextView
    private lateinit var speed: TextView
    private lateinit var rpmBar: ProgressBar
    private lateinit var rpm: TextView
    private lateinit var water: TextView
    private lateinit var air: TextView
    private lateinit var battery: TextView
    private lateinit var throttle: TextView
    private lateinit var tripKm: TextView
    private lateinit var tripTime: TextView
    private lateinit var tripAvg: TextView
    private lateinit var tripMax: TextView
    private lateinit var footer: TextView
    private lateinit var btnOverlay: Button
    private lateinit var btnConn: Button

    private val listener: () -> Unit = { render() }
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        status = findViewById(R.id.status)
        navIcon = findViewById(R.id.navIcon)
        navTitle = findViewById(R.id.navTitle)
        navText = findViewById(R.id.navText)
        navDebug = findViewById(R.id.navDebug)
        gear = findViewById(R.id.gear)
        speed = findViewById(R.id.speed)
        rpmBar = findViewById(R.id.rpmBar)
        rpm = findViewById(R.id.rpm)
        water = findViewById(R.id.water)
        air = findViewById(R.id.air)
        battery = findViewById(R.id.battery)
        throttle = findViewById(R.id.throttle)
        tripKm = findViewById(R.id.tripKm)
        tripTime = findViewById(R.id.tripTime)
        tripAvg = findViewById(R.id.tripAvg)
        tripMax = findViewById(R.id.tripMax)
        footer = findViewById(R.id.footer)
        btnOverlay = findViewById(R.id.btnOverlay)
        btnConn = findViewById(R.id.btnConn)

        btnConn.setOnClickListener { toggleConnection() }
        findViewById<Button>(R.id.btnBike).setOnClickListener { pickBike() }
        btnOverlay.setOnClickListener { toggleOverlay() }
        findViewById<Button>(R.id.btnWaze).setOnClickListener { openApp("com.waze") }
        findViewById<Button>(R.id.btnMaps).setOnClickListener { openApp("com.google.android.apps.maps") }
        findViewById<Button>(R.id.btnPerm).setOnClickListener { setupWizard() }
        findViewById<Button>(R.id.btnReset).setOnClickListener {
            AlertDialog.Builder(this).setMessage("Zerar os dados da viagem?")
                .setPositiveButton("Zerar") { _, _ -> BikeState.resetTrip() }
                .setNegativeButton("Cancelar", null).show()
        }
        findViewById<View>(R.id.navCard).setOnLongClickListener {
            navDebug.visibility = if (navDebug.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            render(); true
        }

        if (missingRuntimePerms().isNotEmpty() || !notifListenerOn() || !Settings.canDrawOverlays(this)) {
            setupWizard()
        } else if (Prefs.mac(this) != null && !BikeService.running) {
            BikeService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        OverlayService.hide(this)
        BikeState.addListener(listener)
        render()
        main.post(ticker)
    }

    override fun onPause() {
        BikeState.removeListener(listener)
        main.removeCallbacks(ticker)
        if (Prefs.overlayAuto(this) && BikeService.running && !isFinishing) OverlayService.show(this)
        super.onPause()
    }

    private val ticker = object : Runnable {
        override fun run() { render(); main.postDelayed(this, 1000) }
    }

    // ---------- tela
    private fun render() {
        val s = BikeState
        status.text = "● ${s.status}" + (s.vin?.let { "   ·   $it" } ?: "")
        status.setTextColor(if (s.connected) getColor(R.color.acc) else getColor(R.color.dim))
        btnConn.text = if (BikeService.running) "Desconectar" else "Conectar"
        btnOverlay.text = if (Prefs.overlayAuto(this)) "Faixa: auto" else "Faixa: desligada"

        if (s.navActive) {
            navTitle.text = s.navTitle ?: s.navApp
            navText.text = s.navText ?: ""
            val ic = s.navIcon
            if (ic != null) {
                navIcon.setImageBitmap(ic)
                navIcon.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
                navIcon.visibility = View.VISIBLE
            } else navIcon.visibility = View.GONE
        } else {
            navTitle.text = "Sem navegação"
            navText.text = if (notifListenerOn()) "Abra o Waze ou o Maps e inicie uma rota"
            else "Falta permissão de notificações (botão Permissões)"
            navIcon.visibility = View.GONE
        }
        if (navDebug.visibility == View.VISIBLE) navDebug.text = s.navDebug

        gear.text = Fmt.gear(s.gear)
        speed.text = Fmt.int(s.kmh)
        val r = s.rpm ?: 0
        rpmBar.progress = r
        rpmBar.progressTintList = android.content.res.ColorStateList.valueOf(
            getColor(if (r >= 10500) R.color.hot else R.color.acc)
        )
        rpm.text = "${Fmt.int(s.rpm)} rpm"
        water.text = "Água\n${Fmt.temp(s.water)}C"
        air.text = "Ar admissão\n${Fmt.temp(s.air)}C"
        battery.text = "Bateria\n${Fmt.volt(s.battery)}"
        throttle.text = "Acelerador\n${Fmt.pct(s.throttle)}"
        tripKm.text = "Distância\n${Fmt.km(s.tripKm)}"
        tripTime.text = "Em movimento\n${Fmt.dur(s.movingMs)}"
        tripAvg.text = "Média\n${Fmt.avg(s.tripKm, s.movingMs)}"
        tripMax.text = "Máximas\n${s.maxKmh} km/h · ${s.maxRpm}"
        footer.text = "Quadros recebidos: ${s.frames}   ·   Segure o cartão de navegação para ver o diagnóstico   ·   Não mexa no celular pilotando."
    }

    // ---------- conexão
    private fun toggleConnection() {
        if (BikeService.running) { BikeService.stop(this); OverlayService.hide(this); render(); return }
        if (missingRuntimePerms().isNotEmpty()) { setupWizard(); return }
        if (Prefs.mac(this) == null) { pickBike(); return }
        BikeService.start(this)
        render()
    }

    private fun restartService() {
        if (BikeService.running) BikeService.stop(this)
        main.postDelayed({ BikeService.start(this); render() }, 600)
    }

    private fun pickBike() {
        if (missingRuntimePerms().isNotEmpty()) { setupWizard(); return }
        val ad = getSystemService(BluetoothManager::class.java)?.adapter
        if (ad == null || !ad.isEnabled) { toast("Ligue o Bluetooth do celular"); return }
        val bonded = ad.bondedDevices.toList().sortedByDescending { (it.name ?: "").contains("kawasaki", true) }
        val labels = bonded.map { "${it.name ?: "(sem nome)"}\n${it.address}" } + "🔍 Procurar dispositivos próximos…"
        AlertDialog.Builder(this)
            .setTitle("Qual é a moto? (pareados)")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i == bonded.size) scan()
                else { Prefs.setMac(this, bonded[i].address); toast("Moto: ${bonded[i].address}"); restartService() }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun scan() {
        val sc = getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner ?: return
        val found = LinkedHashMap<String, Pair<String, Int>>()
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) {
                val name = r.device.name ?: r.scanRecord?.deviceName ?: "(sem nome)"
                found[r.device.address] = name to r.rssi
            }
        }
        val dlg = AlertDialog.Builder(this).setTitle("Procurando…")
            .setMessage("Fique perto da moto com a ignição ligada e o Rideology fechado. 8 segundos.")
            .setCancelable(false).show()
        sc.startScan(cb)
        main.postDelayed({
            try { sc.stopScan(cb) } catch (_: Exception) {}
            dlg.dismiss()
            val list = found.entries.sortedByDescending { it.value.second }
            if (list.isEmpty()) { toast("Nada encontrado. Localização do celular ligada?"); return@postDelayed }
            AlertDialog.Builder(this)
                .setTitle("Escolha (sinal mais forte primeiro)")
                .setItems(list.map { "${it.value.first}  ${it.value.second} dBm\n${it.key}" }.toTypedArray()) { _, i ->
                    Prefs.setMac(this, list[i].key); toast("Moto: ${list[i].key}"); restartService()
                }
                .setNegativeButton("Cancelar", null).show()
        }, 8000)
    }

    // ---------- faixa / apps
    private fun toggleOverlay() {
        if (!Settings.canDrawOverlays(this)) { openOverlaySettings(); return }
        Prefs.setOverlayAuto(this, !Prefs.overlayAuto(this))
        toast(if (Prefs.overlayAuto(this)) "A faixa aparece sozinha quando você sair deste app" else "Faixa desligada")
        render()
    }

    private fun openApp(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) toast("App não instalado") else startActivity(i)
    }

    // ---------- permissões
    private fun missingRuntimePerms(): List<String> {
        val need = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            need += Manifest.permission.BLUETOOTH_CONNECT
            need += Manifest.permission.BLUETOOTH_SCAN
        } else {
            need += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        return need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    }

    private fun notifListenerOn(): Boolean =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true

    private fun openOverlaySettings() {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun setupWizard() {
        val perms = missingRuntimePerms().isEmpty()
        val notif = notifListenerOn()
        val overlay = Settings.canDrawOverlays(this)
        val bike = Prefs.mac(this) != null
        fun m(ok: Boolean) = if (ok) "✅" else "⬜"
        val msg = """
            ${m(perms)} 1. Bluetooth / localização
            ${m(notif)} 2. Ler notificações (setas do Waze/Maps)
            ${m(overlay)} 3. Mostrar sobre outros apps (faixa)
            ${m(bike)} 4. Escolher a moto
        """.trimIndent()
        val b = AlertDialog.Builder(this).setTitle("Configuração").setMessage(msg)
        when {
            !perms -> b.setPositiveButton("Permitir Bluetooth") { _, _ -> requestPermissions(missingRuntimePerms().toTypedArray(), 1) }
            !notif -> b.setPositiveButton("Abrir: acesso a notificações") { _, _ ->
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                toast("Ative \"Ninja 500 Dash\" e volte")
            }
            !overlay -> b.setPositiveButton("Abrir: sobrepor apps") { _, _ -> openOverlaySettings() }
            !bike -> b.setPositiveButton("Escolher a moto") { _, _ -> pickBike() }
            else -> b.setPositiveButton("Tudo certo") { _, _ -> if (!BikeService.running) BikeService.start(this) }
        }
        b.setNegativeButton("Depois", null).show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        main.postDelayed({ setupWizard() }, 300)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
