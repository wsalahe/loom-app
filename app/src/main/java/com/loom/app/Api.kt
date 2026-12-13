package com.loom.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Api {
    var base: String = "https://loomapp.us.ci"
    var cookie: String? = null

    fun get(path: String) = call(path, "GET", null)
    fun post(path: String, body: JSONObject) = call(path, "POST", body)

    private fun call(path: String, method: String, body: JSONObject?): JSONObject {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(base + path).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "LoomAndroid/1.0")
            cookie?.let { conn.setRequestProperty("Cookie", it) }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Origin", base)
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            conn.headerFields["Set-Cookie"]?.firstOrNull()?.let { cookie = it.substringBefore(";") }
            val obj = if (text.trimStart().startsWith("{")) JSONObject(text)
            else JSONObject().put("ok", false).put("error", "network error ($code)")
            obj.put("_status", code)
            obj
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "network error").put("_status", 0)
        } finally {
            conn?.disconnect()
        }
    }
}
