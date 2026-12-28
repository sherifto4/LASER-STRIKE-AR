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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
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
                        "تأكد من موافقة المشاركين وإخلاء المكان. ممنوع اللعب قرب الشرفات أو السلالم أو الشارع، ولا تستخدم ليزرًا حقيقيًا."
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
    var paused by remember { mutableStateOf(false) }
    var aiming by remember { mutableStateOf(false) }
    var roundSeconds by remember { mutableIntStateOf(90) }

    LaunchedEffect(paused, roundSeconds) {
        while (!paused && roundSeconds > 0) {
            delay(1_000)
            roundSeconds -= 1
        }
        if (roundSeconds == 0) message = "انتهى الوقت"
    }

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
        if (paused) return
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
                        cameraStatus = if (streamState == PreviewView.StreamState.STREAMING) "معاينة الكاميرا تعمل"
                        else "في انتظار بث الكاميرا"
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        Canvas(Modifier.fillMaxSize()) {
            val current = target
            current?.body?.let { body ->
                drawRect(Color(0x995BFF9A), body.topLeft,
                    androidx.compose.ui.geometry.Size(body.width, body.height), style = Stroke(width = 2f))
            }
            current?.head?.let { head ->
                drawCircle(Color(0x99FF5252), current.headRadius, head, style = Stroke(width = 2f))
            }
            val reticleColor = if (aiming) Color(0xFFFFE6A3) else Color(0xDDEFFFFF)
            drawCircle(reticleColor, if (aiming) 34f else 24f, center, style = Stroke(width = 2f))
            drawLine(reticleColor, Offset(center.x - 34f, center.y), Offset(center.x - 12f, center.y), 2f)
            drawLine(reticleColor, Offset(center.x + 12f, center.y), Offset(center.x + 34f, center.y), 2f)
            drawLine(reticleColor, Offset(center.x, center.y - 34f), Offset(center.x, center.y - 12f), 2f)
            drawLine(reticleColor, Offset(center.x, center.y + 12f), Offset(center.x, center.y + 34f), 2f)
            if (beamVisible) drawLine(Color(0xAAEFFFFF), center, Offset(center.x, center.y + 90f), 4f)
        }
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                .background(Color(0x66000000), androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                .border(1.dp, Color(0x66FFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (paused) "▶" else "Ⅱ", color = Color.White, fontSize = 18.sp,
                modifier = Modifier.clickable { paused = !paused; message = if (paused) "اللعبة متوقفة مؤقتًا" else "استكمل اللعب" }.padding(8.dp))
            Text("%02d:%02d".format(roundSeconds / 60, roundSeconds % 60), color = Color.White, fontSize = 17.sp)
        }
        Column(modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("HP", color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp)
            Box(Modifier.padding(vertical = 4.dp).size(width = 10.dp, height = 128.dp)
                .background(Color(0x55333333), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .border(1.dp, Color(0x88FFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().fillMaxHeight((gameState.health / 100f).coerceIn(0f, 1f))
                    .background(Color(0xDDEBFFF2), androidx.compose.foundation.shape.RoundedCornerShape(8.dp)))
            }
            Text("${gameState.health * 5}", color = Color.White, fontSize = 15.sp)
        }
        Column(modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
            .background(Color(0x66000000), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .border(1.dp, Color(0x66FFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp), horizontalAlignment = Alignment.End) {
            Text("AMMO", color = Color.White.copy(alpha = 0.78f), fontSize = 9.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                repeat(7) {
                    Box(Modifier.size(width = 8.dp, height = 17.dp)
                        .background(Color(0xDDEFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
                }
            }
            Text("21", color = Color.White, fontSize = 20.sp)
        }
        Column(modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, color = Color.White, fontSize = 13.sp,
                modifier = Modifier.background(Color(0x77000000), androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                    .border(1.dp, Color(0x55FFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp))
            if (target == null) Text("خلّي الخصم في الكاميرا", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
        }
        Row(modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            HudRoundButton("G", "قنبلة", Color(0x66777777)) { message = "القنبلة الافتراضية ستُفعّل في دفعة السلاح" }
            HudRoundButton("↻", "تعمير", Color(0x66777777)) { message = "نظام التعمير سيُفعّل في دفعة السلاح" }
            HudRoundButton(if (aiming) "×" else "◎", "AIM", Color(0x66777777)) {
                aiming = !aiming
                message = if (aiming) "وضع التقريب التجريبي" else "عودة للمنظور العادي"
            }
            HudRoundButton(if (gameState.health <= 0) "↺" else "F", "FIRE", Color(0xAAFFFFFF)) {
                if (gameState.health <= 0) { gameState = PracticeState(); message = "تمت إعادة التجربة" } else fire()
            }
        }
        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)) {
            Text("خروج", color = Color.White)
        }
        if (paused) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable { paused = false },
                contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("إيقاف مؤقت", color = Color.White, fontSize = 24.sp)
                    TextButton(onClick = { paused = false; message = "استكمل اللعب" }) { Text("استكمال", color = Color.White) }
                }
            }
        }
        if (BuildConfig.DEBUG) {
            Text("DEBUG • FPS: $detectionFps • دورة الكشف: ${detectionCycleMs}ms • $cameraStatus",
                color = Color(0xFFFFE082), fontSize = 9.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
                    .background(Color(0x66000000)).padding(horizontal = 5.dp))
        }
    }
}

@Composable
private fun HudRoundButton(label: String, description: String, fill: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(if (label == "F" || label == "↺") 66.dp else 54.dp)
            .background(fill, CircleShape).border(1.dp, Color(0xCCFFFFFF), CircleShape)
            .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Text(label, color = Color(0xFF17202B), fontSize = 21.sp)
        }
        Text(description, color = Color.White, fontSize = 9.sp)
    }
}
