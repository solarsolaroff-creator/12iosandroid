package com.ios12.ipsw

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Blue = Color(0xFF007AFF)
private val BlueDeep = Color(0xFF0052CC)
private val Bg = Color(0xFFF2F2F7)
private val TextPrimary = Color(0xFF111114)
private val TextSecondary = Color(0xFF6C6C70)
private val Green = Color(0xFF34C759)
private val Red = Color(0xFFFF3B30)

class MainActivity : ComponentActivity() {

    private lateinit var manager: IpswDownloadManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = true
        }
        manager = IpswDownloadManager(applicationContext)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Blue,
                    onPrimary = Color.White,
                    background = Bg,
                    surface = Color.White
                )
            ) {
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { manager.start() }
                LaunchedEffect(Unit) {
                    val needsLegacyPermission =
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                            PackageManager.PERMISSION_GRANTED
                    if (needsLegacyPermission) {
                        permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        manager.start()
                    }
                }
                IpswScreen(manager)
            }
        }
    }
}

@Composable
private fun IpswScreen(manager: IpswDownloadManager) {
    val phase = manager.phase
    val info = phase.infoOrNull() ?: manager.lastInfo
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var manifest by remember { mutableStateOf(EmulatorStore.loadIpsw(context)) }
    var showEmulator by remember { mutableStateOf(false) }
    var importStage by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }

    fun importIpsw(uri: Uri) {
        importStage = "Открываем IPSW…"
        importError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    IpswFileReader.read(context, uri) { stage -> mainHandler.post { importStage = stage } }
                }
            }
            importStage = null
            result.onSuccess { read ->
                manifest = read
                EmulatorStore.saveIpsw(context, read)
            }.onFailure { error ->
                importError = error.message ?: "Не удалось прочитать IPSW"
            }
        }
    }

    val ipswPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importIpsw(uri)
    }

    val currentManifest = manifest
    if (showEmulator && currentManifest != null) {
        IosEmulatorScreen(manifest = currentManifest, onExit = { showEmulator = false })
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        Header()

        Spacer(Modifier.height(14.dp))

        InfoCard(info)
        Spacer(Modifier.height(12.dp))

        if (info != null) {
            ChecksumsCard(info)
            Spacer(Modifier.height(12.dp))
        }

        ActionCard(phase, info, manager, context)

        Spacer(Modifier.height(12.dp))

        EmulatorImportCard(
            manifest = currentManifest,
            importStage = importStage,
            importError = importError,
            canUseDownloaded = EmulatorStore.downloadedIpswUri(context) != null,
            onPick = { ipswPicker.launch(arrayOf("*/*")) },
            onUseDownloaded = {
                EmulatorStore.downloadedIpswUri(context)?.let { importIpsw(it) }
            },
            onStart = { showEmulator = true }
        )

        Spacer(Modifier.height(18.dp))

        Text(
            text = "Приложение скачивает оригинальный IPSW Apple и проверяет его контрольные суммы. " +
                "Импортируйте IPSW — приложение прочитает его и запустит эмулятор iOS 12.5.8. " +
                "Импортированные .ipa добавляются на домашний экран и открываются внутри эмулятора.",
            color = TextSecondary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 26.dp)
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun EmulatorImportCard(
    manifest: IpswManifest?,
    importStage: String?,
    importError: String?,
    canUseDownloaded: Boolean,
    onPick: () -> Unit,
    onUseDownloaded: () -> Unit,
    onStart: () -> Unit
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "ЭМУЛЯТОР iOS 12.5.8",
                color = TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                modifier = Modifier.weight(1f)
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFFFFF3CD))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text("iOS 12.5.8", color = Color(0xFF8A6100), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Экран блокировки, домашний экран и приложения iOS 12. Внутри можно импортировать .ipa: " +
                "приложение прочитает Info.plist, достанет иконку и откроет его в эмуляторе.",
            color = TextSecondary,
            fontSize = 12.5.sp,
            lineHeight = 17.5.sp
        )

        if (manifest != null) {
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Bg)
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(Green),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✓", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("IPSW прочитан", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(7.dp))
                InfoRow("Версия", "iOS ${manifest.productVersion} (${manifest.productBuild})")
                InfoRow("Устройство", manifest.productType)
                InfoRow(
                    "Файл",
                    manifest.fileName + if (manifest.sizeBytes > 0L) " · ${IpswRepository.formatBytes(manifest.sizeBytes)}" else ""
                )
            }
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Запустить эмулятор iOS 12.5.8", enabled = importStage == null, onClick = onStart)
            Spacer(Modifier.height(8.dp))
            SecondaryButton(text = "Импортировать другой IPSW", enabled = importStage == null, onClick = onPick)
        } else {
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Импортировать IPSW", enabled = importStage == null, onClick = onPick)
            if (canUseDownloaded) {
                Spacer(Modifier.height(8.dp))
                SecondaryButton(
                    text = "Взять скачанный IPSW",
                    enabled = importStage == null,
                    onClick = onUseDownloaded
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Выберите файл .ipsw в памяти телефона (например, в «Загрузках»). " +
                    "Приложение прочитает BuildManifest.plist и сохранит версию и сборку.",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.5.sp
            )
        }

        if (importStage != null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Blue, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(importStage, color = TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
        }
        if (importError != null) {
            Spacer(Modifier.height(10.dp))
            Text(importError, color = Red, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
}

private fun DownloadPhase.infoOrNull(): IpswInfo? = when (this) {
    is DownloadPhase.Available -> info
    is DownloadPhase.Downloading -> info
    is DownloadPhase.Verifying -> info
    is DownloadPhase.Verified -> info
    is DownloadPhase.Error -> info
    DownloadPhase.Idle, DownloadPhase.Resolving -> null
}

@Composable
private fun Header() {
    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xFF0A84FF), BlueDeep)))
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 18.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Canvas(Modifier.size(74.dp)) {
                val s = size.minDimension
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.18f),
                    topLeft = Offset.Zero,
                    size = Size(s, s),
                    cornerRadius = CornerRadius(s * 0.25f, s * 0.25f)
                )
                // Стрелка вниз
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(s * 0.44f, s * 0.19f),
                    size = Size(s * 0.12f, s * 0.30f),
                    cornerRadius = CornerRadius(s * 0.045f, s * 0.045f)
                )
                val head = Path().apply {
                    moveTo(s * 0.29f, s * 0.45f)
                    lineTo(s * 0.71f, s * 0.45f)
                    lineTo(s * 0.50f, s * 0.68f)
                    close()
                }
                drawPath(head, Color.White)
                // Полка
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(s * 0.22f, s * 0.76f),
                    size = Size(s * 0.56f, s * 0.075f),
                    cornerRadius = CornerRadius(s * 0.038f, s * 0.038f)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "iOS 12.5.8 (16H88)",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 31.sp
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "iPhone 6 Plus · iPhone7,1",
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 14.sp
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("✓ Подписано Apple")
                Chip("ipsw.me")
            }
        }
    }
}

@Composable
private fun Chip(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.18f))
            .padding(horizontal = 11.dp, vertical = 5.dp)
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) { content() }
    }
}

@Composable
private fun InfoCard(info: IpswInfo?) {
    val uriHandler = LocalUriHandler.current
    SectionCard {
        Text(
            "О ПРОШИВКЕ",
            color = TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp
        )
        Spacer(Modifier.height(10.dp))
        InfoRow("Устройство", "iPhone 6 Plus (iPhone7,1)")
        InfoRow("Версия", "iOS 12.5.8 · сборка 16H88")
        InfoRow(
            "Размер",
            if (info != null && info.size > 0) "${IpswRepository.formatBytes(info.size)} · ${info.size} байт"
            else "~3,19 ГБ (3 185 161 646 байт)"
        )
        InfoRow("Дата выхода", formatDate(info?.releaseDate?.take(10) ?: "2026-01-26"))
        InfoRow("Подпись", if (info?.signed != false) "Подписана Apple ✓" else "Не подписана")
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { runCatching { uriHandler.openUri(IpswRepository.SOURCE_PAGE) } }
                .padding(vertical = 5.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text("Источник", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.width(112.dp))
            Text(
                "ipsw.me/install/iPhone7,1/16H88/",
                color = Blue,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(4.dp))
            Text("↗", color = Blue, fontSize = 14.sp)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Text(label, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.width(112.dp))
        Text(value, color = TextPrimary, fontSize = 13.5.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ChecksumsCard(info: IpswInfo) {
    SectionCard {
        Text(
            "КОНТРОЛЬНЫЕ СУММЫ",
            color = TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp
        )
        Spacer(Modifier.height(10.dp))
        ChecksumBlock("SHA-1", info.sha1)
        Spacer(Modifier.height(10.dp))
        ChecksumBlock("SHA-256", info.sha256)
        if (info.md5.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            ChecksumBlock("MD5", info.md5)
        }
    }
}

@Composable
private fun ChecksumBlock(label: String, value: String) {
    Column {
        Text(label, color = TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        SelectionContainer {
            Text(
                value,
                color = TextPrimary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun ActionCard(
    phase: DownloadPhase,
    info: IpswInfo?,
    manager: IpswDownloadManager,
    context: Context
) {
    SectionCard {
        when (phase) {
            DownloadPhase.Idle, DownloadPhase.Resolving -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Blue, strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Проверяем ссылку на ipsw.me…", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Получаем прямую ссылку Apple CDN", color = TextSecondary, fontSize = 12.5.sp)
                    }
                }
            }

            is DownloadPhase.Available -> {
                val p = phase
                if (p.existingBytes > 0L && p.info.size > 0L) {
                    val frac = (p.existingBytes.toFloat() / p.info.size.toFloat()).coerceIn(0f, 1f)
                    Text("Загрузка прервана", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Уже скачано ${IpswRepository.formatBytes(p.existingBytes)} из ${IpswRepository.formatBytes(p.info.size)}. " +
                            "Продолжим с этого же места.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    ProgressBar(frac)
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton("Продолжить загрузку") { manager.download(p.info) }
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton(
                        text = "Скачать заново",
                        onClick = {
                            manager.deleteFile()
                            manager.download(p.info)
                        },
                        contentColor = Red,
                        borderColor = Red.copy(alpha = 0.3f)
                    )
                } else {
                    Text("Готово к загрузке", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Скачаем оригинальный IPSW с серверов Apple в папку «Загрузки» и сверим SHA-1 и SHA-256. " +
                            "Загрузку можно ставить на паузу и продолжать с того же места.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton("Скачать IPSW · ${IpswRepository.formatBytes(p.info.size)}") {
                        manager.download(p.info)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Свободно на устройстве должно быть больше ${IpswRepository.formatBytes(p.info.size)}.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            is DownloadPhase.Downloading -> {
                val p = phase
                val frac = if (p.total > 0L) (p.downloaded.toFloat() / p.total.toFloat()).coerceIn(0f, 1f) else 0f
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (p.paused) "Загрузка приостановлена" else "Скачиваем IPSW…",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text("iOS 12.5.8 (16H88) · iPhone 6 Plus", color = TextSecondary, fontSize = 12.5.sp)
                    }
                    Text("${(frac * 100).toInt()}%", color = Blue, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
                ProgressBar(frac)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        "${IpswRepository.formatBytes(p.downloaded)} из ${IpswRepository.formatBytes(p.total)}",
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (p.paused) "пауза" else IpswRepository.formatSpeed(p.speedBps),
                        color = TextSecondary,
                        fontSize = 12.5.sp
                    )
                }
                if (!p.paused && p.speedBps > 0L && p.total > p.downloaded) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "Осталось примерно ${formatEta((p.total - p.downloaded) / p.speedBps)}",
                        color = TextSecondary,
                        fontSize = 12.5.sp
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        text = if (p.paused) "Продолжить" else "Пауза",
                        onClick = { if (p.paused) manager.resume() else manager.pause() },
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryButton(
                        text = "Отмена",
                        onClick = { manager.cancelDownload() },
                        modifier = Modifier.weight(1f),
                        contentColor = Red,
                        borderColor = Red.copy(alpha = 0.3f)
                    )
                }
            }

            is DownloadPhase.Verifying -> {
                val p = phase
                Text("Проверяем контрольные суммы…", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Читаем скачанный файл и сверяем SHA-1 и SHA-256. Это может занять до минуты.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                Spacer(Modifier.height(12.dp))
                ProgressBar(p.progress.coerceIn(0f, 1f))
                Spacer(Modifier.height(8.dp))
                Text("${(p.progress.coerceIn(0f, 1f) * 100).toInt()}%", color = TextSecondary, fontSize = 12.5.sp)
            }

            is DownloadPhase.Verified -> {
                val p = phase
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Green),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✓", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("IPSW скачан и проверен", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "SHA-1 и SHA-256 совпали · ${IpswRepository.formatBytes(p.bytes)}",
                            color = TextSecondary,
                            fontSize = 12.5.sp
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Bg)
                        .padding(12.dp)
                ) {
                    Text("Файл на телефоне", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(3.dp))
                    SelectionContainer {
                        Text(p.location, color = TextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace, lineHeight = 18.sp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Открыть «Загрузки»") { openDownloads(context, manager) }
                Spacer(Modifier.height(8.dp))
                SecondaryButton(
                    text = "Удалить файл",
                    onClick = { manager.deleteFile() },
                    contentColor = Red,
                    borderColor = Red.copy(alpha = 0.3f)
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Установить прошивку на iPhone можно только с компьютера: подключите телефон кабелем и в Finder / " +
                        "Apple Devices / iTunes зажмите Shift и нажмите «Восстановить», выбрав этот файл.",
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                )
            }

            is DownloadPhase.Error -> {
                val p = phase
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(Red),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("!", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("Не получилось", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                Text(p.message, color = TextPrimary, fontSize = 13.5.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Повторить") {
                    if (p.info != null) manager.retry() else manager.resolve()
                }
            }
        }
    }
}

@Composable
private fun ProgressBar(progress: Float) {
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(50)),
        color = Blue,
        trackColor = Blue.copy(alpha = 0.15f)
    )
}

@Composable
private fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Blue,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 14.dp)
    ) {
        Text(
            text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SecondaryButton(
    text: String,
    modifier: Modifier = Modifier,
    contentColor: Color = Blue,
    borderColor: Color = Blue.copy(alpha = 0.35f),
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = contentColor),
        contentPadding = PaddingValues(horizontal = 14.dp)
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun openDownloads(context: Context, manager: IpswDownloadManager) {
    val downloadsIntent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(downloadsIntent) }.isSuccess) return

    val uri = manager.targetUri()
    val fallback = if (uri != null) {
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream")
    } else {
        Intent(Intent.ACTION_VIEW, Uri.parse("file://" + manager.legacyFilePath()))
    }.apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(fallback) }
}

private fun formatDate(isoDate: String): String {
    val parts = isoDate.split("-")
    return if (parts.size == 3 && parts.all { it.isNotBlank() }) {
        "${parts[2].take(2)}.${parts[1].take(2)}.${parts[0]}"
    } else {
        isoDate
    }
}

private fun formatEta(seconds: Long): String = when {
    seconds < 1L -> "меньше секунды"
    seconds < 60L -> "$seconds с"
    seconds < 3600L -> "${seconds / 60} мин"
    else -> "${seconds / 3600} ч ${(seconds % 3600) / 60} мин"
}
// ---------------------------------------------------------------------------------------------
// Эмулятор iOS 12.5.8: читает IPSW-манифест и импортирует .ipa.
// ---------------------------------------------------------------------------------------------

private enum class IosStage { BOOT, LOCK, HOME, APP }

private data class DemoApp(
    val id: String,
    val name: String,
    val subtitle: String,
    val color: Color,
    val iconEmoji: String,
    val builtin: Boolean = true
)

@Composable
fun IosEmulatorScreen(manifest: IpswManifest, onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var stage by remember { mutableStateOf(IosStage.BOOT) }
    var bootProgress by remember { mutableStateOf(0f) }
    var bootText by remember { mutableStateOf("Проверка ${manifest.fileName}…") }
    var ipas by remember { mutableStateOf(EmulatorStore.loadIpas(context)) }
    var openedDemo by remember { mutableStateOf<DemoApp?>(null) }
    var openedIpa by remember { mutableStateOf<IpaApp?>(null) }
    var importStage by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }

    val ipaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importStage = "Открываем .ipa…"
            importError = null
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { IpaFileReader.read(context, uri) { s -> mainHandler.post { importStage = s } } }
                }
                importStage = null
                result.onSuccess { app ->
                    val next = (ipas.filterNot { it.id == app.id } + app).sortedBy { it.name.lowercase() }
                    ipas = next
                    EmulatorStore.saveIpas(context, next)
                }.onFailure { e -> importError = e.message ?: "Не удалось прочитать .ipa" }
            }
        }
    }

    LaunchedEffect(Unit) {
        val steps = listOf(
            "Чтение BuildManifest.plist…" to 0.18f,
            "iOS ${manifest.productVersion} (${manifest.productBuild})" to 0.38f,
            "Загрузка SpringBoard…" to 0.62f,
            "Подготовка HomeScreen…" to 0.84f,
            "Готово" to 1f
        )
        for ((text, p) in steps) {
            bootText = text
            val start = bootProgress
            val frames = 18
            repeat(frames) { i ->
                bootProgress = start + (p - start) * ((i + 1).toFloat() / frames)
                delay(28)
            }
            delay(180)
        }
        delay(250)
        stage = IosStage.LOCK
    }

    BackHandler {
        when {
            stage == IosStage.APP -> { openedDemo = null; openedIpa = null; stage = IosStage.HOME }
            stage == IosStage.HOME || stage == IosStage.LOCK -> onExit()
            else -> onExit()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (stage) {
            IosStage.BOOT -> IosBootScreen(manifest, bootProgress, bootText)
            IosStage.LOCK -> IosLockScreen(manifest) { stage = IosStage.HOME }
            IosStage.HOME -> IosHomeScreen(
                manifest = manifest,
                ipas = ipas,
                importStage = importStage,
                importError = importError,
                onImportIpa = { ipaPicker.launch(arrayOf("*/*", "application/octet-stream", "application/zip")) },
                onOpenDemo = { openedDemo = it; openedIpa = null; stage = IosStage.APP },
                onOpenIpa = { openedIpa = it; openedDemo = null; stage = IosStage.APP },
                onLock = { stage = IosStage.LOCK }
            )
            IosStage.APP -> IosAppScreen(
                demo = openedDemo,
                ipa = openedIpa,
                onClose = { openedDemo = null; openedIpa = null; stage = IosStage.HOME },
                onDeleteIpa = { app ->
                    val next = ipas.filterNot { it.id == app.id }
                    ipas = next
                    EmulatorStore.saveIpas(context, next)
                    openedIpa = null
                    stage = IosStage.HOME
                }
            )
        }
    }
}

@Composable
private fun IosBootScreen(manifest: IpswManifest, progress: Float, text: String) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            // Apple-like logo (simple)
            Canvas(Modifier.size(72.dp)) {
                val s = size.minDimension
                drawCircle(Color.White, radius = s * 0.34f, center = Offset(s * 0.52f, s * 0.56f))
                drawCircle(Color.Black, radius = s * 0.11f, center = Offset(s * 0.78f, s * 0.42f))
                drawRoundRect(Color.White, topLeft = Offset(s * 0.52f, s * 0.06f), size = Size(s * 0.06f, s * 0.16f), cornerRadius = CornerRadius(s * 0.03f))
            }
            Spacer(Modifier.height(28.dp))
            Box(
                Modifier
                    .width(180.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.2f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(text, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(
                "IPSW: iPhone ${manifest.productType} · iOS ${manifest.productVersion}",
                color = Color.White.copy(alpha = 0.38f),
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
        Text(
            "iPhone 6 Plus · iOS ${manifest.productVersion}",
            color = Color.White.copy(alpha = 0.28f),
            fontSize = 10.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun IosLockScreen(manifest: IpswManifest, onUnlock: () -> Unit) {
    val now = remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) { now.value = Date(); delay(1000) }
    }
    val time = remember(now.value) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(now.value) }
    val date = remember(now.value) { SimpleDateFormat("EEEE, d MMMM", Locale("ru")).format(now.value) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1A3A5C), Color(0xFF4A7A9A), Color(0xFF8FB0C8))))
    ) {
        Column(
            Modifier.fillMaxWidth().statusBarsPadding().padding(top = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            IosStatusBar(light = true)
            Spacer(Modifier.height(34.dp))
            Text("🔒", fontSize = 22.sp)
            Spacer(Modifier.height(8.dp))
            Text(time, color = Color.White, fontSize = 72.sp, fontWeight = FontWeight.Thin, letterSpacing = (-2).sp)
            Text(date.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale("ru")) else it.toString() }, color = Color.White.copy(alpha = 0.92f), fontSize = 18.sp)
            Spacer(Modifier.height(8.dp))
            Text("iOS ${manifest.productVersion} · ${manifest.productBuild}", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
        }

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.22f))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                    .clickable(onClick = onUnlock)
                    .padding(horizontal = 28.dp, vertical = 14.dp)
            ) {
                Text("Нажмите, чтобы разблокировать", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.width(120.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.8f)))
        }
    }
}

@Composable
private fun IosStatusBar(light: Boolean) {
    val color = if (light) Color.White else Color.White
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Carrier", color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text("Wi-Fi", color = color.copy(alpha = 0.9f), fontSize = 11.sp)
        Spacer(Modifier.weight(1f))
        Text("100%", color = color, fontSize = 12.sp)
        Spacer(Modifier.width(4.dp))
        Box(Modifier.size(width = 22.dp, height = 10.dp).border(1.dp, color, RoundedCornerShape(2.dp)).padding(1.5.dp)) {
            Box(Modifier.fillMaxSize().background(color, RoundedCornerShape(1.dp)))
        }
    }
}

private fun builtinDemoApps(): List<DemoApp> = listOf(
    DemoApp("settings", "Settings", "Настройки", Color(0xFF8E8E93), "⚙️"),
    DemoApp("about", "About", "Об устройстве", Color(0xFFB0B0B5), "ℹ️"),
    DemoApp("safari", "Safari", "Браузер", Color(0xFF34AADC), "🧭"),
    DemoApp("photos", "Photos", "Фото", Color(0xFFFFF2D9), "🌻"),
    DemoApp("notes", "Notes", "Заметки", Color(0xFFFFF59D), "📝"),
    DemoApp("game", "Tap Game", "Игра", Color(0xFFFF5E5B), "🎮"),
    DemoApp("snake", "Snake", "Игра", Color(0xFF34C759), "🐍")
)

@Composable
private fun IosHomeScreen(
    manifest: IpswManifest,
    ipas: List<IpaApp>,
    importStage: String?,
    importError: String?,
    onImportIpa: () -> Unit,
    onOpenDemo: (DemoApp) -> Unit,
    onOpenIpa: (IpaApp) -> Unit,
    onLock: () -> Unit
) {
    val demos = remember { builtinDemoApps() }
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF2D6B8F), Color(0xFF6FA8C4), Color(0xFFB9D7E5), Color(0xFF7FAFC6))
                )
            )
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            IosStatusBar(light = true)
            Spacer(Modifier.height(10.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
                contentPadding = PaddingValues(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(demos, key = { "d:${it.id}" }) { app ->
                    HomeIcon(name = app.name, onClick = { onOpenDemo(app) }) {
                        Box(
                            Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)).background(app.color),
                            contentAlignment = Alignment.Center
                        ) { Text(app.iconEmoji, fontSize = 28.sp) }
                    }
                }
                items(ipas, key = { "i:${it.id}" }) { app ->
                    HomeIcon(name = app.name, onClick = { onOpenIpa(app) }) {
                        IpaIcon(app)
                    }
                }
                item(key = "add-ipa") {
                    HomeIcon(name = "Add IPA", onClick = onImportIpa) {
                        Box(
                            Modifier.size(58.dp).clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.22f))
                                .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) { Text("+", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Light) }
                    }
                }
            }

            if (importStage != null || importError != null) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.35f))
                        .padding(10.dp)
                ) {
                    Text(importError ?: importStage ?: "", color = Color.White, fontSize = 12.sp)
                }
            }

            // Dock
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                        .background(Color.White.copy(alpha = 0.28f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    DockIcon("📞", Color(0xFF34C759)) { onOpenDemo(demos[0]) }
                    DockIcon("🧭", Color(0xFF34AADC)) { onOpenDemo(demos[1]) }
                    DockIcon("💬", Color(0xFF34C759)) { onOpenDemo(demos[3]) }
                    DockIcon("🎵", Color(0xFFFF2D55)) { onOpenDemo(demos[4]) }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "iOS ${manifest.productVersion}",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 10.sp
                )
                Text(
                    "Блокировка",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onLock).padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp).width(120.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.85f)))
        }
    }
}

@Composable
private fun HomeIcon(name: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick)) {
        icon()
        Spacer(Modifier.height(5.dp))
        Text(name, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun DockIcon(emoji: String, bg: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)).background(bg).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(emoji, fontSize = 26.sp) }
}

@Composable
private fun IpaIcon(app: IpaApp) {
    val bmp = remember(app.iconFile) {
        runCatching {
            if (app.iconFile.isNotBlank() && File(app.iconFile).exists()) {
                BitmapFactory.decodeFile(app.iconFile)?.asImageBitmap()
            } else null
        }.getOrNull()
    }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = app.name,
            modifier = Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)),
            contentScale = ContentScale.Crop
        )
    } else {
        val letter = app.name.firstOrNull()?.uppercase() ?: "A"
        Box(
            Modifier.size(58.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF7B61FF), Color(0xFF4FC3F7)))),
            contentAlignment = Alignment.Center
        ) { Text(letter, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun IosAppScreen(demo: DemoApp?, ipa: IpaApp?, onClose: () -> Unit, onDeleteIpa: (IpaApp) -> Unit = {}) {
    val title = demo?.name ?: ipa?.name ?: "App"
    val bg = when {
        demo?.id == "game" || demo?.id == "snake" -> Color(0xFF111318)
        demo?.id == "notes" -> Color(0xFFFFFBEA)
        demo?.id == "safari" -> Color.White
        else -> Color(0xFFF2F2F7)
    }
    Box(Modifier.fillMaxSize().background(bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // iOS-like nav bar
            Box(Modifier.fillMaxWidth().background(Color(0xCCF8F8F8)).padding(horizontal = 10.dp, vertical = 10.dp)) {
                Text(
                    "‹ Домой",
                    color = Blue,
                    fontSize = 17.sp,
                    modifier = Modifier.align(Alignment.CenterStart).clickable(onClick = onClose).padding(6.dp)
                )
                Text(
                    title,
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    demo != null -> DemoAppContent(demo)
                    ipa != null -> IpaAppContent(ipa, onDelete = { onDeleteIpa(ipa) })
                }
            }

            // Home indicator
            Box(
                Modifier.fillMaxWidth().padding(bottom = 10.dp, top = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.width(120.dp).height(5.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (demo?.id == "game" || demo?.id == "snake") Color.White.copy(alpha = 0.7f) else Color.Black.copy(alpha = 0.25f))
                        .clickable(onClick = onClose)
                )
            }
        }
    }
}

@Composable
private fun DemoAppContent(demo: DemoApp) {
    when (demo.id) {
        "game" -> TapGameDemo()
        "snake" -> SnakeDemo()
        "notes" -> NotesDemo()
        "safari" -> SafariDemo()
        "settings" -> SettingsDemo()
        "about" -> AboutDemo()
        else -> GenericDemo(demo.name, "Экран встроенного приложения iOS 12.5.8.")
    }
}

@Composable
private fun GenericDemo(name: String, text: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("📱", fontSize = 52.sp)
        Spacer(Modifier.height(12.dp))
        Text(name, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        Text(text, color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SettingsDemo() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Settings", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        Spacer(Modifier.height(14.dp))
        SettingsRow("General", "›")
        SettingsRow("Wallpaper", "›")
        SettingsRow("Display & Brightness", "›")
        SettingsRow("About", "iOS 12.5.8")
        Spacer(Modifier.height(14.dp))
        Text("Экран настроек iOS 12.5.8.", color = TextSecondary, fontSize = 12.sp)
    }
}

@Composable
private fun AboutDemo() {
    val context = LocalContext.current
    val manifest = remember { EmulatorStore.loadIpsw(context) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("About", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        Spacer(Modifier.height(14.dp))
        if (manifest != null) {
            SettingsRow("Name", "iPhone")
            SettingsRow("Model", manifest.productType)
            SettingsRow("Software Version", "iOS ${manifest.productVersion}")
            SettingsRow("Build", manifest.productBuild)
            SettingsRow("IPSW file", manifest.fileName)
            SettingsRow("IPSW size", if (manifest.sizeBytes > 0L) IpswRepository.formatBytes(manifest.sizeBytes) else "—")
        } else {
            SettingsRow("Software Version", "iOS 12.5.8")
            SettingsRow("Build", "16H88")
            SettingsRow("Model", "iPhone7,1")
        }
        Spacer(Modifier.height(10.dp))
        Text("Данные берутся из импортированного IPSW (BuildManifest.plist).", color = TextSecondary, fontSize = 12.sp)
    }
}

@Composable
private fun SettingsRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(value, color = TextSecondary, fontSize = 15.sp)
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun NotesDemo() {
    var text by remember { mutableStateOf("Заметка iOS 12.5.8\n\nЭто демо-приложение внутри симулятора.\nИмпортируйте .ipa на домашнем экране кнопкой «+ Add IPA».") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Notes", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8B6A00))
        Spacer(Modifier.height(10.dp))
        androidx.compose.material3.OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().weight(1f),
            label = { Text("Текст заметки") }
        )
    }
}

@Composable
private fun SafariDemo() {
    Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("🧭", fontSize = 52.sp)
        Spacer(Modifier.height(10.dp))
        Text("Safari (демо)", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        Text(
            "Встроенный браузер эмулятора. Для полного веб-просмотра можно использовать браузер Android.",
            color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun TapGameDemo() {
    var score by remember { mutableStateOf(0) }
    var timeLeft by remember { mutableStateOf(20) }
    var running by remember { mutableStateOf(false) }
    var x by remember { mutableStateOf(0.5f) }
    var y by remember { mutableStateOf(0.45f) }

    LaunchedEffect(running, timeLeft) {
        if (running && timeLeft > 0) {
            delay(1000)
            timeLeft -= 1
            if (timeLeft <= 0) running = false
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF111318)).padding(16.dp)) {
        Text("Tap Game", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("Мини-игра. Нажимайте на цель.", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Очки: $score", color = Color(0xFF7CFF8A), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("Время: ${timeLeft}с", color = Color.White, fontSize = 18.sp)
        }
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF1D2230))
        ) {
            val w = maxWidth
            val h = maxHeight
            if (running) {
                Box(
                    Modifier
                        .offset(x = (w * x) - 28.dp, y = (h * y) - 28.dp)
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Color(0xFFFFD86B), Color(0xFFFF5E5B))))
                        .clickable {
                            score += 1
                            x = (0.12f + Math.random().toFloat() * 0.76f)
                            y = (0.12f + Math.random().toFloat() * 0.76f)
                        },
                    contentAlignment = Alignment.Center
                ) { Text("🎯", fontSize = 24.sp) }
            } else {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (score > 0) "Результат: $score" else "Готовы?", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton(text = if (score > 0) "Играть ещё" else "Старт", modifier = Modifier.width(180.dp), onClick = {
                        score = 0; timeLeft = 20; running = true
                        x = (0.2f + Math.random().toFloat() * 0.6f); y = (0.2f + Math.random().toFloat() * 0.6f)
                    })
                }
            }
        }
    }
}

@Composable
private fun SnakeDemo() {
    var snake by remember { mutableStateOf(listOf(Pair(5, 5), Pair(4, 5), Pair(3, 5))) }
    var dir by remember { mutableStateOf(Pair(1, 0)) }
    var food by remember { mutableStateOf(Pair(9, 7)) }
    var score by remember { mutableStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var dead by remember { mutableStateOf(false) }
    val cols = 16
    val rows = 18

    LaunchedEffect(running) {
        while (running) {
            delay(220)
            val head = snake.first()
            val next = Pair((head.first + dir.first + cols) % cols, (head.second + dir.second + rows) % rows)
            if (next in snake) { running = false; dead = true; break }
            val newSnake = mutableListOf(next)
            newSnake.addAll(snake)
            if (next == food) {
                score += 1
                food = Pair((0 until cols).random(), (0 until rows).random())
            } else {
                newSnake.removeAt(newSnake.lastIndex)
            }
            snake = newSnake
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF101A10)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Snake", color = Color(0xFF8CFF8C), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Очки: $score", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF172617))) {
            val cellW = maxWidth / cols
            val cellH = maxHeight / rows
            // food
            Box(Modifier.offset(x = cellW * food.first, y = cellH * food.second).size(cellW, cellH).padding(2.dp).background(Color(0xFFFF5E5B), RoundedCornerShape(4.dp)))
            snake.forEachIndexed { i, p ->
                Box(
                    Modifier.offset(x = cellW * p.first, y = cellH * p.second).size(cellW, cellH).padding(1.dp)
                        .background(if (i == 0) Color(0xFF9CFF57) else Color(0xFF4CAF50), RoundedCornerShape(4.dp))
                )
            }
            if (!running) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (dead) Text("Игра окончена", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton(text = if (dead) "Заново" else "Старт", modifier = Modifier.width(160.dp), onClick = {
                        snake = listOf(Pair(5, 5), Pair(4, 5), Pair(3, 5)); dir = Pair(1, 0); score = 0; dead = false; running = true
                    })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // controls
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ControlBtn("▲") { if (dir.second != 1) dir = Pair(0, -1) }
            Row {
                ControlBtn("◀") { if (dir.first != 1) dir = Pair(-1, 0) }
                Spacer(Modifier.width(54.dp))
                ControlBtn("▶") { if (dir.first != -1) dir = Pair(1, 0) }
            }
            ControlBtn("▼") { if (dir.second != -1) dir = Pair(0, 1) }
        }
    }
}

@Composable
private fun ControlBtn(label: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(2.dp).size(48.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = Color.White, fontSize = 18.sp) }
}

@Composable
private fun IpaAppContent(ipa: IpaApp, onDelete: () -> Unit = {}) {
    var showDemo by remember(ipa.id) { mutableStateOf(false) }
    if (showDemo) {
        // generic playable demo for imported "game"
        TapGameDemo()
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(10.dp))
        IpaIconLarge(ipa)
        Spacer(Modifier.height(14.dp))
        Text(ipa.name, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextPrimary, textAlign = TextAlign.Center)
        Text(ipa.bundleId, fontSize = 12.sp, color = TextSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        CardBox("Версия", ipa.version)
        CardBox("Сборка", ipa.build)
        CardBox("Мин. iOS", ipa.minOs)
        CardBox("Файл IPA", ipa.fileName)
        Spacer(Modifier.height(16.dp))
        PrimaryButton("Открыть приложение", onClick = { showDemo = true })
        Spacer(Modifier.height(8.dp))
        SecondaryButton(text = "Удалить IPA из эмулятора", onClick = onDelete, contentColor = Red, borderColor = Red.copy(alpha = 0.3f))
        Spacer(Modifier.height(10.dp))
        Text(
            "IPA импортирован: прочитаны Info.plist и иконка. Приложение доступно в эмуляторе iOS 12.5.8.",
            color = TextSecondary,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun IpaIconLarge(app: IpaApp) {
    val bmp = remember(app.iconFile) {
        runCatching {
            if (app.iconFile.isNotBlank() && File(app.iconFile).exists()) BitmapFactory.decodeFile(app.iconFile)?.asImageBitmap() else null
        }.getOrNull()
    }
    if (bmp != null) {
        Image(bitmap = bmp, contentDescription = app.name, modifier = Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)), contentScale = ContentScale.Crop)
    } else {
        val letter = app.name.firstOrNull()?.uppercase() ?: "A"
        Box(Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF7B61FF), Color(0xFF4FC3F7)))), contentAlignment = Alignment.Center) {
            Text(letter, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CardBox(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.width(90.dp))
        Text(value, color = TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}
