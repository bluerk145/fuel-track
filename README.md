# 油耗计 FuelTrack

一个轻量的 Android 油耗记录与行程追踪 App：用 GPS 自动记录行程，手动记录加油，自动算出百公里油耗和每公里成本；还支持连接蓝牙 ELM327 适配器读取 OBD 数据。

无广告、无账号、无云端，所有数据只存在本机。

## 功能

- **行程自动记录**：后台前台服务监听 GPS，按设定采样间隔记录距离、均速、最高速度；支持免提蓝牙连接自动开始与结束。
- **加油记录**：记录表显里程、加油量、单价、油品；根据相邻两次加油自动算单箱油耗（L/100km）。
- **统计面板**：总里程、GPS 里程、累计油量、累计花费、百公里油耗、每公里成本。
- **OBD 模式**：连接 ELM327 蓝牙适配器，读取车速（010D）、转速（010C）、油位（012F），行程中显示实时数据。
- **数据导出**：加油记录与行程记录导出为 CSV（UTF-8 BOM，Excel 可直接打开）。
- **隐私**：数据仅存本机 SQLite，不联网、不上传。

## 技术栈

- Kotlin 2.0.21 + Jetpack Compose（Material 3）
- 极简依赖：androidx core / lifecycle / activity-compose / compose-bom
- 前台服务 + 常驻通知，行程后台持续记录
- SQLite（SQLiteOpenHelper），无 Room
- GPS：LocationManager；蓝牙：经典蓝牙 RFCOMM（ELM327）

## 构建

需要 JDK 17、Android SDK（platform 35、build-tools 35）、Gradle 8.14.x：

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
export GRADLE_USER_HOME=/path/to/gradle-home
gradle assembleDebug assembleRelease
```

产物：`app/build/outputs/apk/debug/app-debug.apk` 与 `app/build/outputs/apk/release/app-release.apk`。

release 签名需要在项目根目录提供 `keystore.properties`（storeFile / storePassword / keyAlias / keyPassword）和对应 `.jks`；未提供时 release 使用默认签名。

## 使用

1. 首次打开授予定位、蓝牙（Android 12+ 为「附近设备」）与通知权限。
2. 「设置」里选择行程触发方式：免提蓝牙（连上指定蓝牙设备自动开始）或 OBD（连上 OBD 适配器自动开始）。
3. 每次加油后在「加油」页记录一次，填写当前表显里程与加油量，App 自动计算油耗。
4. 行程页可查看历史行程，可导出 CSV。

## 目录结构

```
app/src/main/java/com/fueltrack/app/
├── MainActivity.kt           入口 + 底部导航
├── data/                     数据模型、SharedPreferences、SQLite 仓储
├── bt/                       蓝牙配对监听、ELM327 OBD 客户端
├── track/                    GPS 追踪、行程状态、前台服务
└── ui/                       仪表盘/加油/设置三个 Compose 页面 + ViewModel
```

## 许可

个人项目，未附带开源许可证。如需使用请先联系作者。
