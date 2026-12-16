package com.cils.modbustester

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.*
import java.io.*
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : Activity() {
    private val pool = Executors.newFixedThreadPool(4)
    private val ui = Handler(Looper.getMainLooper())
    private val tx = AtomicInteger(1)
    private lateinit var log: TextView
    private val logs = ArrayDeque<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(28))
            setBackgroundColor(Color.rgb(245,247,250))
        }
        scroll.addView(page); setContentView(scroll)
        page.addView(label("CiLS MODBUS TESTER",23f,NAVY,true))
        page.addView(label("FC06 Write Single Register  |  FC03 Read Holding Registers",12f,GRAY,false))
        page.addView(label("四組獨立設備設定 · 每組獨立寫入 / 讀取",13f,DARK,true).apply { setPadding(0,dp(10),0,dp(12)) })

        for (device in 1..4) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12),dp(12),dp(12),dp(12))
                setBackgroundColor(Color.WHITE); elevation = dp(2).toFloat()
            }
            page.addView(card, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(14) })
            card.addView(label("DEVICE " + device,17f,NAVY,true))
            val pref = getSharedPreferences("device_" + device, MODE_PRIVATE)
            val ip = edit("IP Address",pref.getString("ip","") ?: "",InputType.TYPE_CLASS_TEXT)
            val port = edit("Port",pref.getString("port","502") ?: "502",InputType.TYPE_CLASS_NUMBER)
            val conn = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
            ip.layoutParams=LinearLayout.LayoutParams(0,dp(48),1.3f).apply { marginEnd=dp(6) }
            port.layoutParams=LinearLayout.LayoutParams(0,dp(48),1f)
            conn.addView(ip); conn.addView(port); card.addView(conn)
            save(ip,pref,"ip"); save(port,pref,"port")

            val writeInputs = mutableListOf<Pair<EditText,EditText>>()
            for (r in 0..1) {
                val line=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
                val addr=edit("Address",if(r==0) "0" else "1",InputType.TYPE_CLASS_NUMBER)
                val value=edit("Value",if(r==0) "1" else "0",InputType.TYPE_CLASS_NUMBER)
                val write=Button(this).apply {
                    text="●"; textSize=15f; setTextColor(Color.WHITE)
                    backgroundTintList=android.content.res.ColorStateList.valueOf(MIDGRAY)
                    setOnClickListener { doWrite(device,ip,port,addr,value,this) }
                }
                addr.layoutParams=LinearLayout.LayoutParams(0,dp(48),1.2f).apply { marginEnd=dp(6) }
                value.layoutParams=LinearLayout.LayoutParams(0,dp(48),1f).apply { marginEnd=dp(6) }
                write.layoutParams=LinearLayout.LayoutParams(dp(48),dp(48))
                line.addView(addr); line.addView(value); line.addView(write)
                card.addView(line,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(6) })
                writeInputs.add(addr to value)
            }

            val lamps=mutableListOf<TextView>()
            val lampRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER; setPadding(0,dp(12),0,dp(4)) }
            for (address in listOf(0,1,2,3,16,17,18,19)) {
                val cell=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=android.view.Gravity.CENTER; layoutParams=LinearLayout.LayoutParams(0,-2,1f) }
                val dot=label("●",23f,RED,true); lamps.add(dot)
                cell.addView(dot); cell.addView(label(address.toString(),12f,DARK,false)); lampRow.addView(cell)
            }
            card.addView(lampRow)
            val bottom=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL }
            val status=label("尚未讀取",12f,GRAY,false)
            status.layoutParams=LinearLayout.LayoutParams(0,-2,1f)
            val read=Button(this).apply {
                text="READ"; setTextColor(Color.WHITE)
                backgroundTintList=android.content.res.ColorStateList.valueOf(MIDGRAY)
                setOnClickListener { doRead(device,ip,port,lamps,status,this) }
            }
            bottom.addView(status); bottom.addView(read); card.addView(bottom)
        }
        page.addView(label("燈號：綠燈 = 1　灰燈 = 0　紅燈 = 非 0/1、無資料或通訊失敗",12f,DARK,false).apply { setPadding(0,0,0,dp(10)) })
        page.addView(label("COMMUNICATION LOG",15f,NAVY,true).apply { setPadding(0,dp(8),0,dp(6)) })
        log=label("尚無通訊紀錄",11f,DARK,false).apply { setPadding(dp(10),dp(10),dp(10),dp(10)); setBackgroundColor(Color.WHITE) }
        page.addView(log)
    }

    private fun doWrite(n:Int,ip:EditText,port:EditText,address:EditText,value:EditText,button:Button) {
        val host=ip.text.toString().trim(); val p=port.text.toString().toIntOrNull()
        val a=address.text.toString().toIntOrNull(); val v=value.text.toString().toIntOrNull()
        if(host.isBlank() || p==null || p !in 1..65535 || a==null || a !in 0..65535 || v==null || v !in 0..65535) {
            addLog("設備 "+n+"：請確認 IP / Port / Address / Value"); return
        }
        button.isEnabled=false
        pool.execute {
            try { writeRegister(host,p,a,v); ui.post { addLog("設備 "+n+"：FC06 寫入成功，Address="+a+" Value="+v); button.isEnabled=true } }
            catch(e:Exception) { ui.post { addLog("設備 "+n+"：FC06 寫入失敗："+(e.message ?: "Unknown")); button.isEnabled=true } }
        }
    }

    private fun doRead(n:Int,ip:EditText,port:EditText,lamps:List<TextView>,status:TextView,button:Button) {
        val host=ip.text.toString().trim(); val p=port.text.toString().toIntOrNull()
        if(host.isBlank() || p==null || p !in 1..65535) { status.text="IP / Port 無效"; status.setTextColor(RED); return }
        button.isEnabled=false; status.text="讀取中…"; status.setTextColor(BLUE)
        lamps.forEach { it.setTextColor(RED) }
        pool.execute {
            try {
                val data=readRegisters(host,p,0,4)+readRegisters(host,p,16,4)
                ui.post {
                    data.forEachIndexed { i,v -> lamps[i].setTextColor(if(v==1) GREEN else if(v==0) MIDGRAY else RED) }
                    status.text="讀取成功"; status.setTextColor(GREEN)
                    addLog("設備 "+n+"：FC03 OK，0–3 / 16–19 = "+data.joinToString(","))
                    button.isEnabled=true
                }
            } catch(e:Exception) {
                ui.post {
                    lamps.forEach { it.setTextColor(RED) }; status.text="通訊失敗"; status.setTextColor(RED)
                    addLog("設備 "+n+"：FC03 失敗："+(e.message ?: "Unknown")); button.isEnabled=true
                }
            }
        }
    }

    private fun writeRegister(host:String,port:Int,address:Int,value:Int) {
        Socket().use { s ->
            s.tcpNoDelay=true; s.soTimeout=3000; s.connect(InetSocketAddress(host,port),3000)
            val input=BufferedInputStream(s.getInputStream()); val output=BufferedOutputStream(s.getOutputStream())
            val id=tx.getAndIncrement() and 0xFFFF
            val req=byteArrayOf((id shr 8).toByte(),id.toByte(),0,0,0,6,1,6,(address shr 8).toByte(),address.toByte(),(value shr 8).toByte(),value.toByte())
            output.write(req); output.flush()
            val response=ByteArray(12); readFully(input,response)
            if(u16(response,0)!=id || u16(response,2)!=0 || u16(response,4)!=6 || (response[7].toInt() and 255)!=6) throw IllegalStateException("FC06 回應格式錯誤")
            if(!response.copyOfRange(8,12).contentEquals(req.copyOfRange(8,12))) throw IllegalStateException("FC06 Echo 不一致")
        }
    }

    private fun readRegisters(host:String,port:Int,start:Int,count:Int):IntArray {
        Socket().use { s ->
            s.tcpNoDelay=true; s.soTimeout=3000; s.connect(InetSocketAddress(host,port),3000)
            val input=BufferedInputStream(s.getInputStream()); val output=BufferedOutputStream(s.getOutputStream())
            val id=tx.getAndIncrement() and 0xFFFF
            val req=byteArrayOf((id shr 8).toByte(),id.toByte(),0,0,0,6,1,3,(start shr 8).toByte(),start.toByte(),(count shr 8).toByte(),count.toByte())
            output.write(req); output.flush()
            val header=ByteArray(7); readFully(input,header)
            val length=u16(header,4)
            if(u16(header,0)!=id || u16(header,2)!=0 || length !in 3..255 || (header[6].toInt() and 255)!=1) throw IllegalStateException("MBAP Header 錯誤")
            val pdu=ByteArray(length-1); readFully(input,pdu)
            val function=pdu[0].toInt() and 255
            if(function==0x83) throw IllegalStateException("Modbus Exception "+(pdu.getOrNull(1)?.toInt()?.and(255)))
            if(length!=3+count*2 || function!=3 || (pdu[1].toInt() and 255)!=count*2) throw IllegalStateException("FC03 回應格式錯誤")
            return IntArray(count) { u16(pdu,2+it*2) }
        }
    }

    private fun readFully(input:BufferedInputStream,b:ByteArray) { var pos=0; while(pos<b.size) { val n=input.read(b,pos,b.size-pos); if(n<0) throw IllegalStateException("設備中斷連線"); pos+=n } }
    private fun u16(b:ByteArray,i:Int)=((b[i].toInt() and 255) shl 8) or (b[i+1].toInt() and 255)
    private fun addLog(message:String) {
        val time=java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.getDefault()).format(java.util.Date())
        logs.addFirst(time+"  "+message); while(logs.size>30) logs.removeLast()
        log.text=logs.joinToString("\n")
    }
    private fun edit(hintText:String,value:String,type:Int)=EditText(this).apply { hint=hintText; setText(value); textSize=14f; isSingleLine=true; inputType=type; setPadding(dp(10),0,dp(8),0); setBackgroundColor(Color.rgb(248,249,251)) }
    private fun save(view:EditText,pref:android.content.SharedPreferences,key:String) {
        view.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {}
            override fun afterTextChanged(s:android.text.Editable?) { pref.edit().putString(key,s?.toString().orEmpty()).apply() }
        })
    }
    private fun label(value:String,size:Float,color:Int,bold:Boolean)=TextView(this).apply { text=value; textSize=size; setTextColor(color); if(bold) typeface=Typeface.DEFAULT_BOLD }
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    override fun onDestroy() { pool.shutdownNow(); super.onDestroy() }

    companion object {
        private val NAVY=Color.rgb(20,43,65)
        private val DARK=Color.rgb(55,65,75)
        private val GRAY=Color.rgb(125,135,145)
        private val MIDGRAY=Color.rgb(135,135,135)
        private val GREEN=Color.rgb(0,170,90)
        private val RED=Color.rgb(220,45,45)
        private val BLUE=Color.rgb(35,105,190)
    }
}
