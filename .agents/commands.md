# CrossDesk 本地校验与云端构建命令

## 本地环境说明
- 开发机通常只有 **Python** 与 **Git**（无本地 `xmake`、MSVC `cl`、`javac` 或 Android SDK/NDK）；C++/Slint/Java 编译与签名全部由 GitHub Actions 云端完成。
- Windows PowerShell 下命令为 `python`（Linux CI 下为 `python3`）。

## 常用本地校验（PowerShell）

```powershell
# 1. 基础客户端版本一致性（Windows options.lua 与 Android gradle.properties）
python scripts/version.py check client
python scripts/version.py show desktop --field version

# 2. 本地化资源完整性与生成物同步检查
python localization/generate.py --check

# 3. 更新清单合并与 Ed25519 签验单元测试
python -m unittest discover -s .github/scripts -p "test_update_version_manifest.py" -v

# 3b. 仓库卫生与架构边界回归测试（死依赖、fa_solid_900.h 单 TU、wire 边界、Spinner 等）
python -m unittest discover -s scripts -p "test_repo_hygiene.py" -v

# 4. Android 第三方许可生成校验（输出到已忽略的 apps/android/app/build/）
python apps/android/scripts/generate_notices.py

# 5. Android 触摸光标 XML 生成校验（用后删除临时目录）
python scripts/generate_mobile_cursors.py android "$env:TEMP\cd_cursors_check"
Remove-Item -Recurse -Force "$env:TEMP\cd_cursors_check"

# 6. PRIVACY.md 格式校验（LF 换行 + ## 中文 / ## English 标记）
python -c "from pathlib import Path; b=Path('PRIVACY.md').read_bytes(); s=b.decode('utf-8'); assert b'\r\n' not in b and '## 中文' in s and '## English' in s; print('PRIVACY.md OK')"

# 7. GitHub Actions 工作流 YAML 语法校验
python -c "import yaml, pathlib; [yaml.safe_load(p.read_text(encoding='utf-8')) for p in pathlib.Path('.github/workflows').glob('*.yml')]; print('Workflow YAML OK')"
```

> 注：`.github/scripts/test_xmake_version_check.py` 依赖 POSIX `bash`，在 Windows PowerShell 上会失败，仅在 Linux CI 中运行。

## 云端签名构建与发布

1. 修改定制补丁号：编辑 `.github/custom-versions.json`（`windows.patch` / `android.patch` 各自独立递增）。
2. 推送到 `origin/dev`。
3. 手动触发工作流（可单端或并行触发）：
   - Windows x64：`.github/workflows/build-custom-windows.yml` → 产出 `windows-v<base>-<patch>` Release。
   - Android arm64：`.github/workflows/build-custom-android.yml`（复用 `build-android.yml` 与 `sign-android.yml`）→ 产出 `android-v<base>-<patch>` Release。
4. 两工作流通过共享并发组 `crossdesk-custom-release-publish` 串行更新最新 Release 上的合并 Ed25519 签名 `version.json`。
