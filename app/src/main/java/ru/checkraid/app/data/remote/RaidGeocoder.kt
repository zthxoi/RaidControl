package ru.checkraid.app.data.remote

import android.content.Context
import android.util.Log

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

import org.json.JSONArray
import org.json.JSONObject

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class RaidCoordinates(
    val latitude: Double,
    val longitude: Double
)

object RaidGeocoder {

    private const val TAG = "RaidGeocoder"

    private const val PREFS_NAME = "raid_map_cache"

    suspend fun findCoordinates(
        context: Context,
        address: String
    ): RaidCoordinates? = withContext(Dispatchers.IO) {

        val cleanAddress = address.trim()

        if (cleanAddress.isBlank()) {
            return@withContext null
        }

        val preferences = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val cacheKey = cleanAddress
            .lowercase(Locale.ROOT)
            .replace('ё', 'е')

        val cached = preferences.getString(cacheKey, null)

        // Удаляем старую запись о неудачном поиске.
        if (cached == "NOT_FOUND") {
            preferences.edit()
                .remove(cacheKey)
                .apply()
        }

        // Используем только корректные сохранённые координаты.
        if (cached != null && cached != "NOT_FOUND") {
            val parts = cached.split(",")

            if (parts.size == 2) {
                val lat = parts[0].toDoubleOrNull()
                val lon = parts[1].toDoubleOrNull()

                if (isValid(lat, lon)) {
                    return@withContext RaidCoordinates(
                        latitude = lat!!,
                        longitude = lon!!
                    )
                }
            }
        }

        val encodedAddress = URLEncoder.encode(
            cleanAddress,
            "UTF-8"
        )

        // Сначала пробуем Photon.
        val photonUrl =
            "https://photon.komoot.io/api/" +
                    "?q=$encodedAddress&limit=5&lang=ru"

        val photonResult = try {
            val response = request(photonUrl)

            if (response != null) {
                val features = JSONObject(response)
                    .optJSONArray("features")

                val coordinates = features
                    ?.optJSONObject(0)
                    ?.optJSONObject("geometry")
                    ?.optJSONArray("coordinates")

                if (coordinates != null && coordinates.length() >= 2) {
                    val lon = coordinates.optDouble(0)
                    val lat = coordinates.optDouble(1)

                    if (isValid(lat, lon)) {
                        RaidCoordinates(lat, lon)
                    } else {
                        null
                    }
                } else {
                    Log.w(TAG, "Photon: адрес не найден")
                    null
                }
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Photon error", e)
            null
        }

        if (photonResult != null) {
            saveCoordinates(preferences, cacheKey, photonResult)
            return@withContext photonResult
        }

        // Запасной сервис. Соблюдаем интервал перед запросом.
        delay(1100)

        val nominatimUrl =
            "https://nominatim.openstreetmap.org/search" +
                    "?format=jsonv2&limit=1&accept-language=ru" +
                    "&q=$encodedAddress"

        val nominatimResult = try {
            val response = request(nominatimUrl)

            if (response != null) {
                val results = JSONArray(response)
                val first = results.optJSONObject(0)

                if (first != null) {
                    val lat = first.optString("lat").toDoubleOrNull()
                    val lon = first.optString("lon").toDoubleOrNull()

                    if (isValid(lat, lon)) {
                        RaidCoordinates(
                            latitude = lat!!,
                            longitude = lon!!
                        )
                    } else {
                        null
                    }
                } else {
                    Log.w(TAG, "Nominatim: адрес не найден")
                    null
                }
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Nominatim error", e)
            null
        }

        if (nominatimResult != null) {
            saveCoordinates(preferences, cacheKey, nominatimResult)
            return@withContext nominatimResult
        }

        Log.w(TAG, "Не удалось определить координаты: $cleanAddress")

        // Не сохраняем отрицательный результат!
        null
    }

    private fun request(urlString: String): String? {
        var connection: HttpURLConnection? = null

        return try {
            connection = URL(urlString)
                .openConnection() as HttpURLConnection

            connection.requestMethod = "GET"
            connection.connectTimeout = 12000
            connection.readTimeout = 12000

            connection.setRequestProperty(
                "User-Agent",
                "RaidControl/1.0 (Android application)"
            )

            connection.setRequestProperty(
                "Accept",
                "application/json"
            )

            connection.setRequestProperty(
                "Accept-Language",
                "ru"
            )

            val code = connection.responseCode

            if (code !in 200..299) {
                Log.w(TAG, "HTTP error: $code, URL: $urlString")
                null
            } else {
                connection.inputStream
                    .bufferedReader()
                    .use { it.readText() }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Request failed: $urlString", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun isValid(
        latitude: Double?,
        longitude: Double?
    ): Boolean {
        return latitude != null &&
                longitude != null &&
                latitude.isFinite() &&
                longitude.isFinite() &&
                latitude in -90.0..90.0 &&
                longitude in -180.0..180.0
    }

    private fun saveCoordinates(
        preferences: android.content.SharedPreferences,
        key: String,
        coordinates: RaidCoordinates
    ) {
        preferences.edit()
            .putString(
                key,
                "${coordinates.latitude},${coordinates.longitude}"
            )
            .apply()

        Log.d(
            TAG,
            "Coordinates saved: ${coordinates.latitude}, ${coordinates.longitude}"
        )
    }
}