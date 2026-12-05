package br.ninja500.dash

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Busca de endereços (Nominatim/OpenStreetMap) e cálculo de rota com perfil
 * de moto (Valhalla, servidor público da FOSSGIS). Uso pessoal, poucas consultas.
 */
object Router {
    private const val UA = "Ninja500Dash/0.3 (app pessoal de moto)"

    data class Place(val name: String, val detail: String, val ll: LL)
    data class Maneuver(
        val type: Int, val text: String, val verbalAlert: String?, val verbalPre: String?,
        val begin: Int, val street: String?
    )
    data class Route(
        val pts: List<LL>, val man: List<Maneuver>, val km: Double, val sec: Double,
        val dest: LL, val destName: String
    )

    private fun http(url: String, post: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "pt-BR")
        c.connectTimeout = 15000
        c.readTimeout = 25000
        if (post != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(post.toByteArray()) }
        }
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw RuntimeException("HTTP $code: ${body.take(200)}")
        return body
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun search(q: String, near: LL?): List<Place> {
        var url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=8&countrycodes=br&q=${enc(q)}"
        if (near != null) {
            url += String.format(Locale.US, "&viewbox=%.4f,%.4f,%.4f,%.4f", near.lon - 0.6, near.lat + 0.6, near.lon + 0.6, near.lat - 0.6)
        }
        val arr = JSONArray(http(url))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val disp = o.optString("display_name")
            Place(
                o.optString("name").ifBlank { disp.substringBefore(",") },
                disp,
                LL(o.getString("lat").toDouble(), o.getString("lon").toDouble())
            )
        }
    }

    fun route(from: LL, to: LL, toName: String): Route {
        val req = JSONObject()
            .put("locations", JSONArray()
                .put(JSONObject().put("lat", from.lat).put("lon", from.lon))
                .put(JSONObject().put("lat", to.lat).put("lon", to.lon)))
            .put("costing", "motorcycle")
            .put("directions_options", JSONObject().put("language", "pt-BR").put("units", "kilometers"))
        val res = JSONObject(http("https://valhalla1.openstreetmap.de/route?json=${enc(req.toString())}"))
        val trip = res.getJSONObject("trip")
        val leg = trip.getJSONArray("legs").getJSONObject(0)
        val pts = Geo.decode6(leg.getString("shape"))
        val ms = leg.getJSONArray("maneuvers")
        val man = (0 until ms.length()).map { i ->
            val m = ms.getJSONObject(i)
            val streets = m.optJSONArray("street_names")
            Maneuver(
                m.optInt("type"),
                m.optString("instruction"),
                m.optString("verbal_transition_alert_instruction").ifBlank { null },
                m.optString("verbal_pre_transition_instruction").ifBlank { null },
                m.optInt("begin_shape_index"),
                streets?.optString(0)
            )
        }
        val sum = trip.getJSONObject("summary")
        return Route(pts, man, sum.optDouble("length"), sum.optDouble("time"), to, toName)
    }

    /** Radares de velocidade cadastrados no OpenStreetMap (Overpass). */
    fun radars(c: LL, radiusM: Int): List<Radars.Cam> {
        val a = String.format(Locale.US, "around:%d,%.6f,%.6f", radiusM, c.lat, c.lon)
        val q = "[out:json][timeout:25];(node[\"highway\"=\"speed_camera\"]($a);node[\"enforcement\"=\"maxspeed\"]($a););out;"
        val res = JSONObject(http("https://overpass-api.de/api/interpreter", "data=${enc(q)}"))
        val els = res.getJSONArray("elements")
        return (0 until els.length()).mapNotNull { i ->
            val e = els.getJSONObject(i)
            if (!e.has("lat")) return@mapNotNull null
            val max = e.optJSONObject("tags")?.optString("maxspeed")?.filter { it.isDigit() }?.toIntOrNull()
            Radars.Cam(LL(e.getDouble("lat"), e.getDouble("lon")), max)
        }
    }
}
