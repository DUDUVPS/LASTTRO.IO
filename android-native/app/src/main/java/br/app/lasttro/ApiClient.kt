package br.app.lasttro

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val BASE_URL = "https://www.lasttro.app.br"

class ApiException(val status: Int, message: String) : Exception(message)

object ApiClient {
    fun get(path: String, token: String? = null): JSONObject = request("GET", path, token)

    fun post(path: String, body: JSONObject, token: String? = null): JSONObject =
        request("POST", path, token, body)

    fun put(path: String, body: JSONObject, token: String): JSONObject =
        request("PUT", path, token, body)

    fun delete(path: String, token: String) {
        request("DELETE", path, token)
    }

    private fun request(method: String, path: String, token: String?, body: JSONObject? = null): JSONObject {
        require(path.startsWith('/'))
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val response = if (raw.isBlank()) JSONObject() else JSONObject(raw)
            if (status !in 200..299) throw ApiException(status, response.optString("error", "Falha na conexao."))
            return response
        } finally {
            connection.disconnect()
        }
    }

    fun loginUrl(challenge: String): String = "$BASE_URL/api/auth/google?mobile=1&challenge=$challenge"
}
