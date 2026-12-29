# ⭐ 星星大转盘（StarRaffle）

一款面向客厅 **Android TV** 的儿童抽奖大转盘应用，配套 **Android 手机家长伴侣 App** 与 **免安装局域网扫码网页**，支持离线使用、局域网实时联动与可选 WebDAV 云同步。

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

---

## 核心特性

### 📺 TV 端（`tv/`，包名 `com.starraffle.tv`）
- **开机即玩**：焦点默认停在转盘中心「开始抽奖」按钮，遥控器短按 `OK` 直接转，按住 `OK` 可蓄力加速。
- **星空游乐园 12 格转盘**：深暖夜空护眼底色、24 颗跑马灯、四档稀有度专属渐变与徽章、顶部弹性指针，采用离屏 Bitmap 缓存 + GPU 硬件旋转，普通电视也可流畅运行。
- **零外部依赖合成音效**：内置纯波形合成 WAV 音效加载进 `SoundPool`，涵盖拨片哒哒声、移动按键声、普通中奖与大奖号角。
- **防刷次数与防剧透**：点击开始转动瞬间即落盘记录，同时在转盘停稳前隐藏右侧结果，兼顾公平与悬念。
- **4 位数字家长锁**：进入「家长设置」或核销「领奖记录」需输入 4 位密码（初始 `1234`，手机端修改后自动同步），支持遥控器方向键和物理数字键 `0~9`。
- **内置局域网服务**：启动即广播 NSD 服务并生成二维码，同 Wi-Fi 下手机扫码免装 App 即可管理。

### 📱 Android 手机家长端（`phone/`，包名 `com.starraffle.phone`）
- **4 位密码保护**：启动进入全屏数字密码锁（后台超 30 秒自动重锁），防止孩子拿到手机乱发次数或改概率。
- **快捷发次数 + 电视表扬语**：一键 `+1 / +2 / +3 次` 并附带表扬语（如「认真写完作业」），客厅电视 1 秒内弹出横幅表扬并点亮星星。
- **兑现账本与零花钱存钱罐**：支持 `0.5` 元等小数零花钱累计、待兑现核销与一键现金结账。
- **精细概率与奖品编辑**：12 格奖品按千分制权重精确到 `0.1%` 调节，支持改名/换图标、开关奖品以及一键添加「备选奖品库」。

### 🔄 双端防冲突同步（`shared/`）
- **流水账本按 ID 并集**：抽奖次数变动与中奖记录各自带唯一 ID；核销与结账时间单向生效。即便电视关机时手机离线发了次数或核销了奖品，下次开机连接后也会自动合并，不吞次数、不丢记录。
- **双通道同步**：默认使用家庭局域网直连（NSD 自动发现 + 电视弹窗确认配对，零配置）；可选开启 WebDAV（如坚果云）实现外网同步与跨设备备份，支持手机一键把 WebDAV 配置发给电视。

---

## 默认 12 格奖品与千分制概率

| 奖品 | 档位 | 默认权重 | 默认概率 |
| :--- | :---: | :---: | :---: |
| 奖励 0.5 元 | 日常小奖 | 240 | 24.0% |
| 奖励 1 元 | 日常小奖 | 190 | 19.0% |
| 看电视 10 分钟 | 日常小奖 | 170 | 17.0% |
| 奖励 2 元 | 日常小奖 | 120 | 12.0% |
| 奖励 1 包零食 | 开心小礼 | 90 | 9.0% |
| 免费再来一次 | 气氛彩蛋 | 70 | 7.0% |
| 看电视 20 分钟 | 中等好礼 | 50 | 5.0% |
| 贴纸 / 小文具 1 份 | 开心小礼 | 35 | 3.5% |
| 奖励 5 元 | ★ 大奖 | 18 | 1.8% |
| 玩游戏 30 分钟 | ★ 特奖 | 9 | 0.9% |
| 奖励 10 元 | ★ 特奖 | 5 | 0.5% |
| 奖励肯德基一份 | 👑 超级大奖 | 3 | 0.3% |

> 所有奖品名称、图标与权重均可在手机端自由调整，也可一键切换为「完全均等概率」。

---

## 工程结构

```text
StarRaffle/
├── shared/          # 共享核心库：数据模型、千分制抽奖算法、SyncMerge 合并引擎、JSON 序列化、WebDAV 客户端
├── tv/              # Android TV 端应用（Jetpack Compose + 960×540dp 画布 + NanoHTTPD/NSD/ZXing）
├── phone/           # Android 手机家长伴侣应用（Jetpack Compose Material 3）
└── docs/
    ├── design.md            # 完整产品、交互与同步架构设计文档
    └── prototype/index.html # 1920×1080 可交互电视原型（浏览器直接打开，键盘当遥控器）
```

---

## 快速构建

环境要求：**JDK 17+** 与 **Android SDK（compileSdk 36）**。

```bash
# 1. 运行共享层单元测试
./gradlew :shared:testDebugUnitTest

# 2. 构建 Debug 安装包
./gradlew :tv:assembleDebug :phone:assembleDebug

# 3. 构建 Release 安装包（开启 R8 压缩与资源裁剪，TV 约 1.1 MB / 手机约 1.4 MB）
./gradlew :tv:assembleRelease :phone:assembleRelease
```

构建产物位于根目录 `build/` 下：
- TV 端：`build/tv/outputs/apk/debug/tv-debug.apk`
- 手机端：`build/phone/outputs/apk/debug/phone-debug.apk`

---

## 应用内升级与发布

TV 端与手机家长端共用 [AppUpdater.kt](shared/src/main/java/com/starraffle/shared/update/AppUpdater.kt)，直接从本仓库的 GitHub Releases 检查更新：

- **检查更新入口**：
  - TV 端：`家长设置 → 检查应用更新`（亦支持每日启动静默检查一次）。
  - 手机家长端：`转盘设置 → 规则与云同步 → 应用更新`。
- **安全与体验**：下载支持 HTTP Range 断点续传与已下载包缓存复用，安装前强制校验 SHA-256，支持 `PackageInstaller` 会话安装并自动引导「安装未知应用」权限。
- **一键发布新版到 GitHub Releases**：

```bash
# 1. 升级 tv/build.gradle.kts 与 phone/build.gradle.kts 的 versionCode / versionName 并构建签名 Release 包
./gradlew :tv:assembleRelease :phone:assembleRelease

# 2. 发布到 GitHub Releases（自动命名并写入隐藏 SHA-256 校验行；加 --dry-run 可先演练）
node scripts/publish-github-release.mjs --platform tv --apk build/tv/outputs/apk/release/tv-release.apk --notes "版本更新说明"
node scripts/publish-github-release.mjs --platform phone --apk build/phone/outputs/apk/release/phone-release.apk
```

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
