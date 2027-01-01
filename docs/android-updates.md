# Android 应用内更新

正式版每次新建主界面会话时异步检查一次。仅有兼容的新版本时在「今日」弹窗，离线、清单异常、系统不兼容或已是最新版时静默。点「稍后再说」或返回可关闭本次提示，旋转屏幕、切换页面和从后台恢复不会重复检查。下次重新启动可再次提示。

「今日 → 设置 → 关于有时 → 应用更新」显示当前版本，点整行可直接检查。若启动检查仍在进行，手动检查沿用这次请求并显示进度和结果。阅读说明后，点「下载更新」才会下载 APK。调试版通过开发工具更新。

1. Android 10 及以上会将校验通过的安装包保存到「下载」。点「打开下载列表」，找到弹窗显示的文件名。若列表打不开，可手动进入文件管理器的「下载」目录。
2. Android 8、9 或自动保存失败时，点「保存安装包」选择本机目录，再从文件管理器进入所选位置。取消选择后可重新选择，无需再次下载。
3. 点开本次保存的 APK，确认系统显示更新「有时」后再继续。若显示安装其他应用或签名不匹配，请取消，保留原应用和数据。更新后可删除下载的 APK。

Android 8 起[按来源管理安装授权](https://developer.android.com/reference/android/content/pm/PackageManager#canRequestPackageInstalls())。有时不再请求「安装未知来源的应用」，也不直接启动安装器。文件管理器打开 APK 时仍须遵守设备的安全检查。旧版若跳到「有时」的安装授权页，可以取消，待新版发布后从[正式发布页](https://github.com/yingjiedev/PILLBOX/releases/latest)下载同签名的新版本覆盖安装，无需卸载。

## 两条发布渠道

MailX 的 `docs/architecture/updater.md` 将 GitHub Latest 作为发布入口，通过 `scripts/updater-manifest.mjs` 生成清单，再用 `scripts/sync-cnb-release.mjs` 同步 CNB 附件。PILLBOX 沿用发布顺序和故障切换方式。Android 比较 `versionCode`，在保存到共享目录前核对 APK 及当前安装证书。

| 渠道 | 清单 | APK |
| --- | --- | --- |
| GitHub Release | `github.com/yingjiedev/PILLBOX/releases/latest/download/latest.json` | `github.com/yingjiedev/PILLBOX/releases/download/vX.Y.Z/Interlude-vX.Y.Z.apk` |
| CNB 国内镜像 | `cnb.cool/InterludeLab/Interlude/-/releases/latest/download/latest.json` | `cnb.cool/InterludeLab/Interlude/-/releases/download/vX.Y.Z/Interlude-vX.Y.Z.apk` |

从 v0.4.0 起的两条渠道都只提供 `Interlude-vX.Y.Z.apk`。应用内下载和保存使用同一文件名。`SHA256SUMS.txt` 只列出这一份 APK 和 `latest.json`。

v0.4.3 及更早版本的更新器仍会请求旧文件名，切换下载渠道也无法解决。请从 [CNB](https://cnb.cool/InterludeLab/Interlude/-/releases) 或 [GitHub](https://github.com/yingjiedev/PILLBOX/releases/latest) 手动下载比 v0.4.3 更新的正式版并覆盖安装一次，无需卸载。首次切换文件名后的版本应在更新说明中提示这一步。

启动和手动检查均优先使用 CNB 镜像 `InterludeLab/Interlude`。镜像未配置、清单请求出错、超时或无法解析时自动尝试 GitHub。合法清单显示已是最新时直接结束。镜像同步可能有延迟，可稍后再检查。界面隐藏来源，忽略旧版保存的首选源。下载失败时，备用渠道仍按已选版本的固定附件名请求，且必须通过同一大小和 SHA-256 校验。

正式版启动检查和手动检查仅通过 HTTPS 获取公开版本清单。请求携带发布附件路径，更新模块不读取药盒、经期、专注或提醒数据。下载先写入应用私有缓存，核对大小、SHA-256、包名、版本、最低系统版本及签名后才导出。Android 10 起通过 [MediaStore.Downloads](https://developer.android.com/training/data-storage/shared/media) 写完后再公开文件，旧系统或保存失败时使用[系统文件选择器](https://developer.android.com/training/data-storage/shared/documents-files#create-file)。两种方式都无需申请存储权限。

导出的 APK 仅含公开安装包，保留在用户选择的位置，清除应用数据不会删除它。校验失败、取消下载或导出成功后清理本次私有缓存，开始下载时清理超过 24 小时的更新缓存。缓存遵守应用的禁用备份策略。系统覆盖安装仍沿用原有的 `MY_PACKAGE_REPLACED` 提醒恢复入口。

## GitHub 标签发版

在 GitHub Actions 创建 `android-release` 环境，部署规则允许 `v*` 标签。将 v0.2.0 正式版使用的 Android 签名密钥配置为该环境的 Secrets，CI 会校验 APK 的证书指纹。

| Secret | 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 原正式签名 keystore 的 Base64 内容 |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | 正式签名密钥的别名 |
| `ANDROID_KEY_PASSWORD` | 签名密钥的密码 |

提高 Gradle 中的 `versionCode` 和 `versionName`，合并到 `main` 后，在相应提交上创建并推送 `vX.Y.Z` 标签。附注标签的正文直接显示在更新弹窗，最多 2000 字符。请写用户可见的变化，省略镜像名称与发版细节。轻量标签使用默认标题。

```sh
git tag -a v0.3.0 -m '更新说明'
git push origin refs/tags/v0.3.0
```

工作流构建、检查和签名 APK，核对标签与 APK 版本，校验新构建号高于历史发布版本。它将 APK、`latest.json` 和 `SHA256SUMS.txt` 上传到草稿，附件齐备后发布为 GitHub Latest，随后直接调用 CNB 镜像工作流。上传中断可重跑同一次标签发版，继续补齐工作流创建的草稿。发布完成后可单独重跑 CNB 镜像。

## 手动发布 GitHub Release

1. 提高 Gradle 的 `versionCode`，使用 `X.Y.Z` 格式的 `versionName`。沿用 v0.2.0 的正式签名构建 APK，文件命名为 `Interlude-vX.Y.Z.apk`。
2. 使用 Android SDK Build Tools 36.0.0、JDK 17 及 Node.js 22 以上版本。写一份最多 2000 字符的纯文本更新说明，并在 APK 所在目录生成附件。脚本从已签名 APK 提取版本、包名及 `minSdk`，核验正式证书，并生成 `latest.json` 和 `SHA256SUMS.txt`。

   ```sh
   node scripts/prepare-android-update.mjs Interlude-vX.Y.Z.apk release-notes.txt
   ```

3. 从对应提交打 `vX.Y.Z` 标签。在 GitHub Release 草稿上传 `Interlude-vX.Y.Z.apk`、`latest.json` 和 `SHA256SUMS.txt`。先模拟从已安装正式版进行覆盖安装，验证记录和提醒，再发布为正式 Latest。草稿和标记为 Pre-release 的版本不会从 Latest 下发。
4. 发布后用匿名请求检查 Latest 清单和版本固定的 APK 地址，核对摘要和构建号。遇到需要撤回的版本，从 GitHub Latest 移除该版并确认 CNB 工作流已同步。已经安装该版的用户靠同一证书、更高构建号的修复版升级。已下载并打开安装器的流程由设备端控制。

清单包含 `schema`（当前为 `1`）、`versionName`、`versionCode`、`minSdk`、`size`（字节）、`sha256` 和 `notes`。两条渠道直接分发相同的 APK 和清单。客户端根据所在渠道构造下载地址。

## CNB 镜像配置与重试

GitHub 标签工作流和 CNB 镜像新建发布时都使用 `Interlude vX.Y.Z` 作为标题。重新同步当前版本时，镜像脚本仅将 CNB 上完整匹配 `PILLBOX vX.Y.Z` 的旧标题改为 `Interlude vX.Y.Z`，并读回确认。自定义标题和 GitHub 发布标题保持不变。

1. 在 GitHub Actions 创建 `cnb-mirror` 环境，允许默认分支 `main` 和 `v*` 标签。在环境下添加 `CNB_TOKEN`，将 CNB 令牌的使用范围限于 `InterludeLab/Interlude`，授予 `repo-code:rw` 和 `repo-release:rw`。令牌仅供同步使用，APK 只包含镜像地址。
2. 标签发版完成后会直接调用 `Mirror Android release to CNB`。GitHub 上手动发布或撤回时也会运行此工作流。CNB 标签统一指向其独立 `release-assets` 分支的空根提交，GitHub 源码、源码分支和提交历史留在 GitHub。镜像依次确认 APK、校验和、许可证和清单可公开下载，然后设置 CNB Latest。CNB 发布正文不追加外部链接。附件 `LICENSE.txt` 仅包含仓库的许可证原文。再次同步时，脚本会移除旧版自动追加的正文尾部链接，并仅在许可证附件与旧版生成内容完全一致时移除下载地址。其他人工编辑的内容会保留。凭据未配置时，工作流会显示提示并跳过镜像。
3. GitHub Latest 变化时可在默认分支手动重跑，已验证的同名附件会复用。最新镜像被上游撤回时，工作流将其从 CNB Latest 移除，再同步当前正式版。
4. 首次启用后，从国内网络匿名验证清单和 APK，再在正式 APK 中验证默认检查、下载和系统安装。若 CNB 拉取真实附件或同步失败，在 Actions 中查看失败步骤并重跑。

迁移镜像仓库时，GitHub Actions 仓库变量 `CNB_REPOSITORY` 与构建参数 `-PpillboxCnbRepository=<公开 CNB 仓库路径>` 使用同一新路径。

## 下载与保存复验

Android 15（API 35）模拟器，使用合成版本和记录。在 360 × 800 dp、字号 1.0 和 320 × 720 dp、字号 2.0 下，更新模块各通过 16 项测试。复验了[新版提示](screenshots/android-updates/download-prompt.png)、[窄屏大字号](screenshots/android-updates/download-narrow.png)、[同名文件保存结果](screenshots/android-updates/download-saved.png)和[下载列表不可用](screenshots/android-updates/download-unavailable.png)。检查了键盘焦点、按钮语义、48 dp 触控区域、长说明滚动、保存失败重试和关闭路径。模拟器的下载目录已实测同名文件分别保存、内容一致及写入失败清理。

在同一模拟器打开系统下载列表，手动点开本地调试 APK 后，系统提示需授权的来源为「下载管理器」。取消授权，未进行覆盖安装。未授权的外部来源仍可能触发系统警告。Android 8、9 的文件选择器、厂商真机安装、正式签名包覆盖和 TalkBack 朗读待复验。

## 旧版启动检查与设置页复验

Android 15（API 35）模拟器，合成记录。启动提示用独立测试包和合成版本号 0.2.0 读取已发布的 0.3.0 清单。设置和关于页用测试证书签名的 0.3.0 Release 构建复验。

- 360 × 800 dp、字号 1.0 下，冷启动进入「今日」后显示[新版提示](screenshots/android-updates/auto-startup.png)。点「稍后再说」关闭，返回首页未重复弹窗。旧版发布说明正文提及镜像名称，应用没有来源标签或选择器。
- [设置首屏](screenshots/android-updates/auto-settings.png)把锁屏预览、提醒选项和说明放在同一张卡片内。切换到[详细提醒](screenshots/android-updates/settings-detail.png)后，卡片上方显示示例日期和药片信息。[关于有时](screenshots/android-updates/auto-about.png)显示版本、本机数据说明和清除入口。键盘焦点可移到应用更新。飞行模式下手动检查显示[重试入口](screenshots/android-updates/auto-offline.png)，恢复联网后重试得到[已是最新版](screenshots/android-updates/auto-current.png)。系统返回键可取消清除确认，再逐级返回设置和今日。
- 320 × 720 dp、字号 2.0 下，滚动到[关于有时入口](screenshots/android-updates/auto-narrow-settings.png)，点开后[更新与数据说明](screenshots/android-updates/auto-narrow-about.png)均可见。左上角返回后保留设置页滚动位置。两种视口下各通过 17 项设置和更新测试，覆盖提醒切换、清除确认、长说明、断网、请求复用、取消下载和安装授权重试。检查了触控尺寸和选中语义，TalkBack 朗读和厂商真机安装待复验。

## v0.3.0 开发验证

- Android 15（API 35）模拟器验证了正式构建的设置入口、飞行模式下的重试和返回今日页。使用合成发布清单复验了 320 dp 窄屏、2.0 字号、来源选中状态和主要操作的 48 dp 触控区域。
- 使用同一测试证书签名的 0.2.0 与 0.3.0 调试构建，验证了系统安装授权和覆盖安装。升级后读回药板、服药、出血、症状、专注和提醒设置，系统闹钟重新按合成计划排期。
- 用 v0.2.0 和 v0.3.0 正式 APK 验证同证书覆盖安装。GitHub 和 CNB 的公开附件及 Latest 清单已比对，详见[发布记录](release-record.md)。CNB 撤回流程使用模拟 API 验证，厂商真机安装仍待验证。

参考 [GitHub Release 下载链接](https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases)、[CNB OpenAPI](https://api.cnb.cool/swagger.json)、[CNB Release 文档](https://docs.cnb.cool/zh/build/internal-steps/git/release.html)、[Android 版本规则](https://developer.android.com/studio/publish/versioning)与 [Android 应用签名](https://developer.android.com/studio/publish/app-signing)。
