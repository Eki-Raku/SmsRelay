from pathlib import Path
import sys, shutil, re
root = Path(sys.argv[1])
legacy = Path(sys.argv[2])
def sub(path, a, b):
 p=root/path
 s=p.read_text()
 assert s.count(a)==1,(path,a)
 p.write_text(s.replace(a,b))
sub('gradle.properties','VERSION_NAME=1.10.3','VERSION_NAME=0.6.0')
sub('gradle.properties','VERSION_CODE=27','VERSION_CODE=11')
sub('app/build.gradle.kts','applicationId = project.property("APP_ID").toString()', 'applicationId = "com.raku.smsrelay"')
versions='gradle/libs.versions.toml'
for k in ['compile','target']:
 sub(versions,f'app-build-{k}SDKVersion = "36"',f'app-build-{k}SDKVersion = "37"')
sub('app/build.gradle.kts','dependencies {','''dependencies {
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("org.eclipse.angus:jakarta.mail:2.0.5")
    testImplementation("junit:junit:4.13.2")''')
sub('app/build.gradle.kts','    dependenciesInfo {','''    packaging.resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
        pickFirsts += "/META-INF/{LICENSE.md,NOTICE.md}"
    }
    dependenciesInfo {''')
sub('app/src/main/AndroidManifest.xml','        <activity\n            android:name=".activities.SettingsActivity"', '        <activity android:name="com.raku.smsrelay.RelaySettingsActivity" android:exported="false" />\n\n        <activity\n            android:name=".activities.SettingsActivity"')
sub('app/src/main/kotlin/org/fossify/messages/activities/SettingsActivity.kt','        setContentView(binding.root)','''        setContentView(binding.root)
        binding.relaySettings.setOnClickListener {
            startActivity(Intent(this, com.raku.smsrelay.RelaySettingsActivity::class.java))
        }''')
sub('app/src/main/res/layout/activity_settings.xml','            <TextView\n                android:id="@+id/settings_color_customization_section_label"', '''            <Button
                android:id="@+id/relay_settings"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:text="@string/relay_settings" />

            <TextView
                android:id="@+id/settings_color_customization_section_label"''')
res=root/'app/src/main/res'
for locale,title in [('values','Email forwarding'),('values-zh-rCN','短信转发')]:
 (res/locale).mkdir(exist_ok=True)
 (res/locale/'relay.xml').write_text('<resources><string name="relay_settings">'+title+'</string></resources>\n')
for p in res.glob('values*/strings.xml'):
 s=p.read_text()
 p.write_text(re.sub(r'(<string name="app_launcher_name"[^>]*>).*?(</string>)',r'\g<1>SmsRelay\2',s))
shutil.copy(Path(__file__).with_name('RelaySettingsActivity.kt'),root/'app/src/main/java/com/raku/smsrelay/')
for p in (legacy/'app/src/test').rglob('*.kt'):
 if p.parent.name in ('mail','receiver') or p.name=='DedupeKeyTest.kt':
  dest=root/p.relative_to(legacy)
  dest.parent.mkdir(parents=True,exist_ok=True)
  shutil.copy(p,dest)
(root/'README.md').write_text("""# SmsRelay

基于 Fossify Messages 1.10.3 的 Android 短信和彩信客户端。通过设置中的邮件转发入口可选配 QQ SMTP，关闭转发也可正常使用短信功能。

短信客户端来自 [Fossify Messages](https://github.com/FossifyOrg/Messages/tree/60f3557be0cb5d8dfe472f2434a224236eb6620a)。本修改版沿用 SmsRelay 的应用标识、转发数据库与凭据存储。上游说明见 [README-Fossify.md](README-Fossify.md)，许可证见 LICENSE。
""")
