# SmsRelay 发布验收

本清单适用于 0.7.0 后的工作树。每次记录实际提交、版本号、设备、Android 版本、运营商、结果与脱敏证据。0.6.0 的强制过滤规则仅供[历史回查](release-acceptance-0.6.0.md)。

## 本地构建

使用 Android SDK 36 和仓库中的 Gradle Wrapper。构建及 Lint 使用 Android Studio 自带 JBR，Detekt 单独使用 JDK 17。执行前用 `java -version` 和 `gradlew --version` 核对实际 JVM。Windows 示例使用 PowerShell。

```powershell
.\gradlew.bat --continue :app:testFossDebugUnitTest :app:assembleFossDebug :app:assembleFossDebugAndroidTest :app:lintFossDebug :app:assembleFossRelease
if ($LASTEXITCODE -ne 0) { throw "Review the failed Gradle tasks" }
Get-ChildItem app\build\outputs\apk\foss -Recurse -Filter *.apk | Get-FileHash -Algorithm SHA256

# 在已设置 JAVA_HOME 指向 JDK 17 的终端执行
.\gradlew.bat :app:detekt
if ($LASTEXITCODE -ne 0) { throw "Review Detekt findings" }
```

单列单测通过、失败和跳过数。Windows 无权创建符号链接时，必须在 Android 补跑真实文件链接测试。在隔离的模拟器安装同一工作树的 Debug APK 和 androidTest APK 后，用指定设备序列号执行。

```powershell
adb.exe -s <serial> shell am instrument -w com.raku.smsrelay.debug.test/androidx.test.runner.AndroidJUnitRunner
```

系统收件箱用例需要专用、无个人数据的断网模拟器，且应用已持有默认短信角色、未启用转发。用 `-e testInbox true` 显式启用。它会把合成短信交给接收器的处理函数并核查系统收件箱行数，测试数据保留在该模拟器中供查看。单列此结果与无线网络投递、系统广播、真实 SMTP 的验收结果。

```powershell
adb.exe -s <serial> shell am instrument -w -e testInbox true com.raku.smsrelay.debug.test/androidx.test.runner.AndroidJUnitRunner
```

核对 APK 和系统应用语言列表只有英文、简体中文。切换到其他语言时检查英文回退。标准字号和 1.6 倍字体分别在 320 dp、384 dp 宽度下检查设置入口，确认标题、说明和状态完整，且空白分隔线不会夹在隐藏选项之间。

保存 Lint 和 Detekt 的活动问题与已有基线数，检查两套 Room schema 的差异。不要把发布密钥、测试授权码或实际短信存进验收材料。Release 构建保留自动 Lint 检查。

## 验收场景

| 项目 | 通过条件 |
| --- | --- |
| 正式签名 | 用 `scripts/verify-release-apk.sh <SDK-build-tools-目录> <上一正式APK> <候选APK>` 验证应用 ID、合法签名、证书一致和递增版本号。 |
| 覆盖升级 | 以 0.6.1 和最近正式版为起点，保留默认短信角色、草稿、定时消息、回收站、群发回执和邮箱设置。转发总开关沿用原值，不补发旧版已过滤历史。Debug 覆盖测试单独记录。 |
| 短信 | 双卡分别收发普通和长短信，核对合并、通知、会话定位。拒绝联系人权限后继续验证收信。 |
| 草稿与分享 | 打开预填正文含加号、百分号、与号的短信链接，核对号码、正文及显式草稿的优先级。分享单个或多个附件，核对顺序并检查空附件。仅检查草稿，无需发送。 |
| 彩信 | 运营商数据下收发图片，检查下载、预览、通知与会话。彩信不进入邮件队列。 |
| 搜索 | 至少 151 个会话，一个会话至少 51 条。搜索最早一条并点击跳转。测试回收站、定时、彩信、通配符、无命中、主题切换及大字号。 |
| 转发范围 | 只用虚构文案。总开关关闭时无邮件。开启时默认全文转发，关闭“转发验证码和口令”并保存后，命中规则的短信在本机可看，转发副本不含正文，历史无重试。普通通知仍可发送。 |
| 配置保护 | 将有效地址改为 `audit@.`，保存报错，旧配置、版本和队列不变。未保存时禁止发测试邮件。 |
| 排队与改投 | 离线建立任务。只换授权码保留任务。改收发地址后旧任务暂停，取消重试不改状态。核对新收件邮箱并确认后仅重新排队一次，旧 Worker 无法领取。关闭转发或清除授权码后不能恢复旧任务。 |
| 投递与保留 | 区分 SMTP 已接收、邮件最终入箱和投递未知。未知禁止重试。中断发送超过 7 天后运行维护时清正文、来源和 SIM 信息。摘要取最新真实短信，展开 1,000 条失败记录时每页最多 10 条。 |
| 现场核验 | 自有测试邮箱核对离线恢复、认证失败后重试、服务器接收、退信、拦截及最终收件。实卡与线上邮件分别记录结果。 |

各项填写通过、失败或未验证。构建、Debug 升级和模拟传输均不能证明生产签名、正式升级或运营商收发已通过。
