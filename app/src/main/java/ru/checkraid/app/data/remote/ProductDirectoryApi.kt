package ru.checkraid.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ProductDirectoryApi {

    suspend fun searchProducts(
        query: String
    ): List<ProductDirectoryItem> = withContext(Dispatchers.IO) {

        require(query.isNotBlank()) {
            "Введите название товара"
        }

        val encodedQuery = URLEncoder.encode(
            query.trim(),
            "UTF-8"
        )

        val url = URL(
            "https://world.openfoodfacts.org/cgi/search.pl" +
                    "?search_terms=$encodedQuery" +
                    "&search_simple=1" +
                    "&action=process" +
                    "&json=1" +
                    "&page_size=20"
        )

        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10000
            connection.readTimeout = 10000

            connection.setRequestProperty(
                "User-Agent",
                "RaidControl/1.0 (https://github.com/zthxoi/RaidControl)"
            )

            connection.setRequestProperty(
                "Accept",
                "application/json"
            )

            val responseCode = connection.responseCode

            val stream = if (responseCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val responseText = stream
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()

            if (responseCode !in 200..299) {
                throw IOException("Ошибка сервера: $responseCode")
            }

            val productsArray = JSONObject(responseText)
                .optJSONArray("products")
                ?: return@withContext emptyList()

            buildList {

                for (i in 0 until productsArray.length()) {

                    val product = productsArray.optJSONObject(i)
                        ?: continue

                    val name = product
                        .optString("product_name")
                        .trim()

                    if (name.isBlank() || name.equals("null", true)) {
                        continue
                    }

                    val brands = product
                        .optString("brands", "")
                        .trim()
                        .takeUnless { it.equals("null", true) }
                        .orEmpty()

                    val barcode = product
                        .optString("code", "")
                        .trim()
                        .takeUnless { it.equals("null", true) }
                        .orEmpty()

                    add(
                        ProductDirectoryItem(
                            name = name,
                            brands = brands,
                            barcode = barcode
                        )
                    )
                }
            }.distinctBy {
                "${it.name.lowercase()}|${it.brands.lowercase()}"
            }

        } finally {
            connection.disconnect()
        }
    }
}