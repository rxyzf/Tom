# CiLS Modbus Tester v1.0

獨立 Android APP，與 ModbusTcpReader 分開建置。

## 通訊規格
- Modbus TCP，Unit ID 固定 1
- FC06：Write Single Register
- FC03：Read Holding Registers
- 讀取區塊 A：起始 Address 0，Quantity 4（0–3）
- 讀取區塊 B：起始 Address 16，Quantity 4（16–19）
- 四組設備，各自設定 IP / Port
- 每次讀取或寫入均建立獨立 TCP Socket，完成後關閉

## 操作
- 每組兩列 FC06 寫入欄位：Address、Value，按右側灰色圓形按鈕單獨執行。
- 每組 READ 按鈕讀取兩個 FC03 區塊，顯示八個狀態燈。
- 暫存器值為 1 顯示綠燈；值為 0 顯示灰燈；其他值、無資料或通訊失敗顯示紅燈。
- 四組 IP / Port 自動保存。
