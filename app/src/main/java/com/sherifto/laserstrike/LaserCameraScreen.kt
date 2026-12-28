package com.sherifto.laserstrike

import android.Manifest
import android.app.Activity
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.text.style.TextAlign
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
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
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
    var matchState by remember { mutableStateOf(MatchRules.newMatch(SystemClock.elapsedRealtime())) }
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

    var paused by remember { mutableStateOf(false) }
    var aimMode by remember { mutableStateOf(false) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var reloading by remember { mutableStateOf(false) }

    fun fire() {
        if (paused) { message = "المباراة متوقفة مؤقتًا"; return }
        val detectedZone = GameRules.classifyHit(previewSize.width / 2f, previewSize.height / 2f, target?.toHitTarget())
        val zone = when (detectedZone) {
            HitZone.HEAD -> com.sherifto.laserstrike.HitZone.HEAD
            HitZone.BODY -> com.sherifto.laserstrike.HitZone.BODY
            HitZone.MISS -> com.sherifto.laserstrike.HitZone.MISS
        }
        val result = MatchRules.fire(matchState, PlayerId.ONE, zone, SystemClock.elapsedRealtime())
        if (result.error != null) {
            message = when (result.error) {
                ActionError.EMPTY_AMMO -> "NO AMMO"
                ActionError.RELOADING -> "RELOADING"
                else -> "لا يمكن الإطلاق الآن"
            }
            return
        }
        matchState = result.state
        beamJob?.cancel()
        beamJob = scope.launch { beamVisible = true; delay(110); beamVisible = false }
        playShotFeedback()
        message = when (detectedZone) {
            HitZone.HEAD -> "HEAD HIT -${result.damage}"
            HitZone.BODY -> "BODY HIT -${result.damage}"
            HitZone.MISS -> "MISS"
        }
        if (matchState.playerTwo.health == 0) message = "TARGET DOWN"
    }

    fun reload() {
        if (paused) return
        val result = MatchRules.reload(matchState, PlayerId.ONE, SystemClock.elapsedRealtime())
        if (result.error != null || result.state == matchState) {
            message = if (matchState.playerOne.ammo == MatchRules.MAGAZINE_SIZE) "المخزن ممتلئ" else "لا يمكن التعمير الآن"
            return
        }
        matchState = result.state
        reloading = true
        message = "RELOADING • 2s"
    }

    fun throwGrenade() {
        if (paused) return
        val result = MatchRules.grenade(matchState, PlayerId.ONE, target != null, SystemClock.elapsedRealtime())
        if (result.error != null) {
            message = when (result.error) {
                ActionError.GRENADE_USED -> "تم استخدام القنبلة"
                ActionError.TARGET_NOT_VISIBLE -> "KEEP THE PLAYER IN VIEW"
                else -> "لا يمكن استخدام القنبلة"
            }
        } else {
            matchState = result.state
            message = "GRENADE HIT -100"
            playShotFeedback()
        }
    }

    LaunchedEffect(paused) {
        while (!paused) {
            delay(1_000)
            elapsedSeconds += 1
            val now = SystemClock.elapsedRealtime()
            matchState = MatchRules.tick(matchState, now)
            reloading = matchState.playerOne.reloadingUntilMs > now
        }
    }
    val remainingSeconds = (90 - elapsedSeconds).coerceAtLeast(0)
    val timeLabel = "%02d:%02d".format(remainingSeconds / 60, remainingSeconds % 60)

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
            // Detection guides are diagnostic only; keep the normal game view clean.
            if (BuildConfig.DEBUG) {
                current?.body?.let { body ->
                    drawRect(Color(0xFF5BFF9A), body.topLeft,
                        androidx.compose.ui.geometry.Size(body.width, body.height),
                        style = Stroke(width = 2f))
                }
                current?.head?.let { head ->
                    drawCircle(Color(0xFFFFA45B), current.headRadius, head, style = Stroke(width = 2f))
                }
            }

            val reticleRadius = if (aimMode) 15f else 22f
            drawCircle(Color.White.copy(alpha = 0.88f), reticleRadius, center, style = Stroke(width = 2f))
            drawLine(Color.White.copy(alpha = 0.88f), Offset(center.x - reticleRadius - 9f, center.y),
                Offset(center.x + reticleRadius + 9f, center.y), 1.5f)
            drawLine(Color.White.copy(alpha = 0.88f), Offset(center.x, center.y - reticleRadius - 9f),
                Offset(center.x, center.y + reticleRadius + 9f), 1.5f)
            drawCircle(Color.White, 2.5f, center)

            // Original lightweight layered rifle silhouette, drawn over the live camera preview.
            val unit = size.width / 400f
            val right = size.width * 0.99f
            val baseY = size.height * 0.93f
            val stock = Path().apply {
                moveTo(size.width * 0.56f, baseY + 28f * unit)
                lineTo(size.width * 0.68f, baseY - 5f * unit)
                lineTo(right, baseY - 42f * unit)
                lineTo(right, size.height)
                lineTo(size.width * 0.70f, size.height)
                close()
            }
            drawPath(stock, Color(0xFF171B22))
            drawPath(stock, Color(0xFF59616B).copy(alpha = 0.7f), style = Stroke(2.2f * unit))
            val receiver = Path().apply {
                moveTo(size.width * 0.48f, baseY - 36f * unit)
                lineTo(size.width * 0.91f, baseY - 49f * unit)
                lineTo(size.width * 0.96f, baseY - 10f * unit)
                lineTo(size.width * 0.66f, baseY + 8f * unit)
                lineTo(size.width * 0.54f, baseY + 2f * unit)
                close()
            }
            drawPath(receiver, Color(0xFF303943))
            drawPath(receiver, Color(0xFF87919A), style = Stroke(1.7f * unit))
            drawRoundRect(Color(0xFF11161C), Offset(size.width * 0.63f, baseY - 73f * unit),
                androidx.compose.ui.geometry.Size(size.width * 0.25f, 18f * unit),
                androidx.compose.ui.geometry.CornerRadius(5f * unit))
            drawRoundRect(Color(0xFF77828D), Offset(size.width * 0.66f, baseY - 78f * unit),
                androidx.compose.ui.geometry.Size(size.width * 0.18f, 5f * unit),
                androidx.compose.ui.geometry.CornerRadius(2f * unit))
            drawRoundRect(Color(0xFF0D1116), Offset(size.width * 0.73f, baseY - 95f * unit),
                androidx.compose.ui.geometry.Size(size.width * 0.08f, 21f * unit),
                androidx.compose.ui.geometry.CornerRadius(4f * unit))
            drawRoundRect(Color(0xFF9AA4AE), Offset(size.width * 0.75f, baseY - 91f * unit),
                androidx.compose.ui.geometry.Size(size.width * 0.04f, 4f * unit),
                androidx.compose.ui.geometry.CornerRadius(2f * unit))
            val grip = Path().apply {
                moveTo(size.width * 0.68f, baseY - 4f * unit)
                lineTo(size.width * 0.77f, baseY - 7f * unit)
                lineTo(size.width * 0.80f, baseY + 54f * unit)
                lineTo(size.width * 0.73f, baseY + 66f * unit)
                close()
            }
            drawPath(grip, Color(0xFF171D24))
            drawPath(grip, Color(0xFF66717B), style = Stroke(1.5f * unit))
            // Metallic forearm and glove silhouette.
            val arm = Path().apply {
                moveTo(size.width * 0.40f, size.height)
                lineTo(size.width * 0.51f, baseY - 8f * unit)
                lineTo(size.width * 0.64f, baseY + 4f * unit)
                lineTo(size.width * 0.70f, size.height)
                close()
            }
            drawPath(arm, Color(0xFF46515D))
            drawPath(arm, Color(0xFF9CA7B1), style = Stroke(2f * unit))
            drawRoundRect(Color(0xFF9B773C), Offset(size.width * 0.53f, baseY + 10f * unit),
                androidx.compose.ui.geometry.Size(size.width * 0.09f, 10f * unit),
                androidx.compose.ui.geometry.CornerRadius(3f * unit))
        }

        // Match the light, thin, translucent HUD in the reference video.
        Row(
            Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            HudCircle("Ⅱ", 38, paused) { paused = !paused }
            Text(timeLabel, color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp,
                fontWeight = FontWeight.Medium)
        }

        Column(
            Modifier.align(Alignment.CenterStart).padding(start = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("${matchState.playerOne.health}/600", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Box(Modifier.padding(top = 5.dp).size(width = 5.dp, height = 142.dp)
                .clip(CircleShape).background(Color.White.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth().fillMaxSize()
                    .padding(top = 0.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFFA34A)))
            }
            Text("HP", color = Color.White.copy(alpha = 0.75f), fontSize = 9.sp)
        }

        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("${matchState.playerOne.ammo}/21", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 6.dp)) {
                repeat(7) {
                    Box(Modifier.size(width = 4.dp, height = 64.dp)
                        .clip(CircleShape).background(Color.White.copy(alpha = 0.78f)))
                }
            }
            Text("AMMO", color = Color.White.copy(alpha = 0.75f), fontSize = 9.sp)
        }

        Text(
            if (target == null) "خلّي الخصم في الكاميرا" else "TARGET DETECTED",
            color = Color.White.copy(alpha = 0.92f), fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 54.dp)
                .clip(CircleShape).background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 13.dp, vertical = 6.dp)
        )

        if (matchState.playerTwo.health <= 0) {
            Text("TARGET DOWN", color = Color.White, fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 20.dp, vertical = 12.dp))
        }

        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HudCircle("AIM", 54, aimMode) { aimMode = !aimMode }
            HudCircle(if (matchState.playerOne.grenadeAvailable) "◉ 1" else "◉ 0", 48, false) { throwGrenade() }
        }

        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            HudCircle(if (reloading) "2s" else "↻", 43, reloading) { reload() }
            HudCircle("FIRE", 70, false) {
                fire()
            }
        }

        Text(
            message,
            color = Color.White.copy(alpha = 0.95f), fontSize = 10.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                .clip(CircleShape).background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        )

        if (BuildConfig.DEBUG) {
            Text(
                "FPS $detectionFps • ${detectionCycleMs}ms",
                color = Color.White.copy(alpha = 0.52f), fontSize = 7.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)
            )
        }
    }
}

@Composable
private fun HudCircle(
    label: String,
    diameter: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier.size(diameter.dp).clip(CircleShape)
            .background(Color.White.copy(alpha = if (selected) 0.28f else 0.10f))
            .border(1.dp, Color.White.copy(alpha = 0.68f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White.copy(alpha = 0.96f),
            fontSize = if (label == "FIRE") 11.sp else 10.sp,
            fontWeight = FontWeight.Medium)
    }
}
