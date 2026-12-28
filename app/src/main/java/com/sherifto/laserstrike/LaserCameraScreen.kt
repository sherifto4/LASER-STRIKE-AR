package com.sherifto.laserstrike

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PointF
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Size
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

private data class CameraTarget(
    val head: Offset?,
    val headRadius: Float,
    val body: Rect
)

private fun Pose.toCameraTarget(): CameraTarget? {
    fun point(type: Int): PointF? =
        getPoseLandmark(type)?.takeIf { it.inFrameLikelihood >= 0.60f }?.position

    val leftShoulder = point(PoseLandmark.LEFT_SHOULDER) ?: return null
    val rightShoulder = point(PoseLandmark.RIGHT_SHOULDER) ?: return null
    val rawLeft = minOf(leftShoulder.x, rightShoulder.x)
    val rawRight = maxOf(leftShoulder.x, rightShoulder.x)
    val rawWidth = rawRight - rawLeft
    if (rawWidth < 1f) return null

    val width = rawWidth.coerceAtLeast(36f)
    val left = rawLeft - (width - rawWidth) / 2f
    val right = left + width
    val top = minOf(leftShoulder.y, rightShoulder.y)
    val hipBottom = listOfNotNull(
        point(PoseLandmark.LEFT_HIP)?.y,
        point(PoseLandmark.RIGHT_HIP)?.y
    ).maxOrNull()
    val bottom = maxOf(top + width * 1.35f, hipBottom ?: 0f)
    val nose = point(PoseLandmark.NOSE)

    return CameraTarget(
        head = nose?.let { Offset(it.x, it.y) },
        headRadius = width * 0.34f,
        body = Rect(left, top, right, bottom)
    )
}

private fun smoothTarget(previous: CameraTarget?, next: CameraTarget): CameraTarget {
    if (previous == null) return next
    fun mix(old: Float, new: Float): Float = old * 0.68f + new * 0.32f
    val oldHead = previous.head
    val newHead = next.head
    val head = when {
        oldHead != null && newHead != null ->
            Offset(mix(oldHead.x, newHead.x), mix(oldHead.y, newHead.y))
        else -> newHead ?: oldHead
    }
    return CameraTarget(
        head = head,
        headRadius = mix(previous.headRadius, next.headRadius),
        body = Rect(
            mix(previous.body.left, next.body.left),
            mix(previous.body.top, next.body.top),
            mix(previous.body.right, next.body.right),
            mix(previous.body.bottom, next.body.bottom)
        )
    )
}

private fun CameraTarget.toHitTarget(): HitTarget = HitTarget(
    headX = head?.x,
    headY = head?.y,
    headRadius = headRadius,
    left = body.left,
    top = body.top,
    right = body.right,
    bottom = body.bottom
)

@Composable
fun LaserCameraScreen(
    onBack: () -> Unit,
    selectedWeapon: String,
    soundEnabled: Boolean,
    vibrationEnabled: Boolean,
    lowGraphics: Boolean
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    BackHandler(onBack = onBack)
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
        ErrorLogger.logInfo(
            context,
            if (granted) "تم منح إذن الكاميرا" else "تم رفض إذن الكاميرا",
            "LaserCameraScreen.permissionResult"
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraGranted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!consentAccepted) {
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text("موافقة قبل تشغيل الكاميرا") },
            text = {
                Text(
                    "تُحلل وضعية اللاعب محليًا على هذا الهاتف فقط. لا يتم تسجيل الصور أو الفيديو أو حفظهما أو إرسالهما. " +
                        "تأكد من موافقة المشاركين وإخلاء المكان من العوائق، ولا تستخدم ليزرًا حقيقيًا."
                )
            },
            confirmButton = {
                Button(onClick = {
                    consentAccepted = true
                    if (!cameraGranted) permissionLauncher.launch(Manifest.permission.CAMERA)
                }) { Text("موافق وتشغيل الكاميرا") }
            },
            dismissButton = { TextButton(onClick = onBack) { Text("إلغاء") } }
        )
    } else if (cameraGranted) {
        CameraGameView(
            onBack = onBack,
            selectedWeapon = selectedWeapon,
            soundEnabled = soundEnabled,
            vibrationEnabled = vibrationEnabled,
            lowGraphics = lowGraphics
        )
    } else {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("إذن الكاميرا غير متاح", color = Color.White)
            Text(
                "ارفضت اللعبة الإذن أو لم يتم منحه. يمكنك المحاولة مرة أخرى أو فتح إعدادات التطبيق.",
                color = Color.LightGray,
                modifier = Modifier.padding(vertical = 12.dp)
            )
            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                Text("إعادة طلب الإذن")
            }
            TextButton(onClick = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            }) { Text("فتح إعدادات التطبيق") }
            TextButton(onClick = onBack) { Text("رجوع") }
        }
    }
}

@Composable
private fun CameraGameView(
    onBack: () -> Unit,
    selectedWeapon: String,
    soundEnabled: Boolean,
    vibrationEnabled: Boolean,
    lowGraphics: Boolean
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<CameraTarget?>(null) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var gameState by remember { mutableStateOf(PracticeState()) }
    var message by remember { mutableStateOf("وجّه علامة التصويب إلى اللاعب") }
    var cameraStatus by remember { mutableStateOf("جارٍ تهيئة الكاميرا") }
    var detectionFps by remember { mutableIntStateOf(0) }
    var detectionCycleMs by remember { mutableLongStateOf(0L) }
    var beamVisible by remember { mutableStateOf(false) }
    var beamJob by remember { mutableStateOf<Job?>(null) }

    val toneGenerator = remember(soundEnabled) {
        if (soundEnabled) ToneGenerator(AudioManager.STREAM_MUSIC, 65) else null
    }
    DisposableEffect(toneGenerator) {
        onDispose { toneGenerator?.release() }
    }

    val controller = remember(context, lowGraphics) {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            // Preview is a required, always-enabled CameraController use case.
            // Keep only ImageAnalysis enabled in addition to the mandatory preview.
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            setImageAnalysisBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            if (lowGraphics) {
                setImageAnalysisResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(480, 360),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                            )
                        )
                        .build()
                )
            }
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val detector = PoseDetection.getClient(
            PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                .build()
        )
        var lastResultAt = 0L
        var fpsWindowStart = SystemClock.elapsedRealtime()
        var fpsFrames = 0
        var lastGoodTargetAt = 0L

        try {
            controller.setImageAnalysisAnalyzer(
                mainExecutor,
                MlKitAnalyzer(
                    listOf(detector),
                    ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                    mainExecutor
                ) { result ->
                    val now = SystemClock.elapsedRealtime()
                    if (lastResultAt > 0L) detectionCycleMs = now - lastResultAt
                    lastResultAt = now
                    fpsFrames += 1
                    if (now - fpsWindowStart >= 1_000L) {
                        detectionFps = fpsFrames
                        fpsFrames = 0
                        fpsWindowStart = now
                    }

                    try {
                        val detected = result?.getValue(detector)?.toCameraTarget()
                        if (detected != null) {
                            target = smoothTarget(target, detected)
                            lastGoodTargetAt = now
                            cameraStatus = "المعاينة والتحليل يعملان"
                        } else if (now - lastGoodTargetAt > 250L) {
                            target = null
                            cameraStatus = "الكاميرا تعمل — لم يُكتشف لاعب"
                        }
                    } catch (error: Exception) {
                        ErrorLogger.logError(
                            context, "فشل تحليل وضعية اللاعب", error,
                            "CameraGameView.MlKitAnalyzer"
                        )
                        target = null
                        cameraStatus = "خطأ في تحليل الصورة"
                        message = "تعذر تحليل الصورة — راجع التشخيص"
                    }
                }
            )
            controller.bindToLifecycle(lifecycleOwner)
        } catch (error: Exception) {
            ErrorLogger.logError(
                context, "فشل تشغيل الكاميرا", error, "CameraGameView.bindToLifecycle"
            )
            cameraStatus = "فشل تشغيل الكاميرا"
            message = "تعذر تشغيل الكاميرا — راجع التشخيص"
        }

        onDispose {
            beamJob?.cancel()
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            detector.close()
        }
    }

    fun playShotFeedback() {
        if (soundEnabled) {
            try {
                toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 75)
            } catch (error: Exception) {
                ErrorLogger.logError(context, "تعذر تشغيل صوت الإطلاق", error, "CameraGameView.sound")
            }
        }
        if (vibrationEnabled) {
            try {
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (vibrator?.hasVibrator() == true) {
                    if (Build.VERSION.SDK_INT >= 26) {
                        vibrator.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(35)
                    }
                }
            } catch (error: Exception) {
                ErrorLogger.logError(context, "تعذر تشغيل الاهتزاز", error, "CameraGameView.vibration")
            }
        }
    }

    fun fire() {
        if (gameState.overheated || gameState.heat >= 100) {
            message = "السلاح ساخن — برّده حتى 30% قبل الإطلاق"
            return
        }

        val aimX = previewSize.width / 2f
        val aimY = previewSize.height / 2f
        val zone = GameRules.classifyHit(aimX, aimY, target?.toHitTarget())
        val result = GameRules.shoot(gameState, zone, GameRules.weapon(selectedWeapon))
        if (result.blockedByHeat) {
            message = "السلاح ساخن — برّده قبل الإطلاق"
            return
        }

        gameState = result.state
        beamJob?.cancel()
        beamJob = scope.launch {
            beamVisible = true
            delay(110)
            beamVisible = false
        }
        playShotFeedback()
        message = when (result.zone) {
            HitZone.HEAD -> "إصابة تقديرية في الرأس! -${result.damage}"
            HitZone.BODY -> "إصابة تقديرية في الجسم! -${result.damage}"
            HitZone.MISS -> if (target == null) "لم يُكتشف لاعب — طلقة ضائعة" else "طلقة ضائعة"
        }
        if (gameState.health == 0) message = "انتهت التجربة — أُسقط الهدف"
    }

    Box(Modifier.fillMaxSize().onSizeChanged { previewSize = it }) {
        AndroidView(
            factory = { viewContext ->
                PreviewView(viewContext).also { preview ->
                    preview.scaleType = PreviewView.ScaleType.FILL_CENTER
                    preview.controller = controller
                    preview.previewStreamState.observe(lifecycleOwner) { streamState ->
                        cameraStatus = if (streamState == PreviewView.StreamState.STREAMING) {
                            "معاينة الكاميرا تعمل"
                        } else {
                            "في انتظار بث الكاميرا"
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        Canvas(Modifier.fillMaxSize()) {
            val current = target
            current?.body?.let { body ->
                drawRect(
                    Color(0xFF5BFF9A),
                    body.topLeft,
                    androidx.compose.ui.geometry.Size(body.width, body.height),
                    style = Stroke(width = 3f)
                )
            }
            current?.head?.let { head ->
                drawCircle(Color(0xFFFF5252), current.headRadius, head, style = Stroke(width = 3f))
            }

            drawCircle(Color.Cyan, 23f, center, style = Stroke(width = 4f))
            drawCircle(Color.Cyan, 4f, center)

            // Stylized fictional blaster and glove; no real laser hardware is used.
            val gunBase = Offset(size.width * 0.13f, size.height * 0.82f)
            drawRoundRect(
                color = Color(0xFF26364F),
                topLeft = Offset(gunBase.x, gunBase.y),
                size = androidx.compose.ui.geometry.Size(size.width * 0.16f, size.height * 0.055f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(14f)
            )
            drawRoundRect(
                color = Color(0xFF8294AE),
                topLeft = Offset(gunBase.x + size.width * 0.12f, gunBase.y - size.height * 0.025f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.09f, size.height * 0.035f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f)
            )
            val grip = Path().apply {
                moveTo(gunBase.x + size.width * 0.045f, gunBase.y + size.height * 0.045f)
                lineTo(gunBase.x + size.width * 0.11f, gunBase.y + size.height * 0.045f)
                lineTo(gunBase.x + size.width * 0.13f, gunBase.y + size.height * 0.13f)
                lineTo(gunBase.x + size.width * 0.055f, gunBase.y + size.height * 0.13f)
                close()
            }
            drawPath(grip, Color(0xFF526A88))
            drawRoundRect(
                color = Color(0xFFB77E62),
                topLeft = Offset(gunBase.x - size.width * 0.01f, gunBase.y + size.height * 0.02f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.11f, size.height * 0.045f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(16f)
            )

            if (beamVisible) {
                val barrel = Offset(gunBase.x + size.width * 0.205f, gunBase.y - size.height * 0.008f)
                drawLine(Color(0x5538EFFF), barrel, center, strokeWidth = 13f)
                drawLine(Color(0xFF8BFFFF), barrel, center, strokeWidth = 3f)
            }
        }

        Column(
            Modifier.align(Alignment.TopStart).padding(12.dp)
        ) {
            Text(
                "الصحة: ${gameState.health}/100  •  الطلقات: ${gameState.shots}",
                color = Color.White,
                fontSize = 16.sp
            )
            Text(
                "الحرارة: ${gameState.heat}%  •  ${if (gameState.heat >= 100) "السلاح متوقف" else selectedWeapon}",
                color = if (gameState.overheated || gameState.heat >= 100) Color.Red else Color.Cyan,
                fontSize = 14.sp
            )
            LinearProgressIndicator(
                progress = { gameState.heat / 100f },
                modifier = Modifier.fillMaxWidth(0.34f).padding(top = 3.dp),
                color = if (gameState.heat >= 100) Color.Red else Color.Cyan
            )
            Text(message, color = Color.White, fontSize = 13.sp)
            if (BuildConfig.DEBUG) {
                val pointText = target?.let {
                    "الرأس=(${it.head?.x?.toInt() ?: -1},${it.head?.y?.toInt() ?: -1}) " +
                        "الجسم=(${it.body.left.toInt()},${it.body.top.toInt()},${it.body.right.toInt()},${it.body.bottom.toInt()})"
                } ?: "لا توجد نقاط جسم"
                Text(
                    "DEBUG • FPS تحليل: $detectionFps • دورة الكشف: ${detectionCycleMs}ms\n" +
                        "Camera: $cameraStatus\n$pointText",
                    color = Color(0xFFFFE082),
                    fontSize = 10.sp
                )
            }
        }

        TextButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
        ) { Text("رجوع", color = Color.White) }

        Row(
            modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = {
                gameState = GameRules.cool(gameState)
                message = if (gameState.overheated) "التبريد مستمر — يلزم الوصول إلى 30%" else "السلاح جاهز"
            }) { Text("تبريد", color = Color.Cyan) }
            Button(
                onClick = {
                    if (gameState.health <= 0) {
                        gameState = PracticeState()
                        message = "وجّه علامة التصويب إلى اللاعب"
                    } else fire()
                },
                modifier = Modifier.size(104.dp)
            ) { Text(if (gameState.health <= 0) "إعادة" else "FIRE") }
        }
    }
}
