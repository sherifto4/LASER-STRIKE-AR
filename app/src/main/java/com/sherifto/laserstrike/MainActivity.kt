package com.sherifto.laserstrike

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val BackgroundTop = Color(0xFF070A16)
private val BackgroundBottom = Color(0xFF111D35)
private val Panel = Color(0xFF17243D)
private val Neon = Color(0xFF62E8FF)
private val Muted = Color(0xFFB9C4D8)
private val Purple = Color(0xFF6554FF)

private enum class GameScreen {
    HOME, PRACTICE, HOST, JOIN, WEAPONS, SETTINGS, GUIDE, DIAGNOSTICS, ROOM
}

class MainActivity : ComponentActivity() {
    private var cameraPermissionGranted by mutableStateOf(false)

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            cameraPermissionGranted = granted
            ErrorLogger.logInfo(
                this,
                if (granted) "تم منح إذن الكاميرا" else "رفض المستخدم إذن الكاميرا"
            )
        }

    override fun onResume() {
        super.onResume()
        cameraPermissionGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ErrorLogger.install(this)
        ErrorLogger.logInfo(this, "بدأ تشغيل التطبيق")
        cameraPermissionGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        setContent {
            var screen by remember { mutableStateOf(GameScreen.HOME) }
            var selectedWeapon by remember { mutableStateOf("البندقية") }
            var roomCode by remember { mutableStateOf("4821") }
            var joinCode by remember { mutableStateOf("") }
            var soundEnabled by remember { mutableStateOf(true) }
            var vibrationEnabled by remember { mutableStateOf(true) }
            var lowGraphics by remember { mutableStateOf(false) }
            var health by remember { mutableIntStateOf(100) }
            var heat by remember { mutableIntStateOf(0) }
            var shots by remember { mutableIntStateOf(0) }
            var report by remember { mutableStateOf(ErrorLogger.getReport(this@MainActivity)) }

            MaterialTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(BackgroundTop, BackgroundBottom))),
                    color = Color.Transparent
                ) {
                    if (screen == GameScreen.PRACTICE) {
                        LaserCameraScreen(\n                            onBack = { screen = GameScreen.HOME },\n                            selectedWeapon = selectedWeapon,\n                            soundEnabled = soundEnabled,\n                            vibrationEnabled = vibrationEnabled,\n                            lowGraphics = lowGraphics\n                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                        if (screen != GameScreen.HOME) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        screen = when (screen) {
                                            GameScreen.ROOM -> GameScreen.HOME
                                            else -> GameScreen.HOME
                                        }
                                    },
                                    modifier = Modifier.testTag("back_home_button")
                                ) { Text("رجوع للرئيسية") }
                                Spacer(Modifier.weight(1f))
                                Text("LASER STRIKE AR", color = Neon, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(10.dp))
                        }

                        when (screen) {
                            GameScreen.HOME -> HomeScreen(
                                onPractice = { screen = GameScreen.PRACTICE },
                                onHost = { screen = GameScreen.HOST },
                                onJoin = { screen = GameScreen.JOIN },
                                onWeapons = { screen = GameScreen.WEAPONS },
                                onSettings = { screen = GameScreen.SETTINGS },
                                onGuide = { screen = GameScreen.GUIDE },
                                onDiagnostics = {\n                                    report = ErrorLogger.getReport(this@MainActivity)\n                                    screen = GameScreen.DIAGNOSTICS\n                                }
                            )
                            GameScreen.PRACTICE -> Unit
                            GameScreen.HOST -> HostScreen(
                                code = roomCode,
                                onCreate = { screen = GameScreen.ROOM }
                            )
                            GameScreen.JOIN -> JoinScreen(
                                code = joinCode,
                                onCodeChange = { joinCode = it.take(4).filter { digit -> digit.isDigit() } },
                                onJoin = { if (joinCode.length == 4) { roomCode = joinCode; screen = GameScreen.ROOM } }
                            )
                            GameScreen.ROOM -> RoomScreen(code = roomCode)
                            GameScreen.WEAPONS -> WeaponsScreen(
                                selected = selectedWeapon,
                                onSelect = { selectedWeapon = it }
                            )
                            GameScreen.SETTINGS -> SettingsScreen(
                                sound = soundEnabled,
                                vibration = vibrationEnabled,
                                lowGraphics = lowGraphics,
                                onSound = { soundEnabled = it },
                                onVibration = { vibrationEnabled = it },
                                onLowGraphics = { lowGraphics = it }
                            )
                            GameScreen.GUIDE -> GuideScreen()
                            GameScreen.DIAGNOSTICS -> DiagnosticsScreen(
                                cameraGranted = cameraPermissionGranted,
                                report = report,
                                onRequestCamera = {
                                    ErrorLogger.logInfo(this@MainActivity, "طلب إذن الكاميرا")
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                onCopy = {
                                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("تقرير التشخيص", report))
                                    Toast.makeText(this@MainActivity, "تم نسخ التقرير", Toast.LENGTH_SHORT).show()
                                },
                                onShare = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "LASER STRIKE AR diagnostics")
                                        putExtra(Intent.EXTRA_TEXT, report)
                                    }
                                    startActivity(Intent.createChooser(shareIntent, "مشاركة تقرير التشخيص"))
                                },
                                onClear = {
                                    ErrorLogger.clear(this@MainActivity)
                                    report = ErrorLogger.getReport(this@MainActivity)
                                },
                                onTestError = {
                                    ErrorLogger.logError(
                                        this@MainActivity,
                                        "خطأ تجريبي",
                                        IllegalStateException("هذا خطأ تجريبي مقصود وليس عطلاً حقيقياً")
                                    )
                                    report = ErrorLogger.getReport(this@MainActivity)
                                },
                                deviceInfo = getDeviceInformation()
                            )
                        }
                        Text(
                            "SHERIFTO  •  نسخة تطوير تجريبية",
                            color = Color(0xFF687995),
                            fontSize = 10.sp,
                            modifier = Modifier.padding(top = 18.dp, bottom = 8.dp)
                        )
                        }
                    }
                }
            }
        }
    }

    private fun getDeviceInformation(): String {
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "غير معروف"
        } catch (_: Exception) { "غير معروف" }
        return "الجهاز: ${Build.MANUFACTURER} ${Build.MODEL}\nAndroid: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nإصدار التطبيق: $version"
    }
}

@androidx.compose.runtime.Composable
private fun HomeScreen(
    onPractice: () -> Unit,
    onHost: () -> Unit,
    onJoin: () -> Unit,
    onWeapons: () -> Unit,
    onSettings: () -> Unit,
    onGuide: () -> Unit,
    onDiagnostics: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("LASER", color = Neon, fontSize = 42.sp, fontWeight = FontWeight.Black, letterSpacing = 5.sp, modifier = Modifier.testTag("app_title"))
        Text("STRIKE  AR", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
        Text("ميدان المعركة يبدأ من هنا", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("جاهز للتحدي؟", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("ليزر تاج • واقع معزز • لاعب ضد لاعب", color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
                PrimaryAction("▶  تجربة فردية", "home_practice_button", onPractice)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryAction("إنشاء غرفة", "home_host_button", onHost, Modifier.weight(1f))
                    SecondaryAction("انضمام", "home_join_button", onJoin, Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("تجهيزات اللعبة", color = Neon, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Start))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            MenuTile("🔫", "الأسلحة", "home_weapons_button", onWeapons, Modifier.weight(1f))
            MenuTile("⚙", "الإعدادات", "home_settings_button", onSettings, Modifier.weight(1f))
            MenuTile("ⓘ", "طريقة اللعب", "home_guide_button", onGuide, Modifier.weight(1f))
        }
        OutlinedButton(onClick = onDiagnostics, modifier = Modifier.fillMaxWidth().padding(top = 10.dp).testTag("home_diagnostics_button")) {
            Text("تشخيص الجهاز والأخطاء", color = Muted)
        }
        Text("100 صحة  •  أفضل 3 من 5  •  جولات 90 ثانية", color = Color(0xFF91A4C2), fontSize = 11.sp, modifier = Modifier.padding(top = 14.dp))
    }
}

@androidx.compose.runtime.Composable
private fun PrimaryAction(label: String, tag: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().height(50.dp).testTag(tag), colors = ButtonDefaults.buttonColors(containerColor = Purple), shape = RoundedCornerShape(14.dp)) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@androidx.compose.runtime.Composable
private fun SecondaryAction(label: String, tag: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = onClick, modifier = modifier.height(48.dp).testTag(tag), shape = RoundedCornerShape(12.dp)) {
        Text(label, color = Neon, fontSize = 13.sp)
    }
}

@androidx.compose.runtime.Composable
private fun MenuTile(emoji: String, label: String, tag: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(emoji, fontSize = 23.sp)
            OutlinedButton(onClick = onClick, modifier = Modifier.padding(top = 5.dp).testTag(tag)) {
                Text(label, color = Color.White, fontSize = 11.sp)
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun ScreenHeading(title: String, subtitle: String) {
    Text(title, color = Neon, fontSize = 25.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 8.dp))
    Text(subtitle, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp, bottom = 16.dp))
}

@androidx.compose.runtime.Composable
private fun PracticeScreen(health: Int, heat: Int, shots: Int, weapon: String, onFire: () -> Unit, onCool: () -> Unit, onReset: () -> Unit) {
    ScreenHeading("ساحة التدريب", "محاكاة واجهة اللعب — الكاميرا والتصويب الحقيقيان لم يُفعّلا بعد")
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF101B2E)), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("◉", color = Neon, fontSize = 68.sp)
            Text("منطقة التصويب التجريبية", color = Color.White, fontWeight = FontWeight.Bold)
            Text("لا توجد إصابات حقيقية في هذا الوضع", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("الصحة  $health / 100", color = Color(0xFF78E6A5), fontWeight = FontWeight.Bold)
                Text("الطلقات  $shots", color = Color.White)
            }
            Text("حرارة السلاح  $heat%", color = if (heat >= 100) Color(0xFFFF7777) else Neon, modifier = Modifier.align(Alignment.Start).padding(top = 10.dp))
            androidx.compose.material3.LinearProgressIndicator(progress = { heat / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 5.dp), color = if (heat >= 100) Color.Red else Neon)
            Text("السلاح الحالي: $weapon", color = Muted, modifier = Modifier.padding(top = 12.dp))
            PrimaryAction("إطلاق تجريبي  •  FIRE", "practice_fire_button", onFire)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryAction("تبريد السلاح", "practice_cool_button", onCool, Modifier.weight(1f))
                SecondaryAction("إعادة التجربة", "practice_reset_button", onReset, Modifier.weight(1f))
            }
            if (heat >= 100) Text("السلاح ساخن — اضغط تبريد السلاح", color = Color(0xFFFF8888), modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@androidx.compose.runtime.Composable
private fun HostScreen(code: String, onCreate: () -> Unit) {
    ScreenHeading("إنشاء مباراة", "جهّز غرفة لعب محلية مع صديقك")
    InfoCard("استضافة مباراة", "سيكون هاتفك هو المضيف المسؤول عن حالة المباراة.")
    InfoCard("إعدادات الجولة", "100 نقطة صحة • 90 ثانية • أفضل 3 جولات من 5")
    InfoCard("الاتصال", "اللعب الجماعي عبر Wi-Fi أو نقطة الاتصال سيُفعّل في مرحلة الشبكات.")
    PrimaryAction("إنشاء غرفة تجريبية", "host_create_button", onCreate)
}

@androidx.compose.runtime.Composable
private fun JoinScreen(code: String, onCodeChange: (String) -> Unit, onJoin: () -> Unit) {
    ScreenHeading("الانضمام لمباراة", "أدخل رمز الغرفة المكوّن من 4 أرقام")
    OutlinedTextField(value = code, onValueChange = onCodeChange, label = { Text("رمز الغرفة") }, modifier = Modifier.fillMaxWidth().testTag("join_code_input"), singleLine = true)
    Text("هذه واجهة تجريبية؛ لن يتم الاتصال بمضيف حقيقي قبل تنفيذ الشبكات.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 12.dp))
    PrimaryAction("متابعة", "join_continue_button", onJoin)
}

@androidx.compose.runtime.Composable
private fun RoomScreen(code: String) {
    ScreenHeading("غرفة المباراة", "الردهة التجريبية")
    InfoCard("رمز الغرفة", code)
    InfoCard("اللاعبون", "أنت  •  بانتظار اللاعب الثاني")
    InfoCard("حالة الاتصال", "تجريبي — لم يتم إنشاء اتصال شبكي بعد")
}

@androidx.compose.runtime.Composable
private fun WeaponsScreen(selected: String, onSelect: (String) -> Unit) {
    ScreenHeading("مخزن الأسلحة", "اختر سلاحك للتجربة")
    WeaponCard("المسدس", "10 ضرر • 3 طلقات/ث • حرارة 8", selected == "المسدس") { onSelect("المسدس") }
    WeaponCard("البندقية", "7 ضرر • 6 طلقات/ث • حرارة 5", selected == "البندقية") { onSelect("البندقية") }
    WeaponCard("القناص", "35 ضرر • 0.8 طلقة/ث • حرارة 30", selected == "القناص") { onSelect("القناص") }
}

@androidx.compose.runtime.Composable
private fun WeaponCard(name: String, details: String, selected: Boolean, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = if (selected) Color(0xFF263B60) else Panel), shape = RoundedCornerShape(15.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, color = if (selected) Neon else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(details, color = Muted, fontSize = 12.sp)
            }
            OutlinedButton(onClick = onClick, modifier = Modifier.testTag("weapon_$name")) { Text(if (selected) "محدد" else "اختيار", color = Neon) }
        }
    }
}

@androidx.compose.runtime.Composable
private fun SettingsScreen(sound: Boolean, vibration: Boolean, lowGraphics: Boolean, onSound: (Boolean) -> Unit, onVibration: (Boolean) -> Unit, onLowGraphics: (Boolean) -> Unit) {
    ScreenHeading("الإعدادات", "تحكم في تجربة اللعب")
    SettingRow("الأصوات", "مؤثرات إطلاق النار والتنبيهات", sound, onSound, "setting_sound")
    SettingRow("الاهتزاز", "اهتزاز عند إطلاق النار والإصابة", vibration, onVibration, "setting_vibration")
    SettingRow("رسومات منخفضة", "لتخفيف الحمل على الأجهزة المتوسطة", lowGraphics, onLowGraphics, "setting_low_graphics")
    InfoCard("الخصوصية", "معالجة الكاميرا ستكون على الجهاز فقط. لن يتم رفع أو إرسال صور أو فيديو.")
}

@androidx.compose.runtime.Composable
private fun SettingRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit, tag: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold)
                Text(subtitle, color = Muted, fontSize = 11.sp)
            }
            Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
        }
    }
}

@androidx.compose.runtime.Composable
private fun GuideScreen() {
    ScreenHeading("طريقة اللعب", "قواعد LASER STRIKE AR")
    InfoCard("1 • ابدأ المباراة", "أنشئ غرفة وشارك الرمز مع اللاعب الآخر أو انضم إلى غرفة.")
    InfoCard("2 • صوب وأطلق", "وجّه الهاتف نحو اللاعب واضغط FIRE عند التصويب.")
    InfoCard("3 • حافظ على صحتك", "كل لاعب يبدأ بـ100 نقطة صحة. إصابة الرأس تسبب ضعف الضرر.")
    InfoCard("4 • راقب الحرارة", "عند وصول حرارة السلاح إلى 100% يتوقف حتى يبرد إلى 30%.")
    InfoCard("5 • اربح الجولات", "الجولة 90 ثانية، والفوز بأفضل 3 جولات من أصل 5.")
    Text("تنبيه: هذه القواعد معروضة للتجهيز، والقتال الفعلي لم يُنفّذ بعد.", color = Neon, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
}

@androidx.compose.runtime.Composable
private fun DiagnosticsScreen(cameraGranted: Boolean, report: String, onRequestCamera: () -> Unit, onCopy: () -> Unit, onShare: () -> Unit, onClear: () -> Unit, onTestError: () -> Unit, deviceInfo: String) {
    ScreenHeading("تشخيص الجهاز", "معلومات تقنية وسجل الأخطاء")
    InfoCard("معلومات الجهاز", deviceInfo)
    InfoCard("إذن الكاميرا", if (cameraGranted) "ممنوح" else "لم يُمنح بعد")
    PrimaryAction("طلب إذن الكاميرا", "camera_permission_button", onRequestCamera)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        SecondaryAction("نسخ", "copy_report_button", onCopy, Modifier.weight(1f))
        SecondaryAction("مشاركة", "share_report_button", onShare, Modifier.weight(1f))
        SecondaryAction("مسح", "clear_report_button", onClear, Modifier.weight(1f))
    }
    SecondaryAction("تسجيل خطأ تجريبي", "test_error_button", onTestError, Modifier.fillMaxWidth())
    Text(report, color = Color.White, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag("diagnostics_report"))
}

@androidx.compose.runtime.Composable
private fun InfoCard(title: String, body: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.padding(15.dp)) {
            Text(title, color = Neon, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(body, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }
}
