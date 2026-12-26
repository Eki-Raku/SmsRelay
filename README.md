# SmsRelay

基于 Fossify Messages 1.10.3 的 Android 短信和彩信客户端。通过设置中的邮件转发入口可选配 QQ SMTP，关闭转发也可正常使用短信功能。

## 邮件转发

在「设置 → 短信转发」开启「用收件邮箱发给自己」，填写一个 QQ 邮箱和该邮箱的 SMTP 授权码，启用邮件转发后保存。已有双邮箱配置会保留，开启此选项后，原收件邮箱同时用于登录和收发邮件。更换发件账号需在手机上填写新账号的授权码。关闭此选项可以分别填写发件与收件地址。

用「发送测试邮件」检查收件箱，测试邮件不包含短信。启用邮件转发后，默认全文转发新收到的短信，包括验证码和口令。关闭「转发验证码和口令」并保存，可跳过关键词识别出的整条短信，识别可能有遗漏。请使用仅本人能访问的收件邮箱。升级后会沿用已保存的转发开关和邮箱，旧版未转发的历史短信不会补发。

「查看转发记录」中的「服务器已接收」表示 QQ SMTP 接受了邮件，收件箱的最终投递状态需要在邮箱确认。普通邮件的主题包含「短信信使」和短信接收时间。找不到时，按转发时间对照 QQ 邮箱「自助查询」中的发信和收信记录，查看是否有退信、拦截或收件规则生效。「投递结果未知」表示服务器可能已接收邮件，应用会停止自动重试以避免重复投递。

只更换授权码会保留队列。更改收发邮箱会暂停旧任务，在「查看转发记录」点「重新投递」，确认当前收件地址后再发送。关闭转发或清除授权码会作废旧任务。未完成的转发副本在创建超过 7 天后由下次维护清理，投递结果未知的任务不会重发。

首页直接搜索系统短信和彩信文字，另含本机定时消息。输入至少两个字符，消息和会话各显示最近 200 条命中。系统限制查询时会提示结果不完整，可稍后重试。

短信广播触发入队，[WorkManager](https://developer.android.com/develop/background-work/background-tasks/persistent) 负责后台发送及重试。应用不再运行空闲常驻服务。新短信和投递失败仍会通知，旧版 Android 可能在实际发送时显示静默进度。

## Android 界面

正式支持简体中文和英文。系统使用其他语言时，界面默认显示英文。上游的其他翻译保存在 [app/src/upstream/res](app/src/upstream/res)，不参与当前构建。

现有 Android Views 采用 [Material 3](https://m3.material.io/) 的颜色角色、[动效](https://m3.material.io/styles/motion/easing-and-duration/tokens-specs)和[触控目标](https://developer.android.com/guide/topics/ui/accessibility/apps)规范。共享主题、组件与动效位于 [ui](app/src/main/java/com/raku/smsrelay/ui)，旧版 iOS 设计文档仅供历史参考。

短信客户端来自 [Fossify Messages](https://github.com/FossifyOrg/Messages/tree/60f3557be0cb5d8dfe472f2434a224236eb6620a)。本修改版沿用 SmsRelay 的应用标识、转发数据库与凭据存储。上游说明见 [README-Fossify.md](README-Fossify.md)，许可证见 LICENSE。
