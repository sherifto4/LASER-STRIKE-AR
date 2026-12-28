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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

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
                        .background(Color(0xFF080B18)),
                    color = Color(0xFF080B18)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Top
                    ) {
                        Text(
                            text = getString(R.string.app_name),
                            color = Color(0xFF62E8FF),
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = getString(R.string.phase_zero_subtitle),
                            color = Color(0xFFE8ECF8),
                            fontSize = 16.sp,
                            modifier = Modifier.padding(top = 8.dp, bottom = 18.dp)
                        )

                        Text(
                            text = if (cameraPermissionGranted) {
                                getString(R.string.camera_permission_granted)
                            } else {
                                getString(R.string.camera_permission_not_granted)
                            },
                            color = Color(0xFFB9C4D8),
                            fontSize = 14.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )

                        Button(
                            onClick = {
                                ErrorLogger.logInfo(this@MainActivity, "طلب إذن الكاميرا")
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF5B4BFF),
                                contentColor = Color.White
                            )
                        ) {
                            Text(text = getString(R.string.camera_permission_button))
                        }

                        Text(
                            text = getString(R.string.diagnostics_title),
                            color = Color(0xFF62E8FF),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 24.dp, bottom = 8.dp)
                        )
                        Text(
                            text = getString(R.string.diagnostics_description),
                            color = Color(0xFFB9C4D8),
                            fontSize = 13.sp
                        )
                        Text(
                            text = getDeviceInformation(),
                            color = Color(0xFFB9C4D8),
                            fontSize = 12.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 10.dp)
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
                                modifier = Modifier.weight(1f),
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
                                modifier = Modifier.weight(1f)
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
                        ) {
                            Text(getString(R.string.test_error_logging))
                        }

                        Text(
                            text = report,
                            color = Color(0xFFE8ECF8),
                            fontSize = 11.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp, bottom = 24.dp)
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
