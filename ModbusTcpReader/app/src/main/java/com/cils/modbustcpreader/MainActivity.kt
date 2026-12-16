package com.cils.modbustcpreader

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.view.WindowInsets
import android.text.Editable
import android.text.TextWatcher
import android.graphics.Color
import android.widget.*
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : Activity() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val txCounter = AtomicInteger(1)

    private var pollingTask: ScheduledFuture<*>? = null
    private var isReading = false
    private var lastRawValues: IntArray? = null
    private var zeroOffsets: IntArray? = null
    private var logCount = 0

    private lateinit var ipInput: EditText
    private lateinit var unitInput: EditText
    private lateinit var portInput: EditText
    private lateinit var intervalInput: EditText
    private lateinit var statusText: TextView
    private lateinit var readButton: Button
    private lateinit var zeroButton: Button
    private lateinit var autoCheck: CheckBox
    private lateinit var valueViews: List<TextView>
    private lateinit var statusViews: List<TextView>
    private lateinit var zeroInfoText: TextView
    private lateinit var rawText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        setStatus("Ready · Each read opens and closes its own TCP connection", true)
    }

    private fun buildUi() {
        val scroll = ScrollView(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(24))
            setBackgroundColor(Color.rgb(245, 247, 250))
        }
        scroll.addView(page)
        setContentView(scroll)
        // Android 15 edge-to-edge: keep the title below the status/navigation overlay.
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val topInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.statusBars()).top
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop
            }
            page.setPadding(dp(20), dp(20) + topInset, dp(20), dp(24))
            insets
        }
        scroll.requestApplyInsets()
        val prefs = getSharedPreferences("connection_settings", MODE_PRIVATE)

        page.addView(label("MODBUS TCP READER", 23f, Color.rgb(16, 36, 58), true))
        page.addView(label("FC03 · Holding Registers · Address 0–2", 13f, Color.DKGRAY, false).also {
            it.setPadding(0, dp(5), 0, dp(18))
        })

        page.addView(sectionTitle("Connection"))
        ipInput = edit("Device IP Address", prefs.getString("ip", "192.168.1.100") ?: "192.168.1.100", android.text.InputType.TYPE_CLASS_TEXT)
        page.addView(ipInput)

        val connectionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        unitInput = edit("Slave ID", prefs.getString("unit", "1") ?: "1", android.text.InputType.TYPE_CLASS_NUMBER).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(8) }
        }
        portInput = edit("TCP Port", prefs.getString("port", "502") ?: "502", android.text.InputType.TYPE_CLASS_NUMBER).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
        }
        connectionRow.addView(unitInput)
        connectionRow.addView(portInput)
        page.addView(connectionRow)

        val intervalRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        intervalInput = edit("Polling interval (seconds)", prefs.getString("interval", "5") ?: "5", android.text.InputType.TYPE_CLASS_NUMBER).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
        }
        intervalRow.addView(intervalInput)
        bindPreference(ipInput, "ip")
        bindPreference(unitInput, "unit")
        bindPreference(portInput, "port")
        bindPreference(intervalInput, "interval")
        intervalRow.addView(label("Min. 5 sec", 13f, Color.DKGRAY, false).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(dp(12), 0, dp(8), 0)
        })
        page.addView(intervalRow)

        statusText = label("Ready", 14f, Color.rgb(20, 135, 80), true).also {
            it.setPadding(0, dp(14), 0, dp(10))
            page.addView(it)
        }

        page.addView(sectionTitle("Register Monitor"))
        val values = mutableListOf<TextView>()
        val states = mutableListOf<TextView>()
        for (address in 0..2) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setBackgroundColor(Color.WHITE)
                elevation = dp(1).toFloat()
            }
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            header.addView(label("REGISTER ADDRESS $address", 12f, Color.GRAY, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            val state = label("WAIT", 12f, Color.GRAY, true).apply {
                gravity = android.view.Gravity.END
            }
            header.addView(state)
            card.addView(header)
            val value = label("—", 30f, Color.GRAY, true).apply {
                setPadding(0, dp(4), 0, 0)
            }
            card.addView(value)
            val lp = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            page.addView(card, lp)
            values.add(value)
            states.add(state)
        }
        valueViews = values
        statusViews = states

        zeroInfoText = label("Zero offset: not set", 12f, Color.DKGRAY, false).also {
            it.setPadding(0, dp(2), 0, dp(8))
            page.addView(it)
        }

        val buttonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        readButton = Button(this).apply {
            text = "READ NOW"
            setOnClickListener { readOnce() }
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }
        }
        zeroButton = Button(this).apply {
            text = "ZERO"
            isEnabled = false
            setOnClickListener { setZero() }
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        buttonRow.addView(readButton)
        buttonRow.addView(zeroButton)
        page.addView(buttonRow)

        autoCheck = CheckBox(this).apply {
            text = "Auto polling"
            textSize = 15f
            setTextColor(Color.rgb(35, 55, 75))
            setOnCheckedChangeListener { _, checked ->
                if (checked) startPolling() else stopPolling()
            }
        }
        page.addView(autoCheck)

        page.addView(sectionTitle("Communication Log"))
        rawText = TextView(this).apply {
            text = "No communication yet."
            textSize = 12f
            setTextColor(Color.DKGRAY)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.WHITE)
        }
        page.addView(rawText, matchWrap())
    }

    private fun readOnce() {
        if (isReading) return
        val settings = readSettings() ?: return
        isReading = true
        readButton.isEnabled = false
        statusText.text = "Connecting to ${settings.host}:${settings.port} ..."
        statusText.setTextColor(Color.rgb(35, 90, 160))

        executor.execute {
            var s: Socket? = null
            try {
                s = Socket()
                s.tcpNoDelay = true
                s.soTimeout = 2500
                s.connect(InetSocketAddress(settings.host, settings.port), 3000)
                val regs = readRegisters(s, settings.unitId)
                try { s.close() } catch (_: Exception) {}
                s = null

                mainHandler.post {
                    lastRawValues = regs
                    renderValues(regs)
                    setStatus("Read OK · TCP connection closed", true)
                    appendLog("FC03 OK · raw: ${regs.joinToString(", ")} · TCP closed")
                    isReading = false
                    readButton.isEnabled = true
                    zeroButton.isEnabled = true
                }
            } catch (e: Exception) {
                try { s?.close() } catch (_: Exception) {}
                mainHandler.post {
                    setStatus("Read failed: ${e.message ?: "Unknown error"}", false)
                    appendLog("READ ERROR · ${e.message} · TCP closed")
                    isReading = false
                    readButton.isEnabled = true
                }
            }
        }
    }

    private data class ConnectionSettings(val host: String, val port: Int, val unitId: Int, val intervalSeconds: Int)

    private fun readSettings(): ConnectionSettings? {
        val host = ipInput.text.toString().trim()
        val port = portInput.text.toString().toIntOrNull()
        val unit = unitInput.text.toString().toIntOrNull()
        val interval = intervalInput.text.toString().toIntOrNull()
        if (host.isBlank() || port == null || port !in 1..65535 ||
            unit == null || unit !in 0..255 || interval == null || interval < 5) {
            setStatus("Check IP, Port (1–65535), Slave ID (0–255), and interval (minimum 5 sec)", false)
            return null
        }
        return ConnectionSettings(host, port, unit, interval)
    }

    private fun startPolling() {
        val settings = readSettings()
        if (settings == null) {
            autoCheck.isChecked = false
            return
        }
        stopPolling()
        appendLog("Auto polling started · every ${settings.intervalSeconds} sec")
        readOnce()
        pollingTask = executor.scheduleWithFixedDelay({
            mainHandler.post {
                if (autoCheck.isChecked) readOnce()
            }
        }, settings.intervalSeconds.toLong(), settings.intervalSeconds.toLong(), TimeUnit.SECONDS)
    }

    private fun stopPolling() {
        pollingTask?.cancel(false)
        pollingTask = null
        appendLog("Auto polling stopped")
    }

    private fun setZero() {
        val current = lastRawValues ?: run {
            setStatus("Read data first, then press ZERO", false)
            return
        }
        zeroOffsets = current.copyOfRange(0, 3)
        renderValues(current)
        zeroInfoText.text = "Zero offset: ${zeroOffsets!!.joinToString(" / ")}"
        appendLog("ZERO set · offset: ${zeroOffsets!!.joinToString(", ")}")
        setStatus("Zero reference captured", true)
    }

    private fun renderValues(raw: IntArray) {
        if (raw.size < 6) return
        val offsets = zeroOffsets
        for (index in 0..2) {
            val displayed = if (offsets != null) raw[index] - offsets[index] else raw[index]
            val isOk = raw[index + 3] == 1
            val stateColor = if (isOk) Color.rgb(20, 150, 80) else Color.RED

            valueViews[index].text = displayed.toString()
            valueViews[index].setTextColor(stateColor)
            statusViews[index].text = if (isOk) "OK" else "NG"
            statusViews[index].setTextColor(stateColor)
        }
    }

    // Each request creates a new TCP socket, reads FC03 address 0 quantity 6, then caller closes it.
    private fun readRegisters(s: Socket, unitId: Int): IntArray {
        val ins = BufferedInputStream(s.getInputStream())
        val outs = BufferedOutputStream(s.getOutputStream())
        val tx = txCounter.getAndIncrement() and 0xFFFF
        val request = byteArrayOf(
            (tx shr 8).toByte(), tx.toByte(),
            0, 0, 0, 6,
            unitId.toByte(),
            3,
            0, 0,
            0, 6
        )
        outs.write(request)
        outs.flush()

        val header = ByteArray(7)
        readFully(ins, header)
        val responseTx = u16(header, 0)
        val protocol = u16(header, 2)
        val length = u16(header, 4)
        val responseUnit = header[6].toInt() and 0xFF
        if (responseTx != tx) throw IllegalStateException("Transaction ID mismatch")
        if (protocol != 0) throw IllegalStateException("Invalid Protocol ID")
        if (responseUnit != unitId) throw IllegalStateException("Slave ID mismatch")
        if (length !in 2..254) throw IllegalStateException("Invalid response length: $length")

        val pdu = ByteArray(length - 1)
        readFully(ins, pdu)
        val function = pdu[0].toInt() and 0xFF
        if (function == 0x83) {
            val exceptionCode = if (pdu.size > 1) pdu[1].toInt() and 0xFF else -1
            throw IllegalStateException("Modbus exception code: $exceptionCode")
        }
        if (function != 3) throw IllegalStateException("Unexpected function code: $function")
        if (pdu.size != 14 || (pdu[1].toInt() and 0xFF) != 12) {
            throw IllegalStateException("Expected 6 registers (12 data bytes)")
        }
        return intArrayOf(
            u16(pdu, 2), u16(pdu, 4), u16(pdu, 6),
            u16(pdu, 8), u16(pdu, 10), u16(pdu, 12)
        )
    }

    private fun readFully(stream: BufferedInputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val count = stream.read(buffer, offset, buffer.size - offset)
            if (count < 0) throw IllegalStateException("Connection closed by device")
            offset += count
        }
    }

    private fun u16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun setStatus(message: String, success: Boolean) {
        statusText.text = message
        statusText.setTextColor(if (success) Color.rgb(20, 135, 80) else Color.RED)
    }

    private fun appendLog(message: String) {
        // Keep at most 30 entries; when full, clear the log and start a fresh batch.
        if (logCount >= 30) {
            rawText.text = ""
            logCount = 0
        }
        val timestamp = java.text.SimpleDateFormat(
            "HH:mm:ss", java.util.Locale.getDefault()
        ).format(java.util.Date())
        val previous = if (logCount == 0) "" else rawText.text.toString()
        rawText.text = "$timestamp  $message\\n$previous"
        logCount++
    }

    private fun sectionTitle(text: String) = label(text, 17f, Color.rgb(16, 36, 58), true).also {
        it.setPadding(0, dp(18), 0, dp(10))
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private fun edit(hintText: String, value: String, inputTypeValue: Int) = EditText(this).apply {
        hint = hintText
        setText(value)
        textSize = 16f
        isSingleLine = true
        inputType = inputTypeValue
        setPadding(dp(12), 0, dp(12), 0)
        setBackgroundColor(Color.WHITE)
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) }
    }

    private fun bindPreference(input: EditText, key: String) {
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                getSharedPreferences("connection_settings", MODE_PRIVATE)
                    .edit().putString(key, s?.toString().orEmpty()).apply()
            }
        })
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2).apply {
        bottomMargin = dp(8)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    // Handle rotation without recreating Activity, so readings, ZERO and polling stay alive.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }

    override fun onDestroy() {
        stopPolling()
        executor.shutdownNow()
        super.onDestroy()
    }
}
