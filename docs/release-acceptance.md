# SmsRelay 0.6.0 发布验收

Fossify 负责默认短信角色、会话、短信和彩信；邮件转发只处理收到的 SMS，不转发彩信附件。保留旧版应用 ID、转发数据库和加密凭据。合并代码不等于通过发布验收。

## 本机构建（不使用 GitHub Actions）

使用 Android Studio 的 JDK、Android SDK 36 和项目自带的 Gradle Wrapper。在 Windows PowerShell 执行：

```powershell
.\gradlew.bat :app:testFossDebugUnitTest :app:assembleFossDebug :app:assembleFossRelease :app:lintFossDebug
if ($LASTEXITCODE -ne 0) { throw "Gradle failed: $LASTEXITCODE" }
Get-ChildItem app\build\outputs\apk\foss -Recurse -Filter *.apk |
    Get-FileHash -Algorithm SHA256
```

macOS/Linux 将 `.\gradlew.bat` 换成 `./gradlew`，用本机 SHA-256 工具记录 APK 摘要。归档提交 SHA、单测结果、两个 APK 的绝对路径和摘要。没有发布签名配置时，Release 产物不能作为覆盖升级证据；不要把密钥或签名配置提交到仓库。

构建后用以下命令核验 0.5.3 正式包和候选 APK 的应用 ID、版本号及签名证书：

```bash
scripts/verify-release-apk.sh <SDK-build-tools-目录> <0.5.3-正式APK> <候选APK>
```

Fastlane 的上游商店发布入口已移除。保留 `fastlane/metadata/` 供 Fossify 来源文档引用。保留 `docs/ios26-*` 和 `docs/images/ios26-*` 作为设计资料。`.workbuddy/`、根目录历史 `TEST_REPORT.md`、旧 HTTP 转发原型 `relay/` 和本地运行结果目录 `test-results/` 不纳入 Android 发布。

## 发布门槛

| 项目 | 操作与通过标准 |
| --- | --- |
| 签名 | 用 Android SDK 的 `apksigner verify --print-certs` 分别验证 0.5.3 正式 APK 和 0.6.0 候选 APK；候选必须签名有效，签名证书 SHA-256 与正式版一致。 |
| 覆盖升级 | 在测试机上先装 0.5.3，准备几条无敏感信息的历史记录和测试邮箱配置。不卸载，直接覆盖安装候选版；确认默认短信角色、历史记录、发件和收件设置仍在，且无需重填授权码即可通过测试邮件。Debug 包使用独立应用 ID，不能替代此步骤。 |
| 基础短信 | 分别用 SIM1、SIM2 收发普通短信和长短信；确认会话只出现一次，收信通知可用，点开能进入正确会话。禁止联系人权限后再收一条，确认普通收信仍可用。 |
| 彩信 | 打开运营商数据，分别走实际使用的 SIM 和运营商收发图片彩信，确认发送、下载、预览、通知和会话正常；不应发送转发邮件。 |
| 邮件链路 | 用测试邮箱验证关闭转发时只收短信；开启后普通短信只产生一封邮件；离线到恢复网络后最终到达。改收件地址但不保存时，测试按钮不能给旧地址发邮件。 |
| 失败与过滤 | 用无效的测试授权码制造一次失败，确认记录有原因并可重试。用假验证码文案测试不发送邮件、历史标为已过滤且无重试按钮；短信本身仍可在本机查看。 |

每项填「通过／失败／未验证」，并记录设备、Android 版本和运营商。未完成签名、覆盖升级或实卡验收，不标记为可发布。
