package com.sherifto.laserstrike

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.PointF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlin.math.hypot

private data class CameraTarget(
    val head: Offset?,
    val headRadius: Float,
    val body: Rect
)

private fun Pose.toCameraTarget(): CameraTarget? {
    fun landmark(type: Int): PointF? =
        getPoseLandmark(type)
            ?.takeIf { it.inFrameLikelihood >= 0.60f }
            ?.position

    val leftShoulder = landmark(PoseLandmark.LEFT_SHOULDER) ?: return null
    val rightShoulder = landmark(PoseLandmark.RIGHT_SHOULDER) ?: return null

    val rawLeft = minOf(leftShoulder.x, rightShoulder.x)
    val rawRight = maxOf(leftShoulder.x, rightShoulder.x)
    val rawWidth = rawRight - rawLeft
    val shoulderWidth = rawWidth.coerceAtLeast(40f)
    val left = rawLeft - (shoulderWidth - rawWidth) / 2f
    val right = left + shoulderWidth
    val top = minOf(leftShoulder.y, rightShoulder.y)
    val hipY = listOfNotNull(
        landmark(PoseLandmark.LEFT_HIP)?.y,
        landmark(PoseLandmark.RIGHT_HIP)?.y
    ).maxOrNull()
    val bottom = maxOf(top + shoulderWidth * 1.4f, hipY ?: 0f)

    val nose = landmark(PoseLandmark.NOSE)
    return CameraTarget(
        head = nose?.let { Offset(it.x, it.y) },
        headRadius = shoulderWidth * 0.35f,
        body = Rect(left, top, right, bottom)
    )
}

@Composable
fun LaserCameraScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var consentAccepted by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGranted = granted
    }

    if (!consentAccepted) {
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text("موافقة قبل تشغيل الكاميرا") },
            text = {
                Text(
                    "ستُستخدم الكاميرا لعرض المكان واكتشاف وضعية اللاعب محليًا على هذا الهاتف فقط. " +
                        "لن يتم تسجيل الصور أو الفيديو أو حفظهما أو إرسالهما. " +
                        "تأكد من موافقة كل المشاركين وإخلاء المكان من العوائق، ولا تستخدم ليزرًا حقيقيًا."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        consentAccepted = true
                        if (!cameraGranted) {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }
                ) {
                    Text("موافق وتشغيل الكاميرا")
                }
            },
            dismissButton = {
                TextButton(onClick = onBack) { Text("إلغاء") }
            }
        )
    } else if (cameraGranted) {
        CameraGameView(onBack = onBack)
    } else {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("إذن الكاميرا غير متاح", color = Color.White)
            Text(
                "لا يمكن تشغيل وضع الكاميرا دون الإذن.",
                color = Color.LightGray,
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
            )
            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                Text("إعادة طلب الإذن")
            }
            TextButton(onClick = onBack) { Text("رجوع") }
        }
    }
}

@Composable
private fun CameraGameView(onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var target by remember { mutableStateOf<CameraTarget?>(null) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var enemyHealth by remember { mutableStateOf(100) }
    var shots by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf("وجّه علامة التصويب إلى اللاعب") }

    val controller = remember(context) {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            // CameraX keeps Preview enabled automatically; only analysis is selected here.
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val detector = PoseDetection.getClient(
            PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                .build()
        )

        try {
            controller.setImageAnalysisAnalyzer(
                mainExecutor,
                MlKitAnalyzer(
                    listOf(detector),
                    ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                    mainExecutor
                ) { result ->
                    try {
                        target = result?.getValue(detector)?.toCameraTarget()
                        if (target == null) {
                            message = "ابحث عن لاعب يظهر جسمه وكتفاه أمام الكاميرا"
                        }
                    } catch (error: Exception) {
                        ErrorLogger.logError(context, "فشل تحليل وضعية اللاعب", error)
                        target = null
                        message = "تعذر تحليل الصورة — راجع التشخيص"
                    }
                }
            )
            controller.bindToLifecycle(lifecycleOwner)
        } catch (error: Exception) {
            ErrorLogger.logError(context, "فشل تشغيل الكاميرا", error)
            message = "تعذر تشغيل الكاميرا — راجع التشخيص"
        }

        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            detector.close()
        }
    }

    fun fire() {
        if (enemyHealth <= 0) return

        shots += 1
        val currentTarget = target
        if (currentTarget == null) {
            message = "لا توجد وضعية لاعب واضحة — لم تُحسب إصابة"
            return
        }

        // MlKitAnalyzer returns points in PreviewView coordinates.
        val aim = Offset(
            x = previewSize.width / 2f,
            y = previewSize.height / 2f
        )
        val headHit = currentTarget.head?.let {
            hypot(it.x - aim.x, it.y - aim.y) <= currentTarget.headRadius
        } == true
        val bodyHit = currentTarget.body.contains(aim)
        val damage = when {
            headHit -> 20
            bodyHit -> 10
            else -> 0
        }

        enemyHealth = (enemyHealth - damage).coerceAtLeast(0)
        message = when {
            enemyHealth == 0 -> "انتهت التجربة — تم إسقاط الهدف"
            headHit -> "إصابة تقديرية في الرأس!"
            bodyHit -> "إصابة تقديرية في الجسم!"
            else -> "لم تصب الهدف"
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { previewSize = it }) {
        AndroidView(
            factory = { viewContext ->
                PreviewView(viewContext).also { previewView ->
                    previewView.scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewView.controller = controller
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        Canvas(Modifier.fillMaxSize()) {
            val currentTarget = target
            currentTarget?.body?.let { body ->
                drawRect(
                    color = Color.Green,
                    topLeft = body.topLeft,
                    size = androidx.compose.ui.geometry.Size(body.width, body.height),
                    style = Stroke(width = 4f)
                )
            }
            currentTarget?.head?.let { head ->
                drawCircle(
                    color = Color.Red,
                    radius = currentTarget.headRadius,
                    center = head,
                    style = Stroke(width = 4f)
                )
            }
            drawCircle(Color.Cyan, radius = 24f, center = center, style = Stroke(width = 5f))
            drawCircle(Color.Cyan, radius = 5f, center = center)
        }

        Column(
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
        ) {
            Text(
                "صحة الهدف: $enemyHealth / 100   •   الطلقات: $shots",
                color = Color.White,
                fontSize = 16.sp
            )
            Text(
                if (target == null) "لم يتم اكتشاف لاعب" else "تم اكتشاف وضعية لاعب",
                color = if (target == null) Color.Yellow else Color.Green,
                fontSize = 13.sp
            )
            Text(message, color = Color.White, fontSize = 13.sp)
        }

        TextButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
        ) {
            Text("رجوع", color = Color.White)
        }

        Button(
            onClick = {
                if (enemyHealth <= 0) {
                    enemyHealth = 100
                    shots = 0
                    message = "وجّه علامة التصويب إلى اللاعب"
                } else {
                    fire()
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(22.dp).size(104.dp)
        ) {
            Text(if (enemyHealth <= 0) "إعادة" else "FIRE")
        }
    }
}
