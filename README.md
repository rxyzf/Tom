Modbus TCP for Raspberry pi Laser Sensor
顯示三組雷射數據，有歸零按鈕功能
輸入IP、Port即可自動取得數據

---

## CiLS AMR（CILSAMR）

Android AMR 行動維護與控制工具，透過科聰調度系統 Web API（HTTP / JSON / UTF-8，預設 Port 8900）進行操作。

### V1.0 現有功能

- IP、Port、VehicleNo 通訊設定。
- `writeVariable`：上升 `Operationup`、下降 `Operationdown`（REAL，值 1，單次觸發）。
- API 通訊結果與操作紀錄。

### V1.1 預計新增功能（Roadmap）

| 編號 | 功能項目 | 技術 / API | 規劃內容 | 狀態 |
| --- | --- | --- | --- | --- |
| 01 | Wi-Fi 指定 API 通道 | Network Binding | AMR API 指定透過 Wi-Fi 傳送；手機可同時使用 4G / 5G 存取 Internet，支援區域 Wi-Fi 無 Internet 的通訊情境，並提供斷線提示。 | 待開發 |
| 02 | AMR MOVE 移動控制 | `addMoveTask` | 依車號與目標站點發送移動任務，顯示 API 執行結果。 | 待開發 |
| 03 | AMR 狀態讀取與顯示 | `vehicleStatus` | 讀取指定車號的狀態，規劃顯示連線、運行、異常、電量與位置等資訊（依 API 實際回傳欄位確認）。 | 待開發 |

**版本目標：** 由機構測試工具升級為 AMR 行動維護與控制工具，協助 FAE 提升現場驗證及異常排除效率。

> V1.1 為預計開發項目，尚未實作。移動任務及狀態讀取的參數、回傳格式須依科聰 API 手冊確認；維護模式、車輛端安全互鎖與實車驗證須納入測試。

#### V1.1 開發參考資料

- [C# API 原始程式參考（addMoveTask / vehicleStatus）](CILSAMR/docs/V1.1_CSharp_API_Reference.txt)：保留既有 C# WinForms 程式片段，供後續 Android Kotlin 移植時參考，非獨立可編譯程式。
- `addMoveTask`：參考 TimeStamp、Version、IdentifyId、TaskNo、Priority、VehicleNo、Location、VehicleType、FinishAction，以及 Result / ErrMsg 回傳處理。
- `vehicleStatus`：參考 VehicleNo、Status、Velocity、Battery、TaskNo、HaveGoods、CurrentPoint、PosX、PosY、NavigationState、PoseConfidence、Error 等回傳欄位及電量／異常顏色顯示邏輯。
- 移植時須再確認 API 版本差異、時間戳格式（原範例為 `yyyy-MM-dd HH:mm:sss`）、FinishAction 是否適用、錯誤及空值處理，以及實際車輛安全條件。
