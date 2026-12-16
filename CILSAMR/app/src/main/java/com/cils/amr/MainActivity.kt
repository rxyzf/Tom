package com.cils.amr

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var ipInput: EditText
    private lateinit var portInput: EditText
    private lateinit var vehicleInput: EditText
    private lateinit var status: TextView
    private lateinit var history: TextView
    private val historyLines = ArrayDeque<String>()
    private val prefs by lazy { getSharedPreferences("cils_amr_settings", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(245,247,250)
        window.navigationBarColor = Color.rgb(245,247,250)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val scroll = ScrollView(this).apply { fitsSystemWindows = true }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(28))
            setBackgroundColor(Color.rgb(245,247,250))
        }
        scroll.addView(page)
        setContentView(scroll)

        page.addView(makeText("CILS AMR", 28f, NAVY, true))
        page.addView(makeText("AMR Controller · Variable Operation", 13f, GRAY, false).apply {
            setPadding(0, dp(2), 0, dp(18))
        })

        val config = makeCard()
        page.addView(config, bottomMargin())
        config.addView(makeText("通訊設定", 18f, NAVY, true))
        ipInput = makeField("IP Address", prefs.getString("ip", "") ?: "")
        portInput = makeField("Port", prefs.getString("port", "8900") ?: "8900")
        vehicleInput = makeField("VehicleNo", prefs.getString("vehicle", "") ?: "")
        config.addView(ipInput)
        config.addView(portInput)
        config.addView(vehicleInput)
        config.addView(Button(this).apply {
            text = "儲存通訊設定"
            setOnClickListener { saveSettings() }
        })

        val ops = makeCard()
        page.addView(ops, bottomMargin())
        ops.addView(makeText("控制操作", 18f, NAVY, true))
        ops.addView(makeText("VariableType：REAL    VariableValue：1", 13f, GRAY, false).apply {
            setPadding(0, dp(8), 0, dp(12))
        })
        ops.addView(operationButton("Operationup", Color.rgb(28,128,190)), LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(12) })
        ops.addView(operationButton("Operationdown", Color.rgb(42,145,104)), LinearLayout.LayoutParams(-1, dp(58)))

        val resultCard = makeCard()
        page.addView(resultCard)
        resultCard.addView(makeText("通訊狀態", 18f, NAVY, true))
        status = makeText("尚未送出操作", 14f, GRAY, false).apply { setPadding(0, dp(10), 0, dp(8)) }
        resultCard.addView(status)
        resultCard.addView(makeText("操作紀錄", 15f, NAVY, true))
        history = makeText("尚無紀錄", 12f, DARK, false).apply {
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setBackgroundColor(Color.rgb(248,249,251))
        }
        resultCard.addView(history)
    }

    private fun operationButton(variable: String, color: Int) = Button(this).apply {
        text = variable
        textSize = 18f
        setTextColor(Color.WHITE)
        backgroundTintList = android.content.res.ColorStateList.valueOf(color)
        setOnClickListener { sendOperation(variable, this) }
    }

    private fun saveSettings() {
        prefs.edit().putString("ip", ipInput.text.toString().trim())
            .putString("port", portInput.text.toString().trim())
            .putString("vehicle", vehicleInput.text.toString().trim()).apply()
        setStatus("通訊設定已儲存", GREEN)
        addHistory("設定已儲存：IP=" + ipInput.text + " Port=" + portInput.text + " VehicleNo=" + vehicleInput.text)
    }

    private fun sendOperation(variable: String, button: Button) {
        val host = ipInput.text.toString().trim()
        val port = portInput.text.toString().trim().toIntOrNull()
        val vehicle = vehicleInput.text.toString().trim()
        if (host.isBlank() || port == null || port !in 1..65535 || vehicle.isBlank()) {
            setStatus("請輸入有效 IP、Port 與 VehicleNo", RED)
            return
        }
        prefs.edit().putString("ip", host).putString("port", port.toString()).putString("vehicle", vehicle).apply()
        button.isEnabled = false
        setStatus("送出中：" + variable, BLUE)
        worker.execute {
            var connection: HttpURLConnection? = null
            try {
                val endpoint = URL("http://" + host + ":" + port + "/api/fms/writeVariable")
                connection = (endpoint.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 5000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                val body = JSONObject().apply {
                    put("VehicleNo", vehicle)
                    put("VariableName", variable)
                    put("VariableType", "REAL")
                    put("VariableValue", "1")
                }.toString()
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                val json = try { JSONObject(response) } catch (_: Exception) { JSONObject() }
                val result = json.optBoolean("Result", false)
                val err = json.optString("ErrMsg", "")
                ui.post {
                    if (code in 200..299 && result) {
                        setStatus(variable + "：執行成功（HTTP " + code + "）", GREEN)
                        addHistory(variable + " 成功｜VehicleNo=" + vehicle + "｜REAL=1")
                    } else {
                        val reason = if (err.isNotBlank()) err else if (response.isNotBlank()) response else "HTTP " + code
                        setStatus(variable + "：執行失敗｜" + reason, RED)
                        addHistory(variable + " 失敗｜VehicleNo=" + vehicle + "｜" + reason)
                    }
                    button.isEnabled = true
                }
            } catch (e: Exception) {
                ui.post {
                    setStatus(variable + "：通訊錯誤｜" + (e.message ?: "Unknown"), RED)
                    addHistory(variable + " 通訊錯誤｜VehicleNo=" + vehicle + "｜" + (e.message ?: "Unknown"))
                    button.isEnabled = true
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun addHistory(message: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        historyLines.addFirst(stamp + "  " + message)
        while (historyLines.size > 30) historyLines.removeLast()
        history.text = historyLines.joinToString("\n")
    }

    private fun setStatus(message: String, color: Int) {
        status.text = message
        status.setTextColor(color)
    }

    private fun makeCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        setBackgroundColor(Color.WHITE)
        elevation = dp(2).toFloat()
    }

    private fun makeField(label: String, value: String) = EditText(this).apply {
        hint = label
        setText(value)
        inputType = android.text.InputType.TYPE_CLASS_TEXT
        textSize = 16f
        setSingleLine(true)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) }
    }

    private fun makeText(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun bottomMargin() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    companion object {
        private val NAVY = Color.rgb(20,55,91)
        private val DARK = Color.rgb(45,55,65)
        private val GRAY = Color.rgb(115,125,135)
        private val BLUE = Color.rgb(30,115,190)
        private val GREEN = Color.rgb(35,145,85)
        private val RED = Color.rgb(195,55,55)
    }
}
