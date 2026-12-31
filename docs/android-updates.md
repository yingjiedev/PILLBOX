# Android 应用内更新

在「今日 → 设置 → 应用更新」可以查看当前版本、检查更新、阅读说明，再下载并启动 Android 安装器。若系统要求授权，在系统设置中允许此应用安装更新，返回后重新点「安装更新」。调试版通过开发工具更新。已安装 v0.2.0 的用户需从发布页下载首个带更新入口的正式 APK，直接覆盖安装即可保留本机记录。

## 两条发布渠道

MailX 的 `docs/architecture/updater.md` 将 GitHub Latest 作为发布入口，通过 `scripts/updater-manifest.mjs` 生成清单，再用 `scripts/sync-cnb-release.mjs` 同步 CNB 附件。PILLBOX 沿用发布顺序和故障切换方式。Android 比较 `versionCode`，在交给系统安装前核对 APK 及当前安装证书。

| 渠道 | 清单 | APK |
| --- | --- | --- |
| GitHub Release | `github.com/yingjiedev/PILLBOX/releases/latest/download/latest.json` | `github.com/yingjiedev/PILLBOX/releases/download/vX.Y.Z/PILLBOX-X.Y.Z.apk` |
| CNB 国内镜像 | `cnb.cool/InterludeLab/Interlude/-/releases/latest/download/latest.json` | `cnb.cool/InterludeLab/Interlude/-/releases/download/vX.Y.Z/PILLBOX-X.Y.Z.apk` |

GitHub 是默认首选源，正式 APK 中已配置 `InterludeLab/Interlude` 作为 CNB 镜像。用户可选择并保存首选源。首选清单请求出错、超时或无法解析时才使用备用源。合法清单显示已是最新时直接结束。镜像同步有延迟，用户也可以手动切换检查。下载失败时，备用渠道仍按已选版本的固定附件名请求，且必须通过同一大小和 SHA-256 校验。

更新仅在用户操作时请求公开 HTTPS 地址。请求携带发布附件路径，更新模块不读取药盒、经期、专注或提醒数据。只在应用私有缓存暂存 APK，通过 FileProvider 临时授权系统安装器读取。校验失败和取消下载会清理本次文件，开始下载时清理超过 24 小时的更新缓存。缓存和首选源设置遵守应用的禁用备份策略。系统覆盖安装仍沿用原有的 `MY_PACKAGE_REPLACED` 提醒恢复入口。

## GitHub 标签发版

在 GitHub Actions 创建 `android-release` 环境，部署规则允许 `v*` 标签。将 v0.2.0 正式版使用的 Android 签名密钥配置为该环境的 Secrets，CI 会校验 APK 的证书指纹。

| Secret | 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 原正式签名 keystore 的 Base64 内容 |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | 正式签名密钥的别名 |
| `ANDROID_KEY_PASSWORD` | 签名密钥的密码 |

提高 Gradle 中的 `versionCode` 和 `versionName`，合并到 `main` 后，在相应提交上创建并推送 `vX.Y.Z` 标签。附注标签的正文作为更新说明，最多 2000 字符。轻量标签使用默认标题。

```sh
git tag -a v0.3.0 -m '更新说明'
git push origin refs/tags/v0.3.0
```

工作流构建、检查和签名 APK，核对标签与 APK 版本，校验新构建号高于历史发布版本。它将 APK、`latest.json` 和 `SHA256SUMS.txt` 上传到草稿，附件齐备后发布为 GitHub Latest，随后直接调用 CNB 镜像工作流。上传中断可重跑同一次标签发版，继续补齐工作流创建的草稿。发布完成后可单独重跑 CNB 镜像。

## 手动发布 GitHub Release

1. 提高 Gradle 的 `versionCode`，使用 `X.Y.Z` 格式的 `versionName`。沿用 v0.2.0 的正式签名构建 APK，文件命名为 `PILLBOX-X.Y.Z.apk`。
2. 使用 Android SDK Build Tools 36.0.0、JDK 17 及 Node.js 22 以上版本。写一份最多 2000 字符的纯文本更新说明，并在 APK 所在目录生成附件。脚本从已签名 APK 提取版本、包名及 `minSdk`，核验正式证书，并生成 `latest.json` 和 `SHA256SUMS.txt`。

   ```sh
   node scripts/prepare-android-update.mjs PILLBOX-X.Y.Z.apk release-notes.txt
   ```

3. 从对应提交打 `vX.Y.Z` 标签。在 GitHub Release 草稿上传 APK、`latest.json` 和 `SHA256SUMS.txt`。先模拟从已安装正式版进行覆盖安装，验证记录和提醒，再发布为正式 Latest。草稿和标记为 Pre-release 的版本不会从 Latest 下发。
4. 发布后用匿名请求检查 Latest 清单和版本固定的 APK 地址，核对摘要和构建号。遇到需要撤回的版本，从 GitHub Latest 移除该版并确认 CNB 工作流已同步。已经安装该版的用户靠同一证书、更高构建号的修复版升级。已下载并打开安装器的流程由设备端控制。

清单包含 `schema`（当前为 `1`）、`versionName`、`versionCode`、`minSdk`、`size`（字节）、`sha256` 和 `notes`。两条渠道直接分发相同的 APK 和清单。客户端根据所在渠道构造下载地址。

## CNB 镜像配置与重试

1. 在 GitHub Actions 创建 `cnb-mirror` 环境，允许默认分支 `main` 和 `v*` 标签。在环境下添加 `CNB_TOKEN`，将 CNB 令牌的使用范围限于 `InterludeLab/Interlude`，授予 `repo-code:rw` 和 `repo-release:rw`。令牌仅供同步使用，APK 只包含镜像地址。
2. 标签发版完成后会直接调用 `Mirror Android release to CNB`。GitHub 上手动发布或撤回时也会运行此工作流。CNB 标签统一指向其独立 `release-assets` 分支的空根提交，GitHub 源码、源码分支和提交历史留在 GitHub。镜像依次确认 APK、校验和、许可证和清单可公开下载，然后设置 CNB Latest。CNB 发布正文不追加外部链接。附件 `LICENSE.txt` 仅包含仓库的许可证原文。再次同步时，脚本会移除旧版自动追加的正文尾部链接，并仅在许可证附件与旧版生成内容完全一致时移除下载地址。其他人工编辑的内容会保留。凭据未配置时，工作流会显示提示并跳过镜像。
3. GitHub Latest 变化时可在默认分支手动重跑，已验证的同名附件会复用。最新镜像被上游撤回时，工作流将其从 CNB Latest 移除，再同步当前正式版。
4. 首次启用后，从国内网络匿名验证清单和 APK，再在支持双源的正式 APK 中选择 CNB 验证检查、下载和系统安装。若 CNB 拉取真实附件或同步失败，在 Actions 中查看失败步骤并重跑。

迁移镜像仓库时，GitHub Actions 仓库变量 `CNB_REPOSITORY` 与构建参数 `-PpillboxCnbRepository=<公开 CNB 仓库路径>` 使用同一新路径。

## 开发验证

- Android 15（API 35）模拟器验证了正式构建的设置入口、飞行模式下的重试和返回今日页。使用合成发布清单复验了 320 dp 窄屏、2.0 字号、来源选中状态和主要操作的 48 dp 触控区域。
- 使用同一测试证书签名的 0.2.0 与 0.3.0 调试构建，验证了系统安装授权和覆盖安装。升级后读回药板、服药、出血、症状、专注和提醒设置，系统闹钟重新按合成计划排期。
- 用 v0.2.0 和 v0.3.0 正式 APK 验证同证书覆盖安装。GitHub 和 CNB 的公开附件及 Latest 清单已比对，详见[发布记录](release-record.md)。CNB 撤回流程使用模拟 API 验证，厂商真机安装仍待验证。

参考 [GitHub Release 下载链接](https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases)、[CNB OpenAPI](https://api.cnb.cool/swagger.json)、[CNB Release 文档](https://docs.cnb.cool/zh/build/internal-steps/git/release.html)、[Android 版本规则](https://developer.android.com/studio/publish/versioning)、[Android 应用签名](https://developer.android.com/studio/publish/app-signing)与 [FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider)。
