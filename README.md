# 油耗计 FuelTrack

Android 油耗记录与行程追踪 App：GPS 自动记录行程、手动记录加油、自动计算百公里油耗与每公里成本；支持 BLE 蓝牙 ELM327 读取 OBD 实时数据。

无广告、无账号、无云端，数据只存本机。

## 功能（v2.8）

- **行程自动记录**：前台服务监听 GPS，按采样间隔累计距离/均速/最高车速；可用免提蓝牙或 OBD 连接自动开始/结束。
- **加油与油耗**：记录表显里程、加油量、单价、油品；相邻两次加油自动算单箱油耗（L/100km）、每公里成本（FuelCalculator）。
- **统计面板**：总里程、GPS 里程、累计油量、累计花费。
- **OBD 数据**：BLE 蓝牙扫描与连接（BleScan / BleElm / ObdLink），ELM327 帧解析（ElmFrames），车速/转速/油位等 PID 读取。
- **诊断与实时数据页**：DiagnosticsScreen / LiveDataScreen，便于排查连接与解码问题。
- **单测**：DTC 描述、ELM 帧解析、OBD 解码、路线编解码、油耗计算（app/src/test）。
- **CSV 导出**：加油记录与行程记录导出（UTF-8 BOM）。
- **隐私**：数据仅存本机 SQLite，不联网。

## 技术栈

- Kotlin 2.0.21 + Jetpack Compose（Material 3）
- androidX 基础依赖（core / lifecycle / activity-compose / compose-bom）
- 前台服务 + 常驻通知；SQLite（SQLiteOpenHelper）
- GPS：LocationManager；蓝牙：经典 RFCOMM 与 BLE 两条路线
- JUnit 单测（app/src/test）

## 构建

需要 JDK 17、Android SDK（platform 35、build-tools 35）、Gradle 8.14.x：

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
export GRADLE_USER_HOME=/path/to/gradle-home
gradle assembleDebug assembleRelease
```

产物：`app/build/outputs/apk/debug/app-debug.apk`、`app/build/outputs/apk/release/app-release.apk`。

release 签名需要项目根目录的 `keystore.properties`（storeFile / storePassword / keyAlias / keyPassword）与对应 `.jks`。

## 使用

1. 首次打开授予定位、蓝牙（Android 12+ 为「附近设备」）、通知权限。
2. 「设置」选择行程触发方式：免提蓝牙 / OBD。
3. 「加油」页每次加油记录一次（表显里程 + 油量），App 自动计算油耗。
4. OBD 模式需先在系统蓝牙配对 ELM327 适配器。

## 目录结构

```
app/src/main/java/com/fueltrack/app/
├── MainActivity.kt
├── bt/       BLE 扫描/连接、ELM327 帧解析、OBD 通道、蓝牙事件、开机自启
├── data/     模型、SharedPreferences、SQLite 仓储
├── track/    GPS 追踪、行程状态、前台服务、油耗计算
├── ui/       仪表盘/加油/设置/诊断/实时数据 + ViewModel
└── util/     权限审计
app/src/test/  单元测试
```

## 许可

个人项目，未附带开源许可证。如需使用请先联系作者。
