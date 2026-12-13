# 径图（TraceMap）

一款面向 Android 的路由追踪（Traceroute）与 MTR 网络诊断工具，集成原生离线矢量地图、IPv4/IPv6 双栈探测、离线 ASN 与城市定位以及多源位置交叉核验。

- 安装包下载：[GitHub Releases](https://github.com/Joefixture/TraceMap/releases)

## 核心功能

### 多协议路由追踪与 MTR
- 支持**单次追踪**与 **MTR 持续追踪**（最多 30 跳），支持域名、IPv4/IPv6 字面地址与 HTTP(S) 网址输入。
- IPv4 单次探测依次支持 **ICMP、TCP 443 与 UDP 回退**；IPv6 使用系统 **ICMPv6**（`ping6` / `ping -6`）。
- 采用 **4 跳滑动窗口并发探测**，显著缩短连续超时跳点下的追踪耗时，同时保持逐跳顺序输出与随时停止；首页自动折叠连续未回应的中间跳（可点击展开）。
- 支持可选的**异步 PTR 反向解析**（默认关闭，可在设置中独立开关）。

### 原生离线矢量地图与街道图
- 基于原生 Canvas 绘制，内置 Natural Earth 离线底图（`app/src/main/assets/atlas.bin`），并支持切换 OpenStreetMap 在线街道图块，不依赖 WebView。
- 支持按相邻同协议 **RTT 增量分段着色**（绿色 `< 20 ms`、琥珀色 `20–80 ms`、红色 `>= 80 ms`、灰色缺少可比较数据）。
- 支持横竖屏适配、同城节点列表展开、历史记录双选路线对比，以及将当前地图视野与摘要导出/分享为 **PNG 路线卡片**。

### 离线定位与多源交叉核验
- 支持在应用内按需下载或导入 **DB-IP City Lite**（IPv4）、**DB-IP ASN Lite**（IPv4/IPv6）及大陆/服务商网段表（兼容 `.tmdb` 离线包）。
- 提供「**仅离线 / 交叉核验 / 在线城市**」三种定位模式：自动识别并标注 **Anycast** 节点与多库坐标冲突（相距超过 50 km、地区代码不同或与大陆网段冲突），并支持在地图上逐跳切换候选城市。

### 历史记录与前台服务
- 本地保存追踪历史快照，支持**置顶管理**（独立于普通记录上限）、单条删除、清空提示以及精简文本/对齐表格分享。
- 追踪任务运行在 `specialUse` 前台服务中，支持通知栏进度展示（含 Android 16+ 实时更新与小米焦点通知适配）及随时停止。

## 隐私与数据说明
- **仅离线模式**不会向任何外部定位服务发送跳点 IP 地址。
- **交叉核验**与**在线城市**模式仅向 `ipwho.is` 发送公网跳点 IP 用于查询城市估算位置；PTR 反向解析默认关闭且可独立控制。
- 所有追踪历史快照仅保存在设备本地，可随时关闭或清除。

## 技术栈与构建测试
- **技术栈**：Kotlin + Jetpack Compose（Material 3 Expressive）+ 原生 Canvas + Java 探测调度 + C/JNI 原生探测库（`app/src/main/cpp/traceprobe.c`，预编译库位于 `app/src/main/jniLibs/`）。
- **环境要求**：Android SDK 37.0、Build Tools 36.0.0（实测环境：JDK 25、Gradle 9.3.1、AGP 9.1.0）。
- **常用命令**：
  - 运行校验测试：`./gradlew :app:probeChecks :app:modelChecks`
  - 构建 Debug APK：`./gradlew assembleDebug`
  - 构建 Release APK：`./gradlew assembleRelease`（本仓库不包含签名私钥，需自行签名）
  - 从源码编译原生探测库：构建时传入 `-PnativeSource`，或在配置 `ANDROID_NDK_HOME` 后于根目录执行 `sh native.sh`（Linux 主机需设置 `NDK_HOST=linux-x86_64`）。

## 离线数据包签名与校验（维护者）
- 内置更新清单位于 `app/src/main/assets/updates.json`，对应 ECDSA P-256 公钥位于 `app/src/main/assets/updates.der`（私钥须离线妥善保管，切勿放入源码或安装包）。
- 使用官方当月 DB-IP 原始压缩包生成签名清单：
  ```bash
  python3 tools/sign-data.py YYYY-MM city.csv.gz asn.csv.gz /path/to/updates.pem > updates.json
  ```
- 本地抽样复核离线 ASN 索引：
  ```bash
  mkdir -p build/asn-test
  javac -d build/asn-test app/src/main/java/cn/tracemap/{CityIndex,AsnIndex}.java tools/VerifyAsn.java
  java -cp build/asn-test VerifyAsn /path/to/dbip-asn-lite.csv.gz
  ```

## 数据来源署名与开源许可
- 离线矢量底图：[Natural Earth](https://www.naturalearthdata.com/)
- 在线街道图块：[OpenStreetMap](https://www.openstreetmap.org/)
- 离线城市与 ASN 数据：[DB-IP.com](https://db-ip.com/)（DB-IP City Lite & ASN Lite，[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)）
- 大陆与服务商网段：[ISPIP](https://ispip.clang.cn/) / [Loyalsoldier/geoip](https://github.com/Loyalsoldier/geoip)（[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/)）
- 在线城市查询：[ipwho.is](https://ipwho.is/)

本项目基于 [MIT License](LICENSE) 开源。
