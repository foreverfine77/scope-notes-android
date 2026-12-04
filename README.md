<h1>微镜记 · Scope Notes <img src="docs/app-icon.png" width="40" height="40" alt="微镜记图标" style="vertical-align: middle;" /></h1>

微镜记是一款连接 Wi-Fi 可视耳镜的 Android 应用，支持实时取景、拍照、无声录像和分人记录。日常使用无需注册账号，档案和影像保存在手机上。

**安装包** [下载 v0.28 APK](https://github.com/foreverfine77/scope-notes-android/releases/download/v0.28/scope-notes-0.28.apk) · [发布说明及 SHA-256 校验](https://github.com/foreverfine77/scope-notes-android/releases/tag/v0.28)。离线 UI 交接包可从 [v0.27 Release](https://github.com/foreverfine77/scope-notes-android/releases/tag/v0.27) 下载。

## 最新界面 · v0.28

橙色线条随系统切换浅色和深色。封面周围使用 **12 / 14 dp** 大小错落的星月点阵，左右镜像，避开控件。

<img src="docs/screenshots/orange-system-appearance.png" width="560" alt="最新真机对照：左侧为橙色线条系统浅色，右侧为系统深色，两者均可见左右镜像的星月点阵">

- **本地备份** — 在「设置 → 数据管理」导出加密的 `.scope` 文件，换机后恢复档案、影像和拍摄日期。 [数据管理实拍](docs/screenshots/local-backup-management.png)
- **Find X 耳镜** — 「选择设备」支持 `FindX-` 和 `Find X-` 两种热点前缀。
- **试用新版** — 可[下载 v0.28 APK](https://github.com/foreverfine77/scope-notes-android/releases/download/v0.28/scope-notes-0.28.apk)，也可[从源码构建](#构建与试用)。

## 能做什么

- **取景与拍摄** — 连接耳镜后，在镜头封面圆内向任意方向滑动，开始或收起取景。支持定格、拍照、无声录像和全画幅模式。
- **档案与相册** — 为不同使用人建立独立档案，按年月和左右耳筛选，标注照片后可另存副本。
- **界面主题** — 深海星夜、暖纸线稿、橙色线条和清爽青色均随系统切换深浅配色。橙色线条在封面周围使用左右镜像的星月点阵。
- **设备检查** — 可查看电量、估算剩余使用时间并运行 30 秒快速检查。检查记录设备应答，清晰度和补光由使用者确认。

## 连接耳镜

1. 开启耳镜，在微镜记首页点「选择设备」。应用会列出以 `earclean-`、`FindX-` 或 `Find X-` 开头的热点。
2. 选中耳镜，按 Android 提示确认连接。连接后滑开镜头封面即可取景。
3. 其他名称的热点可以通过「Wi-Fi 设置」手动连接，再回到微镜记试用。能否取得画面取决于耳镜的通信协议。

带空格的 Find X 型号已经真机验证发现、连接、电量和取景。无空格写法已通过名称匹配验证。 [兼容性记录](https://github.com/foreverfine77/scope-notes-android/issues/23)

## 本地备份与恢复

在「设置 → 数据管理」选择「导出备份」，用密码加密档案、照片、视频和个人封面，保存为一个 `.scope` 文件。建议保存在设备的「文档/微镜记备份」目录。换机时可用数据线复制备份文件。

选择「恢复备份」，选中备份文件并输入原密码。应用会显示文件来源和待恢复的数量，确认后按原档案、拍摄日期和耳别归类。两个同名使用人仍保有各自的档案，重复导入会跳过已有的相同影像。

备份在本机加密，应用不上传影像、备份文件或密码。卸载前请先确认备份已成功保存，并把密码另行保管。 [备份验收记录](https://github.com/foreverfine77/scope-notes-android/issues/24)

## 构建与试用

在仓库根目录使用 PowerShell，准备 JDK 17、Android SDK 的 `android.jar`、Build Tools 和 ADB。将下面的路径替换为本机路径。

```powershell
.\android-preview\build.ps1 -Jdk 'C:\path\to\jdk-17' -AndroidJar 'C:\path\to\android.jar' -BuildTools 'C:\path\to\build-tools'
.\android-preview\install-preview.cmd
```

构建产物为 `android-preview/earclean-preview.apk`。手机开启 USB 调试并授权后可安装。电脑接入耳镜热点后，可运行 `python earclean_probe.py` 检查是否收到 JPEG 帧。

## 安卓主题编辑

保留现有主题 ID 和色板名称，便于识别用户已保存的主题选择。

- 配色分别编辑[浅色色板](android-preview/res/values/theme_palettes.xml)和[深色色板](android-preview/res/values-night/theme_palettes.xml)。按[色彩角色](android-preview/res/values/theme_palette_attrs.xml)填写。正文用 `text`、`muted`，按钮用 `glass`、`surface`、`edge`、`soft`，主操作用 `accent` 配 `ink`。`stage` 控制清爽青色取景底色，`ocean_veil` 控制海面图片的叠色。
- `pattern` 控制镜头外图案的填充色，`#00000000` 关闭。编辑[点阵配置](android-preview/res/values/lens_pattern.xml)可调整图案顺序、大小和间距。可选图案为 `star`、`moon`、`spark`。
- 修改后运行 `python android-preview/tests/check_palettes.py`，再构建 APK。分别在系统浅色和深色下检查首页、取景、设置与相册。

## 项目资料

- [项目历史](HISTORY.md) · [v0.27 真机验收](android-preview/tests/DEVICE_QA_0.27.md) · [提示语审核](提示语审核.md)
- [UI 设计规范](UI规范.md) · [UI 骨架与审核台](ui-handoff/index.html) · [交接说明](ui-handoff/交付说明.md)
- [硬件简报](硬件简报.md) · [电量观察记录](电量观察记录.md)
- [Issues](https://github.com/foreverfine77/scope-notes-android/issues) · [项目看板](https://github.com/users/foreverfine77/projects/3)

备份格式由 [BackupCipher](android-preview/src/dev/earclean/preview/BackupCipher.java) 和 [ScopeBackup](android-preview/src/dev/earclean/preview/ScopeBackup.java) 定义。版本化文件头记录随机盐和 nonce 前缀，数据使用密码派生的 AES-256-GCM 密钥分块加密。恢复先在应用私有目录校验，再按档案 UUID 合并。

仓库保存源码、构建脚本、设计稿和项目文档。安装包与 UI 交接包通过 Release 分发。原厂 APK、本地工具链、签名和用户影像保留在本地。
