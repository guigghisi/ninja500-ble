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
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.maplibre.android.MapLibre
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

@SuppressLint("MissingPermission", "SetTextI18n")
class MainActivity : Activity() {

    companion object {
        // mapa escuro gratuito (dados © OpenStreetMap, estilo © CARTO)
        const val MAP_STYLE = "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json"
    }

    private lateinit var mapView: MapView
    private var map: MapLibreMap? = null
    private lateinit var mapOff: TextView
    private lateinit var status: TextView
    private lateinit var navCard: View
    private lateinit var navIcon: ImageView
    private lateinit var navTitle: TextView
    private lateinit var navText: TextView
    private lateinit var navDebug: TextView
    private lateinit var gauge: RpmGauge
    private lateinit var speed: TextView
    private lateinit var thrBar: ProgressBar
    private lateinit var thr: TextView
    private lateinit var cWater: TextView
    private lateinit var cAir: TextView
    private lateinit var cBat: TextView
    private lateinit var cTrip: TextView
    private lateinit var cTime: TextView
    private lateinit var cMax: TextView

    private val listener: () -> Unit = { render() }
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        mapView = findViewById(R.id.map)
        mapOff = findViewById(R.id.mapOff)
        status = findViewById(R.id.status)
        navCard = findViewById(R.id.navCard)
        navIcon = findViewById(R.id.navIcon)
        navTitle = findViewById(R.id.navTitle)
        navText = findViewById(R.id.navText)
        navDebug = findViewById(R.id.navDebug)
        gauge = findViewById(R.id.gauge)
        speed = findViewById(R.id.speed)
        thrBar = findViewById(R.id.thrBar)
        thr = findViewById(R.id.thr)
        cWater = findViewById(R.id.cWater)
        cAir = findViewById(R.id.cAir)
        cBat = findViewById(R.id.cBat)
        cTrip = findViewById(R.id.cTrip)
        cTime = findViewById(R.id.cTime)
        cMax = findViewById(R.id.cMax)

        findViewById<View>(R.id.btnMenu).setOnClickListener { showMenu(it) }
        findViewById<View>(R.id.btnCenter).setOnClickListener { recenter() }
        navCard.setOnLongClickListener {
            navDebug.visibility = if (navDebug.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            render(); true
        }
        navDebug.setOnClickListener { navDebug.visibility = View.GONE }

        mapView.onCreate(savedInstanceState)
        setupMap()

        if (missingRuntimePerms().isNotEmpty() || !notifListenerOn() || !Settings.canDrawOverlays(this)) {
            setupWizard()
        } else if (Prefs.mac(this) != null && !BikeService.running) {
            BikeService.start(this)
        }
    }

    // ---------- ciclo de vida (o mapa precisa receber todos)
    override fun onStart() { super.onStart(); mapView.onStart() }
    override fun onResume() {
        super.onResume()
        mapView.onResume()
        OverlayService.hide(this)
        BikeState.addListener(listener)
        render()
        main.post(ticker)
    }
    override fun onPause() {
        BikeState.removeListener(listener)
        main.removeCallbacks(ticker)
        if (Prefs.overlayAuto(this) && BikeService.running && !isFinishing && !isChangingConfigurations) OverlayService.show(this)
        mapView.onPause()
        super.onPause()
    }
    override fun onStop() { mapView.onStop(); super.onStop() }
    override fun onDestroy() { mapView.onDestroy(); super.onDestroy() }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); mapView.onSaveInstanceState(outState) }

    private val ticker = object : Runnable {
        override fun run() { render(); main.postDelayed(this, 1000) }
    }

    // ---------- mapa
    private fun setupMap() {
        val on = Prefs.mapOn(this)
        mapView.visibility = if (on) View.VISIBLE else View.INVISIBLE
        mapOff.visibility = if (on) View.GONE else View.VISIBLE
        if (!on) return
        mapView.getMapAsync { m ->
            map = m
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isRotateGesturesEnabled = true
            m.setStyle(Style.Builder().fromUri(MAP_STYLE)) { style -> enableLocation(m, style) }
        }
    }

    private fun enableLocation(m: MapLibreMap, style: Style) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        try {
            val lc = m.locationComponent
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(this, style).useDefaultLocationEngine(true).build()
            )
            lc.isLocationComponentEnabled = true
            lc.renderMode = RenderMode.GPS
            lc.cameraMode = CameraMode.TRACKING_GPS
            lc.zoomWhileTracking(16.5)
            lc.tiltWhileTracking(40.0)
        } catch (e: Exception) {
            toast("Mapa sem localização: ${e.message}")
        }
    }

    private fun recenter() {
        val m = map ?: return
        val style = m.style ?: return
        try {
            if (!m.locationComponent.isLocationComponentActivated) { enableLocation(m, style); return }
            m.locationComponent.cameraMode = CameraMode.TRACKING_GPS
            m.locationComponent.zoomWhileTracking(16.5)
        } catch (_: Exception) {}
    }

    // ---------- tela
    private fun chip(tv: TextView, label: String, value: String, color: Int = getColor(R.color.ink)) {
        val sb = SpannableStringBuilder()
        sb.append(label)
        sb.setSpan(RelativeSizeSpan(0.55f), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(ForegroundColorSpan(getColor(R.color.dim)), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(StyleSpan(android.graphics.Typeface.NORMAL), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append("\n")
        val st = sb.length
        sb.append(value)
        sb.setSpan(ForegroundColorSpan(color), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        tv.text = sb
    }

    private fun render() {
        val s = BikeState
        status.text = "● ${s.status}"
        status.setTextColor(getColor(if (s.connected) R.color.acc else R.color.dim))

        if (s.navActive) {
            navCard.visibility = View.VISIBLE
            navTitle.text = s.navTitle ?: s.navApp
            navText.text = s.navText ?: ""
            val ic = s.navIcon
            if (ic != null) {
                navIcon.setImageBitmap(ic)
                navIcon.setColorFilter(getColor(R.color.navInk), PorterDuff.Mode.SRC_IN)
                navIcon.visibility = View.VISIBLE
            } else navIcon.visibility = View.GONE
        } else {
            navTitle.text = "Sem rota"
            navText.text = if (notifListenerOn()) "Inicie uma rota no Waze ou no Maps"
            else "Falta permissão de notificações (menu ⋮ → Configuração)"
            navIcon.visibility = View.GONE
        }
        if (navDebug.visibility == View.VISIBLE) navDebug.text = s.navDebug + "\n\n(toque para fechar)"

        val live = s.connected && s.rpm != null
        gauge.live = live
        gauge.rpm = s.rpm ?: 0
        gauge.gear = Fmt.gear(s.gear)
        speed.text = Fmt.int(s.kmh)
        thrBar.progress = (s.throttle ?: 0f).toInt()
        thr.text = "acelerador ${Fmt.pct(s.throttle)}"

        val w = s.water
        chip(cWater, "Água", "${Fmt.temp(w)}C", getColor(if (w != null && w >= 105) R.color.hot else R.color.ink))
        chip(cAir, "Ar admissão", "${Fmt.temp(s.air)}C")
        val b = s.battery
        chip(cBat, "Bateria", Fmt.volt(b), getColor(if (b != null && b < 11.8f) R.color.hot else R.color.ink))
        chip(cTrip, "Viagem", Fmt.km(s.tripKm))
        chip(cTime, "Em movimento", Fmt.dur(s.movingMs))
        chip(cMax, "Máx · média", "${s.maxKmh} · ${Fmt.avg(s.tripKm, s.movingMs).replace(" km/h", "")}")
    }

    // ---------- menu
    private fun showMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        val m = pm.menu
        m.add(0, 1, 0, if (BikeService.running) "Desconectar da moto" else "Conectar na moto")
        m.add(0, 2, 1, "Abrir Waze")
        m.add(0, 3, 2, "Abrir Google Maps")
        m.add(0, 4, 3, if (Prefs.overlayAuto(this)) "Faixa sobre o mapa: ligada" else "Faixa sobre o mapa: desligada")
        m.add(0, 5, 4, if (Prefs.mapOn(this)) "Mapa no app: ligado" else "Mapa no app: desligado")
        m.add(0, 6, 5, "Zerar viagem")
        m.add(0, 7, 6, "Escolher a moto")
        m.add(0, 8, 7, "Configuração / permissões")
        m.add(0, 9, 8, "Diagnóstico da navegação")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> toggleConnection()
                2 -> openApp("com.waze")
                3 -> openApp("com.google.android.apps.maps")
                4 -> toggleOverlay()
                5 -> { Prefs.setMapOn(this, !Prefs.mapOn(this)); recreate() }
                6 -> AlertDialog.Builder(this).setMessage("Zerar os dados da viagem?")
                    .setPositiveButton("Zerar") { _, _ -> BikeState.resetTrip() }
                    .setNegativeButton("Cancelar", null).show()
                7 -> pickBike()
                8 -> setupWizard()
                9 -> { navDebug.visibility = View.VISIBLE; render() }
            }
            true
        }
        pm.show()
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
        toast(if (Prefs.overlayAuto(this)) "A faixa aparece quando você abrir o Waze/Maps" else "Faixa desligada")
    }

    private fun openApp(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) toast("App não instalado") else startActivity(i)
    }

    // ---------- permissões
    private fun missingRuntimePerms(): List<String> {
        val need = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) {
            need += Manifest.permission.BLUETOOTH_CONNECT
            need += Manifest.permission.BLUETOOTH_SCAN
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
            ${m(perms)} 1. Bluetooth e localização (mapa)
            ${m(notif)} 2. Ler notificações (setas do Waze/Maps)
            ${m(overlay)} 3. Mostrar sobre outros apps (faixa)
            ${m(bike)} 4. Escolher a moto
        """.trimIndent()
        val b = AlertDialog.Builder(this).setTitle("Configuração").setMessage(msg)
        when {
            !perms -> b.setPositiveButton("Permitir") { _, _ -> requestPermissions(missingRuntimePerms().toTypedArray(), 1) }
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
        map?.let { m -> m.style?.let { enableLocation(m, it) } }
        main.postDelayed({ setupWizard() }, 300)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
