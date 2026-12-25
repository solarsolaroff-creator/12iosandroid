package com.ios12.ipsw

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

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

        Spacer(Modifier.height(18.dp))

        Text(
            text = "Это приложение только скачивает оригинальный IPSW Apple в «Загрузки» и проверяет его контрольные суммы. " +
                "Установка прошивки на iPhone выполняется с компьютера: Finder / Apple Devices / iTunes " +
                "(Shift + «Восстановить») или idevicerestore -e ${IpswRepository.FILE_NAME}.",
            color = TextSecondary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 26.dp)
        )
        Spacer(Modifier.height(24.dp))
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
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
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
