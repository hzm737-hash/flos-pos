package cz.flos.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Where a route starts: the driver's position, or an address (the last delivery when the phone sends no position). */
data class RoutePoint(val lat: Double? = null, val lon: Double? = null, val address: String? = null)

/** A drive: [seconds] long, [meters] far; [endLat]/[endLon] = where Google put the destination (the restaurant). */
data class RouteResult(val seconds: Long, val meters: Long, val endLat: Double? = null, val endLon: Double? = null)

/** Asks for the drive from [from] through [stops] (addresses, in order) to [to]. Null when it cannot. */
fun interface Router {
    fun route(from: RoutePoint, stops: List<String>, to: String): RouteResult?
}

/**
 * Google Maps Platform, Routes API "Compute Routes" (Essentials: no live traffic, up to 10 stops), from
 * FLOS_ROUTING_KEY. At most FLOS_ROUTING_DAILY_MAX routes a day for the whole server (default 300, about
 * 9,000 a month, inside Google's 10,000 free routes a month), so the bill can never run away; past the
 * limit the return time keeps counting down from the last route.
 */
class GoogleRouter(
    private val key: String,
    private val dailyMax: Int = 300,
    private val endpoint: String = "https://routes.googleapis.com/directions/v2:computeRoutes",
) : Router {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()
    private val used = ConcurrentHashMap<LocalDate, AtomicInteger>()

    override fun route(from: RoutePoint, stops: List<String>, to: String): RouteResult? {
        val today = LocalDate.now(Reports.ZONE)
        used.keys.removeIf { it != today }
        if (used.computeIfAbsent(today) { AtomicInteger() }.incrementAndGet() > dailyMax) return null
        val body = requestBody(from, stops.take(10), to)
        val req = HttpRequest.newBuilder(URI(endpoint))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json")
            .header("X-Goog-Api-Key", key)
            .header("X-Goog-FieldMask", "routes.duration,routes.distanceMeters,routes.legs.endLocation")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val res = runCatching { http.send(req, HttpResponse.BodyHandlers.ofString()) }.getOrNull() ?: return null
        if (res.statusCode() != 200) {
            System.err.println("Routes API ${res.statusCode()}: ${res.body().take(300)}")
            return null
        }
        return parse(res.body())
    }

    companion object {
        fun fromEnv(): Router? {
            val key = System.getenv("FLOS_ROUTING_KEY")?.trim().orEmpty()
            if (key.isEmpty()) return null
            return GoogleRouter(key, System.getenv("FLOS_ROUTING_DAILY_MAX")?.toIntOrNull() ?: 300)
        }

        private fun point(p: RoutePoint): JsonObject = buildJsonObject {
            if (p.lat != null && p.lon != null) {
                put("location", buildJsonObject {
                    put("latLng", buildJsonObject { put("latitude", p.lat); put("longitude", p.lon) })
                })
            } else put("address", p.address.orEmpty())
        }

        internal fun requestBody(from: RoutePoint, stops: List<String>, to: String): String = buildJsonObject {
            put("origin", point(from))
            put("destination", point(RoutePoint(address = to)))
            if (stops.isNotEmpty()) put("intermediates", buildJsonArray { stops.forEach { add(point(RoutePoint(address = it))) } })
            put("travelMode", "DRIVE")
            put("routingPreference", "TRAFFIC_UNAWARE")
            put("regionCode", "CZ")
            put("languageCode", "cs")
            put("units", "METRIC")
        }.toString()

        /** Reads {"routes":[{"distanceMeters":2130,"duration":"412s","legs":[…{"endLocation":{"latLng":{…}}}]}]}. */
        internal fun parse(text: String): RouteResult? {
            val route = runCatching { Json.parseToJsonElement(text).jsonObject["routes"]?.jsonArray?.firstOrNull()?.jsonObject }.getOrNull() ?: return null
            val seconds = route["duration"]?.jsonPrimitive?.content?.removeSuffix("s")?.toDoubleOrNull()?.toLong() ?: return null
            val meters = route["distanceMeters"]?.jsonPrimitive?.longOrNull ?: 0
            val end = (route["legs"] as? JsonArray)?.lastOrNull()?.jsonObject?.get("endLocation")?.jsonObject?.get("latLng")?.jsonObject
            return RouteResult(seconds, meters, end?.get("latitude")?.jsonPrimitive?.doubleOrNull, end?.get("longitude")?.jsonPrimitive?.doubleOrNull)
        }
    }
}
