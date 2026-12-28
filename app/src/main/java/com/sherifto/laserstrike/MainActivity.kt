package com.sherifto.laserstrike

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val ScreenTop = Color(0xFF080B18)
private val ScreenBottom = Color(0xFF111A32)
private val NeonBlue = Color(0xFF62E8FF)
private val MutedText = Color(0xFFB9C4D8)
private val PanelColor = Color(0xFF17223B)

class MainActivity : ComponentActivity() {

    private var cameraPermissionGranted by mutableStateOf(false)

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            cameraPermissionGranted = granted
            if (granted) {
                ErrorLogger.logInfo(this, "تم منح إذن الكاميرا")
            } else {
                ErrorLogger.logInfo(this, "رفض المستخدم إذن الكاميرا")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ErrorLogger.install(this)
        ErrorLogger.logInfo(this, "بدأ تشغيل التطبيق")

        try {
            cameraPermissionGranted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            ErrorLogger.logInfo(
                this,
                if (cameraPermissionGranted) "إذن الكاميرا متاح" else "إذن الكاميرا غير ممنوح"
            )
        } catch (error: Exception) {
            ErrorLogger.logError(this, "فشل فحص إذن الكاميرا", error)
        }

        setContent {
            var report by remember { mutableStateOf(ErrorLogger.getReport(this@MainActivity)) }

            MaterialTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(listOf(ScreenTop, ScreenBottom))
                        ),
                    color = Color.Transparent
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = getString(R.string.app_name),
                            color = NeonBlue,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 2.sp,
                            modifier = Modifier.testTag("app_title")
                        )
                        Text(
                            text = getString(R.string.phase_zero_subtitle),
                            color = Color.White,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(top = 5.dp, bottom = 16.dp)
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = PanelColor)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "حالة تجهيز اللعبة",
                                    color = NeonBlue,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (cameraPermissionGranted) {
                                        getString(R.string.camera_permission_granted)
                                    } else {
                                        getString(R.string.camera_permission_not_granted)
                                    },
                                    color = if (cameraPermissionGranted) Color(0xFF78E6A5) else MutedText,
                                    fontSize = 14.sp,
                                    modifier = Modifier
                                        .padding(top = 10.dp, bottom = 12.dp)
                                        .testTag("camera_permission_status")
                                )
                                Button(
                                    onClick = {
                                        ErrorLogger.logInfo(this@MainActivity, "طلب إذن الكاميرا")
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF5B4BFF),
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("camera_permission_button")
                                ) {
                                    Text(getString(R.string.camera_permission_button))
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = PanelColor)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = getString(R.string.diagnostics_title),
                                    color = NeonBlue,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("diagnostics_title")
                                )
                                Text(
                                    text = getString(R.string.diagnostics_description),
                                    color = MutedText,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                                Text(
                                    text = getDeviceInformation(),
                                    color = MutedText,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp, bottom = 12.dp)
                                        .testTag("device_information")
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            clipboard.setPrimaryClip(
                                                ClipData.newPlainText(
                                                    getString(R.string.diagnostics_title),
                                                    report
                                                )
                                            )
                                            Toast.makeText(
                                                this@MainActivity,
                                                R.string.report_copied,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("copy_report_button"),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF5B4BFF)
                                        )
                                    ) {
                                        Text(getString(R.string.copy_report))
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            ErrorLogger.clear(this@MainActivity)
                                            report = ErrorLogger.getReport(this@MainActivity)
                                            Toast.makeText(
                                                this@MainActivity,
                                                R.string.report_cleared,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("clear_report_button")
                                    ) {
                                        Text(getString(R.string.clear_report))
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        ErrorLogger.logError(
                                            this@MainActivity,
                                            "خطأ تجريبي للتأكد من عمل نظام التشخيص",
                                            IllegalStateException("هذا خطأ تجريبي مقصود وليس عطلاً حقيقياً")
                                        )
                                        report = ErrorLogger.getReport(this@MainActivity)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                        .testTag("test_error_button")
                                ) {
                                    Text(getString(R.string.test_error_logging))
                                }

                                Text(
                                    text = report,
                                    color = Color(0xFFE8ECF8),
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp, bottom = 4.dp)
                                        .testTag("diagnostics_report")
                                )
                            }
                        }

                        Text(
                            text = "SHERIFTO",
                            color = Color(0xFF71809D),
                            fontSize = 11.sp,
                            letterSpacing = 3.sp,
                            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                        )
                    }
                }
            }
        }
    }

    private fun getDeviceInformation(): String {
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "غير معروف"
        } catch (_: Exception) {
            "غير معروف"
        }
        return "الجهاز: ${Build.MANUFACTURER} ${Build.MODEL}\n" +
            "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "إصدار التطبيق: $versionName"
    }
}
