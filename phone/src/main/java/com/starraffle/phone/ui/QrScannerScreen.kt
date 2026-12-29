package com.starraffle.phone.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.delay

/**
 * 手机端离线摄像头扫码页（CameraX + ZXing）：
 * 不依赖 Google Play 服务，适配国内安卓机型，扫到电视二维码链接后自动回传配对。
 */
@Composable
fun QrScannerScreen(
    onClose: () -> Unit,
    onScanned: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var torchOn by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var invalidHint by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onClose)

    LaunchedEffect(invalidHint) {
        if (invalidHint != null) {
            delay(2200)
            invalidHint = null
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (hasPermission) {
            CameraPreviewAndAnalyzer(
                lifecycleOwner = lifecycleOwner,
                onCameraReady = { boundCamera = it },
                onQrDecoded = onScanned,
                onInvalidQr = { invalidHint = "这不是星星大转盘的电视二维码，请扫电视「家长设置」里的码" },
            )
            ScannerViewfinderOverlay()
        } else {
            // 未授权引导态
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0x28FFFFFF)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = PhoneColors.Gold, modifier = Modifier.size(34.dp))
                }
                Text("需要相机权限扫码", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
                Text(
                    "相机仅用于扫描客厅电视「家长设置」里的配对二维码，不会拍照或上传任何画面。",
                    color = Color(0xFFBFC2D9),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(PhoneColors.Coral)
                        .clickable { permissionLauncher.launch(Manifest.permission.CAMERA) }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                ) {
                    Text("授予相机权限", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        // 顶部返回 + 标题 + 手电筒
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
            }

            Text("扫电视二维码", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)

            if (hasPermission && boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(if (torchOn) PhoneColors.Gold else Color(0x66000000))
                        .clickable {
                            torchOn = !torchOn
                            boundCamera?.cameraControl?.enableTorch(torchOn)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = "手电筒",
                        tint = if (torchOn) Color(0xFF2B1800) else Color.White,
                    )
                }
            } else {
                Spacer(Modifier.size(42.dp))
            }
        }

        // 底部提示胶囊
        if (hasPermission) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 44.dp, start = 20.dp, end = 20.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (invalidHint != null) Color(0xDD8C1D36) else Color(0x9912152C))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(
                    text = invalidHint ?: "打开电视「家长设置」，将右侧二维码放入框内",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun CameraPreviewAndAnalyzer(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onCameraReady: (Camera) -> Unit,
    onQrDecoded: (String) -> Unit,
    onInvalidQr: () -> Unit,
) {
    val context = LocalContext.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val handled = remember { AtomicBoolean(false) }
    val disposed = remember { AtomicBoolean(false) }
    val providerRef = remember { AtomicReference<ProcessCameraProvider?>(null) }

    val reader = remember {
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                ),
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            runCatching { providerRef.getAndSet(null)?.unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener({
                if (disposed.get()) return@addListener
                val provider = runCatching { providerFuture.get() }.getOrNull() ?: return@addListener
                if (disposed.get()) return@addListener
                providerRef.set(provider)
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { useCase ->
                        useCase.setAnalyzer(analysisExecutor) { image ->
                            try {
                                if (!handled.get() && !disposed.get()) {
                                    val text = decodeQrFromYuv(image, reader)
                                    if (!text.isNullOrBlank()) {
                                        if (isValidStarRaffleQr(text)) {
                                            if (handled.compareAndSet(false, true)) {
                                                mainExecutor.execute {
                                                    if (!disposed.get()) onQrDecoded(text)
                                                }
                                            }
                                        } else {
                                            mainExecutor.execute {
                                                if (!disposed.get()) onInvalidQr()
                                            }
                                        }
                                    }
                                }
                            } finally {
                                image.close()
                            }
                        }
                    }
                runCatching {
                    provider.unbindAll()
                    val cam = provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                    onCameraReady(cam)
                }
            }, mainExecutor)
            previewView
        },
    )
}

private fun isValidStarRaffleQr(raw: String): Boolean {
    val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase()
    return (scheme == "http" || scheme == "https") &&
        !uri.host.isNullOrBlank() &&
        !uri.getQueryParameter("t").isNullOrBlank()
}

private fun decodeQrFromYuv(image: ImageProxy, reader: MultiFormatReader): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val w = image.width
    val h = image.height
    val rowStride = plane.rowStride
    val buf = plane.buffer
    val data = ByteArray(w * h)
    if (rowStride == w) {
        buf.rewind()
        buf.get(data, 0, minOf(data.size, buf.remaining()))
    } else {
        val rowBuf = ByteArray(rowStride)
        buf.rewind()
        for (y in 0 until h) {
            val remaining = buf.remaining()
            if (remaining <= 0) break
            val toRead = minOf(rowStride, remaining)
            buf.get(rowBuf, 0, toRead)
            System.arraycopy(rowBuf, 0, data, y * w, minOf(w, toRead))
        }
    }
    return runCatching {
        val source = PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        reader.decodeWithState(bitmap).text
    }.getOrNull().also {
        reader.reset()
    }
}

@Composable
private fun ScannerViewfinderOverlay() {
    val transition = rememberInfiniteTransition(label = "scan")
    val lineFraction by transition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "laser",
    )

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val boxSize = minOf(size.width, size.height) * 0.68f
        val left = (size.width - boxSize) / 2f
        val top = (size.height - boxSize) / 2f - 20.dp.toPx()
        val rect = Rect(left, top, left + boxSize, top + boxSize)
        val corner = 24.dp.toPx()

        // 半透明遮罩 + 居中取景框挖空
        drawRect(color = Color(0x99080A18))
        drawRoundRect(
            color = Color.Transparent,
            topLeft = rect.topLeft,
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(corner, corner),
            blendMode = BlendMode.Clear,
        )

        // 细白边
        drawRoundRect(
            color = Color(0x55FFFFFF),
            topLeft = rect.topLeft,
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = 1.dp.toPx()),
        )

        // 四角暖金亮框
        val arm = 26.dp.toPx()
        val strokeW = 4.dp.toPx()
        val c = PhoneColors.Gold
        // 左上
        drawLine(c, Offset(left, top + arm), Offset(left, top + 6.dp.toPx()), strokeW, StrokeCap.Round)
        drawLine(c, Offset(left + 6.dp.toPx(), top), Offset(left + arm, top), strokeW, StrokeCap.Round)
        // 右上
        drawLine(c, Offset(rect.right - arm, top), Offset(rect.right - 6.dp.toPx(), top), strokeW, StrokeCap.Round)
        drawLine(c, Offset(rect.right, top + 6.dp.toPx()), Offset(rect.right, top + arm), strokeW, StrokeCap.Round)
        // 左下
        drawLine(c, Offset(left, rect.bottom - arm), Offset(left, rect.bottom - 6.dp.toPx()), strokeW, StrokeCap.Round)
        drawLine(c, Offset(left + 6.dp.toPx(), rect.bottom), Offset(left + arm, rect.bottom), strokeW, StrokeCap.Round)
        // 右下
        drawLine(c, Offset(rect.right - arm, rect.bottom), Offset(rect.right - 6.dp.toPx(), rect.bottom), strokeW, StrokeCap.Round)
        drawLine(c, Offset(rect.right, rect.bottom - 6.dp.toPx()), Offset(rect.right, rect.bottom - arm), strokeW, StrokeCap.Round)

        // 扫描激光束
        val laserY = top + boxSize * lineFraction
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, PhoneColors.Coral, PhoneColors.Gold, PhoneColors.Coral, Color.Transparent),
                startX = left + 14.dp.toPx(),
                endX = rect.right - 14.dp.toPx(),
            ),
            start = Offset(left + 14.dp.toPx(), laserY),
            end = Offset(rect.right - 14.dp.toPx(), laserY),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}
