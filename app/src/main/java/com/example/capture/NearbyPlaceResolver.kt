package com.example.capture

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class NearbyPlace(
    val name: String,
    val types: List<String>,
    val source: String
)

/**
 * Resolves the nearest business/POI at [lat]/[lng] using Google Places API (New) first,
 * falling back to OpenStreetMap Overpass when no Google API key is configured or no match is found.
 */
object NearbyPlaceResolver {
    private const val TAG = "NearbyPlaceResolver"
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val READ_TIMEOUT_MS = 5_000
    private const val SEARCH_RADIUS_METERS = 50.0

    suspend fun resolve(context: Context, lat: Double, lng: Double): NearbyPlace? = withContext(Dispatchers.IO) {
        val resId = context.resources.getIdentifier("places_api_key", "string", context.packageName)
        val apiKey = if (resId != 0) context.getString(resId).trim() else ""
        if (apiKey.isNotEmpty()) {
            queryGooglePlaces(lat, lng, apiKey)?.let { return@withContext it }
        } else {
            Log.d(TAG, "places_api_key not configured; skipping Google Places and falling back to OSM")
        }
        queryOsmOverpass(lat, lng)
    }

    private fun queryGooglePlaces(lat: Double, lng: Double, apiKey: String): NearbyPlace? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://places.googleapis.com/v1/places:searchNearby")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("X-Goog-Api-Key", apiKey)
                setRequestProperty("X-Goog-FieldMask", "places.displayName,places.types")
            }

            val body = JSONObject().apply {
                put("maxResultCount", 3)
                put("rankPreference", "DISTANCE")
                put(
                    "locationRestriction",
                    JSONObject().put(
                        "circle",
                        JSONObject().apply {
                            put(
                                "center",
                                JSONObject().apply {
                                    put("latitude", lat)
                                    put("longitude", lng)
                                }
                            )
                            put("radius", SEARCH_RADIUS_METERS)
                        }
                    )
                )
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "Google Places HTTP $code")
                return null
            }

            val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                it.readText()
            }
            val parsed = parseGooglePlacesResponse(responseText)
            if (parsed != null) {
                Log.d(TAG, "Google Places hit: name=${parsed.name} types=${parsed.types}")
            } else {
                Log.d(TAG, "Google Places returned no named POIs")
            }
            parsed
        } catch (e: Exception) {
            Log.w(TAG, "Google Places lookup failed: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    internal fun parseGooglePlacesResponse(jsonText: String): NearbyPlace? {
        return try {
            val root = JSONObject(jsonText)
            val places = root.optJSONArray("places") ?: return null
            for (i in 0 until places.length()) {
                val place = places.optJSONObject(i) ?: continue
                val name = place.optJSONObject("displayName")?.optString("text")?.trim().orEmpty()
                if (name.isEmpty()) continue
                val typesArr = place.optJSONArray("types") ?: JSONArray()
                val types = buildList {
                    for (j in 0 until typesArr.length()) {
                        typesArr.optString(j).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
                return NearbyPlace(name = name, types = types, source = "google")
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun queryOsmOverpass(lat: Double, lng: Double): NearbyPlace? {
        var conn: HttpURLConnection? = null
        return try {
            val radius = SEARCH_RADIUS_METERS.toInt()
            val query = "[out:json][timeout:5];(" +
                "node(around:$radius,$lat,$lng)[\"name\"][\"amenity\"];" +
                "node(around:$radius,$lat,$lng)[\"name\"][\"shop\"];" +
                "way(around:$radius,$lat,$lng)[\"name\"][\"amenity\"];" +
                "way(around:$radius,$lat,$lng)[\"name\"][\"shop\"];" +
                ");out center 3;"
            val url = URL("https://overpass-api.de/api/interpreter")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                setRequestProperty("User-Agent", "WalletCaptureAndroid/1.0")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write("data=" + URLEncoder.encode(query, "UTF-8"))
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "OSM Overpass HTTP $code")
                return null
            }

            val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                it.readText()
            }
            val parsed = parseOsmOverpassResponse(responseText)
            if (parsed != null) {
                Log.d(TAG, "OSM Overpass hit: name=${parsed.name} types=${parsed.types}")
            } else {
                Log.d(TAG, "OSM Overpass returned no named POIs")
            }
            parsed
        } catch (e: Exception) {
            Log.w(TAG, "OSM Overpass lookup failed: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    internal fun parseOsmOverpassResponse(jsonText: String): NearbyPlace? {
        return try {
            val root = JSONObject(jsonText)
            val elements = root.optJSONArray("elements") ?: return null
            for (i in 0 until elements.length()) {
                val el = elements.optJSONObject(i) ?: continue
                val tags = el.optJSONObject("tags") ?: continue
                val name = tags.optString("name").trim()
                if (name.isEmpty()) continue
                val types = listOfNotNull(
                    tags.optString("amenity").takeIf { it.isNotBlank() },
                    tags.optString("shop").takeIf { it.isNotBlank() }
                )
                return NearbyPlace(name = name, types = types, source = "osm")
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Maps a resolved [NearbyPlace]'s name and Google/OSM types to one of AppCategories.defaultCategories.
     */
    fun inferCategoryFromPlace(place: NearbyPlace?): String? {
        place ?: return null
        val lowerName = place.name.lowercase(Locale.ROOT)
        val lowerTypes = place.types.map { it.lowercase(Locale.ROOT) }

        return when {
            // Groceries & fresh produce (check before dining so "Buah Segar" -> Groceries)
            lowerTypes.any {
                it in setOf(
                    "supermarket", "grocery_store", "grocery_or_supermarket",
                    "greengrocer", "convenience", "convenience_store", "marketplace",
                    "butcher", "seafood", "farm_shop", "market"
                )
            } || listOf("buah", "sayur", "mart", "supermarket", "swalayan", "pasar", "sembako", "fresh")
                .any { lowerName.contains(it) } -> "Groceries"

            // Coffee & Snacks
            lowerTypes.any {
                it in setOf("cafe", "coffee_shop", "bakery", "ice_cream_shop", "pastry", "tea_house")
            } || listOf("kopi", "coffee", "cafe", "kafe", "boba", "roti", "bakery", "snack", "gelato")
                .any { lowerName.contains(it) } -> "Coffee & Snacks"

            // Dining
            lowerTypes.any {
                it in setOf(
                    "restaurant", "fast_food", "food_court", "meal_takeaway",
                    "meal_delivery", "indonesian_restaurant", "asian_restaurant", "bistro"
                )
            } || listOf(
                "mie", "bakso", "warung", "resto", "restoran", "rumah makan",
                "nasi", "ayam", "sate", "soto", "geprek", "seafood", "kitchen", "dapur"
            ).any { lowerName.contains(it) } -> "Dining"

            // Transport
            lowerTypes.any {
                it in setOf("gas_station", "fuel", "parking", "transit_station", "train_station", "car_wash")
            } || listOf("spbu", "pertamina", "shell", "parkir", "parking", "stasiun")
                .any { lowerName.contains(it) } -> "Transport"

            // Health
            lowerTypes.any {
                it in setOf("pharmacy", "drugstore", "hospital", "clinic", "dentist", "doctor", "chemist")
            } || listOf("apotek", "kimia farma", "klinik", "rs ", "rumah sakit", "dokter", "dental")
                .any { lowerName.contains(it) } -> "Health"

            // Grooming
            lowerTypes.any {
                it in setOf("hair_care", "hairdresser", "beauty_salon", "barber", "spa")
            } || listOf("barber", "salon", "pangkas", "potong rambut", "spa")
                .any { lowerName.contains(it) } -> "Grooming"

            // Entertainment
            lowerTypes.any {
                it in setOf("movie_theater", "cinema", "bowling_alley", "amusement_park", "night_club")
            } || listOf("cinema", "bioskop", "xxi", "cgv", "karaoke")
                .any { lowerName.contains(it) } -> "Entertainment"

            // Shopping
            lowerTypes.any {
                it in setOf(
                    "shopping_mall", "department_store", "clothing_store", "clothes",
                    "shoe_store", "electronics_store", "electronics", "book_store", "books", "hardware"
                )
            } -> "Shopping"

            else -> null
        }
    }
}
