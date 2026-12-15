package com.cils.modbustcpreader

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.view.Gravity
import android.view.View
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

    private var socket: Socket? = null
    private var input: BufferedInputStream? = null
    private var output: BufferedOutputStream? = null
    private var pollingTask: ScheduledFuture<*>? = null

    private lateinit var ipInput: EditText
    private lateinit var unitInput: EditText
    private lateinit var portInput: EditText
    private lateinit var statusText: TextView
    private lateinit var connectButton: Button
    private lateinit var readButton: Button
    private lateinit var autoCheck: CheckBox
    private lateinit var valueViews: List<TextView>
    private lateinit var rawText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        updateConnectionUi(false, "Disconnected")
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

        page.addView(label("MODBUS TCP READER", 23f, Color.rgb(16, 36, 58), true))
        page.addView(label("FC03 · Holding Registers · Address 0–2", 13f, Color.DKGRAY, false).also {
            it.setPadding(0, dp(5), 0, dp(18))
        })

        page.addView(sectionTitle("Connection"))
        ipInput = edit("Device IP Address", "192.168.1.100").also { page.addView(it) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        unitInput = edit("Slave ID", "1")
        unitInput.layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply {
            marginEnd = dp(8)
        }
        row.addView(unitInput)
        portInput = edit("TCP Port", "502").apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(52)).apply {
                bottomMargin = dp(8)
            }
        }
        row.addView(portInput)
        page.addView(row)

        statusText = label("Disconnected", 14f, Color.RED, true).also {
            it.setPadding(0, dp(14), 0, dp(10))
            page.addView(it)
        }
        connectButton = Button(this).apply {
            text = "CONNECT"
            setOnClickListener { if (socket?.isConnected == true && socket?.isClosed == false) disconnect() else connect() }
        }
        page.addView(connectButton, matchWrap())

        page.addView(sectionTitle("Register Monitor"))
        val values = mutableListOf<TextView>()
        for (address in 0..2) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setBackgroundColor(Color.WHITE)
                elevation = dp(1).toFloat()
            }
            val heading = TextView(this).apply {
                text = "REGISTER ADDRESS $address"
                textSize = 12f
                setTextColor(Color.GRAY)
            }
            val value = TextView(this).apply {
                text = "—"
                textSize = 30f
                setTextColor(Color.rgb(20, 105, 75))
                setPadding(0, dp(4), 0, 0)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            card.addView(heading)
            card.addView(value)
            val lp = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            page.addView(card, lp)
            values.add(value)
        }
        valueViews = values

        readButton = Button(this).apply {
            text = "READ NOW"
            isEnabled = false
            setOnClickListener { readOnce() }
        }
        page.addView(readButton, matchWrap())

        autoCheck = CheckBox(this).apply {
            text = "Auto polling (1 second)"
            textSize = 15f
            setTextColor(Color.rgb(35, 55, 75))
            isEnabled = false
            setOnCheckedChangeListener { _, checked -> if (checked) startPolling() else stopPolling() }
        }
        page.addView(autoCheck)

        page.addView(sectionTitle("Communication Log"))
        rawText = TextView(this).apply {
            text = "Waiting for connection..."
            textSize = 12f
            setTextColor(Color.DKGRAY)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.WHITE)
        }
        page.addView(rawText, matchWrap())
    }

    private fun connect() {
        val host = ipInput.text.toString().trim()
        val unit = unitInput.text.toString().toIntOrNull()
        val port = portInput.text.toString().toIntOrNull()
        if (host.isBlank() || unit == null || unit !in 0..255 || port == null || port !in 1..65535) {
            setStatus("Enter a valid IP, Slave ID (0–255), and Port (1–65535)", false)
            return
        }
        connectButton.isEnabled = false
        setStatus("Connecting to $host:$port ...", false)
        executor.execute {
            try {
                closeSocket()
                val s = Socket()
                s.tcpNoDelay = true
                s.soTimeout = 2500
                s.connect(InetSocketAddress(host, port), 3000)
                socket = s
                input = BufferedInputStream(s.getInputStream())
                output = BufferedOutputStream(s.getOutputStream())
                mainHandler.post {
                    updateConnectionUi(true, "Connected · $host:$port")
                    appendLog("TCP connection established")
                }
                val initialRegs = readRegisters(unit)
                mainHandler.post {
                    initialRegs.forEachIndexed { index, value -> valueViews[index].text = value.toString() }
                    appendLog("Initial FC03 read · ${initialRegs.joinToString(", ")}")
                }
            } catch (e: Exception) {
                closeSocket()
                mainHandler.post {
                    updateConnectionUi(false, "Connection failed: ${e.message ?: "Unknown error"}")
                    appendLog("ERROR: ${e.message}")
                }
            }
        }
    }

    private fun disconnect() {
        stopPolling()
        executor.execute {
            closeSocket()
            mainHandler.post {
                updateConnectionUi(false, "Disconnected")
                appendLog("Connection closed")
            }
        }
    }

    private fun readOnce() {
        val unit = unitInput.text.toString().toIntOrNull() ?: 1
        readButton.isEnabled = false
        executor.execute {
            try {
                val regs = readRegisters(unit)
                mainHandler.post {
                    regs.forEachIndexed { index, value -> valueViews[index].text = value.toString() }
                    appendLog("FC03 OK · Address 0–2 · ${regs.joinToString(", ")}")
                    readButton.isEnabled = socket?.isConnected == true
                }
            } catch (e: Exception) {
                mainHandler.post {
                    appendLog("READ ERROR: ${e.message}")
                    setStatus("Read error: ${e.message}", false)
                    readButton.isEnabled = socket?.isConnected == true
                }
            }
        }
    }

    private fun startPolling() {
        stopPolling()
        val unit = unitInput.text.toString().toIntOrNull() ?: 1
        pollingTask = executor.scheduleWithFixedDelay({
            try {
                val regs = readRegisters(unit)
                mainHandler.post {
                    regs.forEachIndexed { index, value -> valueViews[index].text = value.toString() }
                    appendLog("Auto read · ${regs.joinToString(", ")}")
                }
            } catch (e: Exception) {
                mainHandler.post {
                    appendLog("POLL ERROR: ${e.message}")
                    setStatus("Polling error: ${e.message}", false)
                    autoCheck.isChecked = false
                }
                stopPolling()
            }
        }, 0, 1, TimeUnit.SECONDS)
    }

    private fun stopPolling() {
        pollingTask?.cancel(true)
        pollingTask = null
    }

    // Modbus TCP: FC03, start address 0, quantity 3.
    private fun readRegisters(unitId: Int): IntArray {
        val ins = input ?: throw IllegalStateException("Not connected")
        val outs = output ?: throw IllegalStateException("Not connected")
        val s = socket ?: throw IllegalStateException("Not connected")
        if (s.isClosed || !s.isConnected) throw IllegalStateException("Socket disconnected")

        val tx = txCounter.getAndIncrement() and 0xFFFF
        val request = byteArrayOf(
            (tx shr 8).toByte(), tx.toByte(),
            0, 0, 0, 6,
            unitId.toByte(),
            3,
            0, 0,       // Start address = 0
            0, 3        // Quantity = 3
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
        if (pdu.size < 2 || (pdu[1].toInt() and 0xFF) != 6 || pdu.size != 8) {
            throw IllegalStateException("Expected 3 registers (6 data bytes)")
        }
        return intArrayOf(u16(pdu, 2), u16(pdu, 4), u16(pdu, 6))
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

    private fun closeSocket() {
        try { input?.close() } catch (_: Exception) {}
        try { output?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        input = null
        output = null
        socket = null
    }

    private fun updateConnectionUi(connected: Boolean, message: String) {
        statusText.text = message
        statusText.setTextColor(if (connected) Color.rgb(20, 135, 80) else Color.RED)
        connectButton.text = if (connected) "DISCONNECT" else "CONNECT"
        connectButton.isEnabled = true
        readButton.isEnabled = connected
        autoCheck.isEnabled = connected
        if (!connected) {
            autoCheck.isChecked = false
            valueViews.forEach { it.text = "—" }
        }
    }

    private fun setStatus(message: String, connected: Boolean) {
        mainHandler.post {
            statusText.text = message
            statusText.setTextColor(if (connected) Color.rgb(20, 135, 80) else Color.RED)
        }
    }

    private fun appendLog(message: String) {
        rawText.text = "${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())}  $message\n" + rawText.text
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

    private fun edit(hintText: String, value: String) = EditText(this).apply {
        hint = hintText
        setText(value)
        textSize = 16f
        isSingleLine = true
        inputType = android.text.InputType.TYPE_CLASS_TEXT
        setPadding(dp(12), 0, dp(12), 0)
        setBackgroundColor(Color.WHITE)
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2).apply {
        bottomMargin = dp(8)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        stopPolling()
        executor.shutdownNow()
        closeSocket()
        super.onDestroy()
    }
}
