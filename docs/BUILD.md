# 构建与签名指南

[返回首页](../README.md) · [文档导航](README.md) · [使用指南](USER_GUIDE.md) · [常见问题](FAQ.md)

本仓库已配置两个独立的 GitHub Actions 签名构建流 **[.github/workflows/build-custom-windows.yml](../.github/workflows/build-custom-windows.yml)** 与 **[.github/workflows/build-custom-android.yml](../.github/workflows/build-custom-android.yml)**，无需在本机配置庞大的 C++/CUDA/Android NDK 编译环境，即可在云端按需单独或并行产出已签名的 **Windows x64 安装包** 与 **Android arm64 APK**。

---

## 一、工作流设计说明

为避免每次 `git push` 触发上游全平台（macOS / Linux / iOS / HarmonyOS / CLI / MCP）的冗长构建，本仓库已做如下调整：

- **拆分独立工作流**（均仅手动触发 `workflow_dispatch`，两端互不阻塞，哪端改动或失败即可单独重跑）：
  - **Windows 端**：`.github/workflows/build-custom-windows.yml`（`Build Custom Windows (x64)`）：
    1. `prepare-version`：读取 `.github/custom-versions.json` 中 `windows` 配置（可由输入参数临时覆盖），解析独立发布标签 `windows-v<base>-<patch>`（如 `windows-v1.7.11-3`）与带日期的完整构建版本 `v<base>-<patch>-YYYYMMDD`（按 `Asia/Shanghai` 日期生成）。
    2. `build-windows-x64`：在 `windows-2022` Runner 上编译桌面端（集成 AMD AMF 头文件、可选 CUDA 12.6.3 硬件编解码，并注入你的 `CROSSDESK_UPDATE_PUBLIC_KEY`），使用 `signtool` 对核心可执行文件/DLL 与 NSIS 安装包签名。
    3. `publish-windows-release`（默认开启）：拉取当前最新 Release 的 `version.json`，调用 `.github/scripts/update_version_manifest.py` 仅更新桌面端元数据与 `windows-x64` 条目并保留已有 `android-arm64` 信息，用 `CROSSDESK_UPDATE_PRIVATE_KEY` 签名后上传 `.exe` 与合并后的 `version.json` 至独立的 `windows-v<base>-<patch>` Release。
  - **Android 端**：`.github/workflows/build-custom-android.yml`（`Build Custom Android (arm64)`）：
    1. `prepare-version` → `build-android-arm64` → `sign-android-arm64`：读取 `.github/custom-versions.json` 中 `android` 配置（可由输入参数临时覆盖），注入 `CROSSDESK_UPDATE_PUBLIC_KEY` 与按公式自动递增的 `versionCode`（`major*1000000 + minor*10000 + rev*100 + patch`），编译并签名 `arm64-v8a` APK，校验 16 KB ELF/ZIP 对齐与内置隐私文档。
    2. `publish-android-release`（默认开启）：拉取当前最新 Release 的 `version.json`，以 `--tag android-<version>` 调用 `.github/scripts/update_version_manifest.py` 仅更新 `android-arm64` 条目并保留已有 Windows 端元数据与 `windows-x64` 信息，签名后上传 `.apk` 与合并后的 `version.json` 至独立的 `android-v<base>-<patch>` Release。
  - **并发发布保护**：两个发布任务共享 `concurrency.group: crossdesk-custom-release-publish`（`cancel-in-progress: false`），编译阶段完全并行，发布阶段自动串行合并，避免同时触发双端时 `version.json` 互相覆盖。
- **关闭上游自动触发**：已注释掉 `build.yml`、`build-cli.yml`、`build-mcp.yml`、`check-versions.yml`、`build-android.yml`、`build-ios.yml`、`build-harmony.yml`、`build-linux-image.yml`、`release-mobile.yml`、`release-cli.yml`、`release-mcp.yml`、`update-version-json.yml` 与 `close-issue.yml` 的 `push` / `pull_request` / `release` / `schedule` 自动触发器，仅保留手动 `workflow_dispatch`（及必要的 `workflow_call`）。

---

## 二、配置签名密钥（GitHub Actions Secrets）

使用固定签名密钥后，后续每次新构建都可以直接 **覆盖安装**，保留已有设置、Android 配对身份与本地密码。

在 GitHub 仓库的 **Settings → Secrets and variables → Actions** 中配置以下密钥与变量：

| 名称 | 类型 | 用途 | 是否必填 |
| --- | --- | --- | --- |
| `WINDOWS_CERT_PFX_BASE64` | Secret | Windows 代码签名证书（`.pfx`）的 Base64 编码内容 | 可选（未配置时构建未签名包） |
| `WINDOWS_CERT_PASSWORD` | Secret | 上述 `.pfx` 证书的导出密码 | 配置 PFX 时必填 |
| `ANDROID_KEYSTORE_BASE64` | Secret | Android 签名密钥库（`.jks` / `.keystore`）的 Base64 编码内容 | Android 签名必填 |
| `ANDROID_KEYSTORE_PASSWORD` | Secret | Android Keystore 密码 | Android 签名必填 |
| `ANDROID_KEY_ALIAS` | Secret | Android 签名密钥别名 | Android 签名必填 |
| `ANDROID_KEY_PASSWORD` | Secret | Android 签名密钥密码 | Android 签名必填 |
| `CROSSDESK_UPDATE_PRIVATE_KEY` | Secret | Ed25519 更新清单私钥（PEM），用于签名 `version.json` | 发布应用内更新必填 |
| `CROSSDESK_UPDATE_PUBLIC_KEY` | Variable | 对应的 Ed25519 公钥（64 位小写 hex），编译时嵌入双端客户端 | 发布应用内更新必填 |

### 1. 生成 Windows 自签代码签名证书（PowerShell）

在 Windows PowerShell 中执行以下命令生成有效期 10 年的代码签名证书，并导出 `.pfx` 与 `.cer`（公钥用于本机导入信任）：

```powershell
$pwd = ConvertTo-SecureString -String "请替换为你的高强度密码" -Force -AsPlainText
$cert = New-SelfSignedCertificate `
  -Type CodeSigningCert `
  -Subject "CN=CrossDesk Custom Self-Signed" `
  -KeyAlgorithm RSA `
  -KeyLength 2048 `
  -HashAlgorithm SHA256 `
  -CertStoreLocation "Cert:\CurrentUser\My" `
  -NotAfter (Get-Date).AddYears(10)

Export-PfxCertificate -Cert $cert -FilePath ".\crossdesk-win.pfx" -Password $pwd
Export-Certificate -Cert $cert -FilePath ".\crossdesk-win.cer"
[Convert]::ToBase64String([IO.File]::ReadAllBytes(".\crossdesk-win.pfx")) | Set-Clipboard
```

执行后，剪贴板内容即为 `WINDOWS_CERT_PFX_BASE64`。请离线妥善备份 `.pfx` 文件与密码，**切勿提交到 Git 仓库**。

### 2. 生成 Android Release Keystore

需要已安装 JDK 17+（`keytool`）：

```bash
keytool -genkeypair -v \
  -keystore crossdesk-android.jks \
  -alias crossdesk \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=CrossDesk Custom, O=Personal, C=CN"
```

将密钥库转为 Base64（PowerShell 示例）：

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes(".\crossdesk-android.jks")) | Set-Clipboard
```

将结果分别填入 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`（如 `crossdesk`）与 `ANDROID_KEY_PASSWORD`。同样请离线备份 `.jks` 文件，丢失后新包将无法覆盖旧 APK。

---

## 三、触发构建与版本覆盖升级

### 手动触发构建与发布

1. 按需进入仓库 **Actions**：
   - 仅构建 Windows 端：**Build Custom Windows (x64) → Run workflow**（发布独立标签 `windows-v<base>-<patch>`）
   - 仅构建 Android 端：**Build Custom Android (arm64) → Run workflow**（发布独立标签 `android-v<base>-<patch>`）
   - 双端可完全独立维护各自版本号与补丁号（默认读取 `.github/custom-versions.json`），也可并行触发；发布时共享合并后的最新 `version.json`。
2. 选择分支（通常为 `dev`）并设置参数：
   - `windows_version` / `android_version`：留空则读取 `.github/custom-versions.json` 中对应平台的基线版本；填写如 `1.7.12` 可临时覆盖。
   - `patch`：对应平台的独立补丁号（留空则读取 `.github/custom-versions.json`，范围 `0–99`）。**两端各自递增互不干扰**（例如 Windows 保持 `windows-v1.7.11-3`，Android 独立发布 `android-v1.7.11-4`、`android-v1.7.11-5`），Android 端同时自动递增 `versionCode` 确保手机无损覆盖安装。
   - `use_cuda`（仅 Windows）：默认 `true`，为 NVIDIA 显卡启用 CUDA 硬件编解码。
   - `publish_release`：默认 `true`，构建与签名通过后自动发布到对应平台的独立 GitHub Release 并合并更新已签名的 `version.json`。
   - `release_notes`：可选，本次发布的更新说明。
3. 发布完成后，对应平台用户在 **设置 → 关于 → 检查更新** 即可拉取到自己平台的新版本并原地覆盖升级（不会误提示另一端更新）。

也可以使用 GitHub CLI 单独触发：

```bash
# 仅构建并发布 Windows x64（独立标签 windows-v1.7.11-3）
gh workflow run build-custom-windows.yml --ref dev -f patch=3 -f use_cuda=true -f publish_release=true

# 仅构建并发布 Android arm64（独立标签 android-v1.7.11-4）
gh workflow run build-custom-android.yml --ref dev -f patch=4 -f publish_release=true
```

---

## 四、安装并信任 Windows 自签证书（可选）

使用自签 `.pfx` 签名时，安装包与二进制文件已有完整数字签名，但因为不是商业 CA 颁发，Windows 默认仍会提示「未知发布者」。在自己的 Windows 电脑上一次性信任公钥即可消除该提示：

**方式一（推荐）：运行仓库内置一键信任脚本**（直接从已签名的 `CrossDesk.exe` 或 `.cer` 提取公钥，无需接触 `.pfx` 私钥）：

```powershell
powershell -ExecutionPolicy Bypass -File .\apps\desktop\scripts\windows\trust_custom_cert.ps1
```

脚本会自动请求一次管理员权限，将公钥幂等导入本机 `LocalMachine\Root`（受信任的根证书颁发机构）与 `LocalMachine\TrustedPublisher`（受信任的发布者）并校验签名为 `Valid`。

**方式二：手动导入**

1. 双击生成证书时导出的 `crossdesk-win.cer`（或在已签名安装包右键「属性 → 数字签名 → 详细信息 → 查看证书 → 安装证书」）。
2. 选择 **本地计算机**（需管理员权限）。
3. 选择 **将所有的证书都放入下列存储 → 浏览 → 受信任的根证书颁发机构**，完成导入。

导入后，后续所有使用同一 `.pfx` 签名的自定义安装包都会被本机直接信任。

<!-- [custom] Local build instructions hidden; use GitHub Actions custom workflows instead.
---

## 五、本地构建参考（可选）

如果希望在本地直接编译而不走 GitHub Actions：

### Windows x64 被控端

环境要求：Visual Studio 2022（含 C++ 桌面开发与 Windows SDK）、Xmake ≥ 3.1.1、Git、NSIS、Python 3.9+。

```powershell
git submodule update --init --recursive
xmake f -v -p windows -a x64 -m release --CROSSDESK_PORTABLE=false --USE_CUDA=false -y
xmake b -vy crossdesk
./apps/desktop/scripts/windows/pkg.ps1 -Version v1.7.11 -Arch x64
```

安装包将生成于 `apps/desktop/scripts/windows/crossdesk-win-x64-v1.7.11.exe`。

### Android arm64 控制端

需在 **Linux 或 macOS** 环境下安装 JDK 17+、Android SDK Platform 36.1、Build Tools 36.0.0、NDK `28.2.13676358`、Xmake ≥ 3.1.1、CMake、Python 3.9+，具体命令参见 [apps/android/README.md](../apps/android/README.md#构建)。
-->
