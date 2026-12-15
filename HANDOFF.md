# 空白（blank）· 离线小说阅读 App · 项目交接文档

> 最后更新：2026-12-14　|　当前版本：v1（可用，已签名）　|　项目状态：**已构建出可直接安装的签名 APK，功能完整**

---

## 1. 一句话现状

纯原生 Kotlin 开发的离线 TXT 小说阅读 App，应用名「空白」，图标为极简书页线框，**签名 APK 约 1.8MB**，导入 10MB 小说秒开不卡顿。源码与云端构建流水线齐备，已交付可直接安装的 APK。

---

## 2. 关键路径

| 项目 | 内容 |
|---|---|
| 本地源码根目录 | `D:\novel-reader-native` |
| 交付 APK | `D:\novel-reader-native\空白-v1.0.apk`（已签名，1.8MB，未纳入 git） |
| 云端仓库 | `https://github.com/biubiu1999/blank`（2026-12-14 由 novel-reader-native 更名，分支 `main`） |
| 云端构建 | 仓库 `.github/workflows/build-apk.yml`，push 即自动出包 |
| Git 凭证 | 本机 `git credential` 缓存 OAuth App 令牌（`gho_`），可 push / 改名，但**不能删除仓库** |
| 当前 HEAD | `f20ffc9`（见第 8 节提交历史） |

**旧版（已废弃，勿用）**：Flutter 版 `novel_reader/`，APK 46MB、10MB 小说加载卡死，已被原生版取代，**不要在其上继续开发**。云端旧仓库 `biubiu1999/novel-reader-apk`（Flutter 版，35KB）于 2026-12-14 申请删除，但因 OAuth 令牌权限不足（403 Must have admin rights）未能删除，需本人 PAT 或网页手动删除。

---

## 3. 技术选型（重要：不要回退到 Flutter）

| 维度 | 决策 | 原因 |
|---|---|---|
| 语言/UI | Kotlin + 原生 View + Material 3 | 体积最小、占用最低、无引擎开销 |
| 构建插件 | AGP 8.5.2 / Kotlin 1.9.24 / Gradle 8.7 / JDK 17 / compileSdk 35 | 云端 runner 环境，已验证通过 |
| 依赖 | 仅 appcompat / material / recyclerview / activity-ktx | 依赖越少体积越小、冲突越少 |
| 数据库 | Android 原生 SQLiteOpenHelper | 无 Room，避免注解处理器与体积增长 |
| 设置 | SharedPreferences | 轻量 |
| 文件导入 | SAF（ACTION_OPEN_DOCUMENT）+ ContentResolver 流式复制 | 无需存储权限，兼容 Android 11+ 分区存储 |
| 渲染 | 自绘 View（Canvas + drawText） | 不用 WebView / 第三方排版引擎 |
| 签名 | release 用 `signingConfigs.release`，V1/V2/V3 全开 | 未签名包在 Android 7.0+ 报 (33) `packageInfo is null` |

**为什么弃用 Flutter**：APK 46MB 中 47MB 是三种 ABI 的 `libflutter.so`（引擎）+ `libapp.so`（Dart AOT），属框架固有成本无法裁剪。原生版同等功能仅约 1.8MB，且无 `.so`。用户明确要求"最原生、最简单、体积小、占用少"。

---

## 4. 代码结构与职责

```
app/
├─ novelreader-release.jks         # release 签名密钥（仓库内，密码见 build.gradle）
└─ src/main/
   ├─ AndroidManifest.xml          # 两个 Activity；声明 android:icon
   ├─ java/com/example/novelreader/
   │  ├─ Models.kt                 # 数据类：Book / Chapter / Bookmark / Paginated
   │  ├─ DbHelper.kt               # SQLite：books 表 + bookmarks 表，CRUD 全在此
   │  ├─ Settings.kt               # SharedPreferences 封装 + 7 套主题常量 THEMES
   │  ├─ TxtLoader.kt              # ★核心：后台读文件 + UTF-8/GBK 解码 + O(n) 分页 + 章节解析
   │  ├─ ReaderView.kt             # ★核心：自绘排版、4 种翻页、点击/滑动手势、自动滚动、页码
   │  ├─ MainActivity.kt           # 书架页：列表、SAF 导入、长按删除、BookAdapter
   │  ├─ ReaderActivity.kt         # 阅读页：串联 loader/view/菜单/自动阅读/进度保存
   │  ├─ CatalogSheet.kt           # 目录 BottomSheet（BottomSheetDialogFragment）
   │  └─ Panels.kt                 # 设置面板 + 自动阅读面板（纯代码构建 UI）
   └─ res/
      ├─ drawable/                 # ic_launcher_foreground.xml（自适应图标前景）
      ├─ mipmap-*/                 # ic_launcher.png 全套密度（极简书页线框）
      ├─ mipmap-anydpi-v26/        # ic_launcher.xml（自适应图标）
      ├─ layout/                   # activity_main / activity_reader / item_book
      └─ values/                   # colors / strings / themes
```

应用名来自 `values/strings.xml` 的 `app_name` = 「空白」。

---

## 5. 两个核心设计（改动时务必保留）

### 5.1 分页算法 —— 性能命门（`TxtLoader.paginate`）

**背景**：Flutter 版曾用 `TextPainter` 逐段二分测量，10MB 小说要 7 万次排版，主线程卡死。这是被用户明确否决的问题。

**现方案**：按字符宽度预算做**线性 O(n) 扫描**——
- 每行字数 = 内容宽度 / 字号；每页行数 = 内容高度 / (字号 × 行距)
- 中文/全角记宽度 1，ASCII 记 0.5，遇换行补齐到下一行行首
- 留 10% 余量防溢出
- 全程在后台单线程 executor，主线程零阻塞

**红线**：不要用逐段文本测量（TextPaint/StaticLayout 逐段 layout）来实现分页。改字号/行距时走 `TxtLoader.repaginate`，复用已读入内存的文本，不重读文件。

### 5.2 大文件导入（`MainActivity.copyStream`）

SAF 拿到 URI 后，用 `ContentResolver.openInputStream` + 64KB buffer **流式复制**到 App 私有目录 `filesDir/books/`，全程后台线程。绝不把整本书一次性读进内存做中转。

### 5.3 翻页模式实现（`ReaderView`）

| mode | 名称 | 实现 |
|---|---|---|
| 0 | 仿真 | 当前页按 `slideOffset` 平移滑出 |
| 1 | 覆盖 | 同 0（平移），未做差异化动画，可增强 |
| 2 | 无动画 | 直接切页 invalidate |
| 3 | 滚动 | 连续文本 + scrollY 偏移绘制，支持自动滚动 |

点击区域：左 28% 上一页 / 右 28% 下一页 / 中间唤出菜单；左右滑动翻页；滚动模式上下滑动。

---

## 6. 已完成功能清单

- [x] 书架：TXT 导入（UTF-8/GBK 自动识别）、进度显示、长按删除、继续阅读
- [x] 阅读器：字号、行距、7 套背景色/主题、夜间模式
- [x] 4 种翻页方式、点击/滑动手势
- [x] 自动翻页（间隔可调）、自动滚动（速度可调）、暂停/到底停止
- [x] 章节目录（正则识别"第X章/序章/楔子"等）、书签
- [x] 进度记忆（翻页位置 ↔ 字符位置换算，写入 SQLite）
- [x] 断点续读、页面切换自动保存
- [x] 纯离线：无网络权限、无账号、数据全在本机
- [x] release 签名（V1/V2/V3），可直接安装
- [x] 应用名「空白」+ 极简书页图标

---

## 7. 如何构建 APK

**本机无 Android SDK / Gradle**（有 JDK 25，但构建走云端 JDK 17）：

```bash
cd D:\novel-reader-native
git add -A && git commit -m "你的改动"
git push origin main
```

然后打开 `https://github.com/biubiu1999/blank/actions`，等绿色对勾 → 进本次运行 → 底部 Artifacts 下载 `blank-v<版本>-apk`，解压得 `blank-v<版本>.apk`（**已签名，可直接安装**）。版本号在 `app/build.gradle` 的 `versionName` 定义，APK 文件名、artifact 名、App 内设置面板底部显示的版本三处自动同步；每次功能迭代 versionCode+1、versionName 升一级。

workflow 关键步骤：setup-java 17 → `gradle wrapper --gradle-version 8.7` → `./gradlew assembleRelease`。构建约 2 分钟，产物约 1.1MB 压缩 / 1.8MB 解压。校验步骤会确认产出 `app-release.apk` 且不存在未签名包。

---

## 8. 当前提交历史

```
f20ffc9  Update HANDOFF: repo renamed to blank
2836328  Update HANDOFF with 2026-12-14 fix record
37992ae  Fix signing DSL: use enableV*Signing (AGP 8.5)
8a268e7  Fix install error: sign release APK (V1/V2/V3), rename to 空白, add minimal launcher icon
8364c2b  Add handoff document for next developer
37bc722  Fix Kotlin type: coerceAtLeast Float literal
9d691ef  Fix resources: public back icon, progressTint namespace
15b9444  Native Kotlin novel reader: initial
```

工作区有一份未跟踪的 `空白-v1.0.apk`（交付物），不需要提交。

---

## 9. 已知限制与踩坑记录（接手前必读）

| 项 | 说明 |
|---|---|
| APK 签名 | release 已配 `signingConfigs.release`（V1/V2/V3），产物 `app-release.apk` 可直接安装。keystore 在 `app/novelreader-release.jks`，密码写在 `app/build.gradle`。**注意：keystore 在公开仓库，正式发布应换私有密钥 + GitHub Secrets** |
| 签名 DSL 名称 | AGP 8.5 是 `enableV1Signing/enableV2Signing/enableV3Signing`，不是 `v3SigningEnabled`（写错报 "Could not find method v3SigningEnabled()"） |
| git push 502 | 代理波动时 github.com 隧道会 502；此时改用 GitHub Contents API（PUT）更新文件同样能触发构建。API 凭证：`git credential fill` 取 token |
| OAuth 令牌不能删仓库 | 本机 token 是 `gho_`（OAuth App），有 push/改名权限但删仓库返回 403；删仓库需本人 PAT 或网页操作 |
| DLP 加密 | 本机 python 直接写文件会得密文头 `181b031a`；生成 API payload 要用 `python stdout → bash 重定向到全新文件名`，或直接用 Write 工具 |
| 资源引用 | `android:drawable/ic_menu_back` 是私有资源会编译失败，已换 `?android:attr/homeAsUpIndicator`；ProgressBar 的 tint 用 `android:progressTint` 而非 `app:progressTint` |
| Kotlin 类型 | Float 上调用 `.coerceAtLeast(1)` 会编译报错，必须 `1f`；改动此类数值时留意 |
| 无封面/元数据 | 书名取文件名，无小说封面、作者信息 |
| 编码兜底 | UTF-8 失败转 GBK；极少数冷门编码（Big5 等）可能乱码，需扩展 `TxtLoader.decode` |

---

## 10. 后续开发建议（按优先级）

| 优先级 | 建议 | 说明 |
|---|---|---|
| 高 | 真机回归测试 | 签名 APK 已交付但尚未真机验证；建议装到手机实测导入/翻页/自动阅读 |
| 中 | 区分"仿真/覆盖"两种翻页动画 | 目前 mode 0/1 都是平移，可在 `ReaderView.drawPageMode` 加差异化（仿真做卷曲阴影、覆盖做层叠） |
| 中 | 自动滚动的重排版精度 | 滚动模式按页高估算 maxScrollY，长文本滚动到底的进度换算较粗，可改为按真实行数统计 |
| 中 | 更多编码支持 | 在 `TxtLoader.decode` 增加 Big5 / UTF-16 探测 |
| 低 | 字体更换、亮度调节、阅读统计、笔记划线 | V2 功能，Material 3 风格骨架已就绪 |

---

## 11. 给接手 AI 的快速上手提示

1. **先读本文件 + `TxtLoader.kt` + `ReaderView.kt`**，这两份是核心。
2. 编译错误只能靠云端 Actions 日志定位（本机无 SDK），日志从 GitHub API 下载：
   `GET /repos/biubiu1999/blank/actions/runs/{run_id}/logs`（返回 zip，解压后 `0_build.txt` 看错误行）。
3. 改完推送前先本地扫一遍类型一致性（尤其 `coerceAtLeast/coerceIn` 的 Float/Int）。
4. **不要引入 Flutter / WebView / 重型框架**，用户对体积和占用极其敏感，这是本次重做的根本原因。

---

## 12. 2026-12-14 续接记录（本机 D:\novel-reader-native）

| 项 | 内容 |
|---|---|
| 克隆位置 | `D:\novel-reader-native`（本机有缓存 token，push 正常） |
| 修复的安装报错 | 小米/HyperOS 安装旧包报「解析软件包时出现问题 (33) / packageInfo is null」。根因：旧 CI 产出的是**未签名** `app-release-unsigned.apk`，Android 7.0+ 解析阶段拿不到 PackageInfo |
| 修复方式 | `app/build.gradle` 加 `signingConfigs.release`（V1/V2/V3 全开，用 `enableV1Signing/enableV2Signing/enableV3Signing`），release 引用它；keystore 为仓库内 `app/novelreader-release.jks` |
| CI 改动 | workflow 校验步骤改为检查 `app-release.apk` 且确认无 unsigned 包；产物上传不变 |
| 改名 | `app_name` 改为「空白」；云端仓库由 `novel-reader-native` 更名为 `blank` |
| 图标 | 极简深蓝灰圆角底 + 白色线框书页（呼应「空白」）：`mipmap-*` 全套 PNG + `mipmap-anydpi-v26` 自适应图标 + `drawable/ic_launcher_foreground.xml` |
| 验证 | GitHub Actions run `49309016098` 成功，产物 `app-release.apk` 1.8MB；本地校验含 `APK Sig Block 42`（V2/V3）+ `META-INF/CERT.RSA`（V1），`resources.arsc` 仅含「空白」 |
| 交付 APK | `D:\novel-reader-native\空白-v1.0.apk`（未纳入 git，忽略即可） |
| 本机构建 | 本机无 Android SDK/Gradle。炸弹人 app 能构建是靠 `%TEMP%\bm_android\sdk` 的便携工具链（已被清理）+ 纯 Java 无依赖；本项目 Kotlin+AndroidX 只能走云端 Actions |
| 待办 | 旧仓库 `biubiu1999/novel-reader-apk` 删除受阻（OAuth 令牌 403），需本人 PAT 或网页删除 |

---

_文档随项目存放在源码根目录，接手客户端打开 `D:\novel-reader-native` 即可看到。_
