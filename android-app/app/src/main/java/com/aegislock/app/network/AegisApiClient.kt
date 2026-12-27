package com.aegislock.app.network

import com.aegislock.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object AegisApiClient {
    @Volatile
    private var overrideApiBase: String? = null
    @Volatile
    private var overrideDeviceId: String? = null

    private val baseUrl: String get() = overrideApiBase ?: BuildConfig.AEGIS_API_BASE
    private val deviceId: String get() = overrideDeviceId ?: BuildConfig.AEGIS_DEVICE_ID

    fun configure(apiBase: String, deviceId: String) {
        overrideApiBase = apiBase.trim().trimEnd('/')
        overrideDeviceId = deviceId.trim()
    }

    suspend fun pushTelemetry(
        lat: Double,
        lng: Double,
        accuracy: Float,
        speed: Float,
        battery: Int,
        networkType: String,
        simPresent: Boolean,
        deviceName: String? = null,
        deviceModel: String? = null,
    ): JSONObject? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("lat", lat)
            put("lng", lng)
            put("accuracy", accuracy)
            put("speed", speed)
            put("battery", battery)
            put("networkType", networkType)
            put("simPresent", simPresent)
            put("source", "Android FusedLocation")
            if (!deviceName.isNullOrBlank()) put("deviceName", deviceName)
            if (!deviceModel.isNullOrBlank()) put("deviceModel", deviceModel)
        }
        postJson("$baseUrl/devices/$deviceId/telemetry", body)
    }

    suspend fun sendEvent(type: String, severity: String, title: String, detail: String): JSONObject? =
        withContext(Dispatchers.IO) {
            val body = JSONObject().apply {
                put("type", type)
                put("severity", severity)
                put("title", title)
                put("detail", detail)
            }
            postJson("$baseUrl/devices/$deviceId/events", body)
        }

    suspend fun sendCommand(type: String, params: JSONObject = JSONObject()): JSONObject? =
        withContext(Dispatchers.IO) {
            val body = JSONObject().apply {
                put("type", type)
                put("params", params)
            }
            postJson("$baseUrl/devices/$deviceId/commands", body)
        }

    suspend fun fetchDeviceState(): JSONObject? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("$baseUrl/devices/$deviceId").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 15000
            }
            conn.inputStream.bufferedReader().use { JSONObject(it.readText()).optJSONObject("device") }
        }.getOrNull()
    }

    private fun postJson(urlStr: String, body: JSONObject): JSONObject? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
        conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }
    }.getOrNull()
}
