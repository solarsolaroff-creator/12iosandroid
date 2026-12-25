package com.ios12.ipsw

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.util.zip.ZipInputStream

data class IpswManifest(
    val productVersion: String,
    val productBuild: String,
    val productType: String,
    val sizeBytes: Long,
    val fileName: String,
    val source: String,
    val importedAt: Long
)

data class IpaApp(
    val id: String,
    val name: String,
    val bundleId: String,
    val version: String,
    val build: String,
    val minOs: String,
    val iconFile: String,
    val fileName: String,
    val importedAt: Long
)

object EmulatorStore {
    private const val PREFS = "emulator_prefs"
    private const val KEY_IPSW = "ipsw_manifest"
    private const val KEY_IPAS = "ipas"
    private const val ICON_DIR = "ipa_icons"

    fun loadIpsw(context: Context): IpswManifest? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_IPSW, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            IpswManifest(
                productVersion = o.optString("productVersion", "—"),
                productBuild = o.optString("productBuild", "—"),
                productType = o.optString("productType", "iPhone7,1"),
                sizeBytes = o.optLong("sizeBytes", 0L),
                fileName = o.optString("fileName", IpswRepository.FILE_NAME),
                source = o.optString("source", ""),
                importedAt = o.optLong("importedAt", 0L)
            )
        }.getOrNull()
    }

    fun saveIpsw(context: Context, manifest: IpswManifest) {
        val o = JSONObject()
            .put("productVersion", manifest.productVersion)
            .put("productBuild", manifest.productBuild)
            .put("productType", manifest.productType)
            .put("sizeBytes", manifest.sizeBytes)
            .put("fileName", manifest.fileName)
            .put("source", manifest.source)
            .put("importedAt", manifest.importedAt)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_IPSW, o.toString()).apply()
    }

    fun clearIpsw(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_IPSW).apply()
    }

    fun loadIpas(context: Context): List<IpaApp> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_IPAS, null) ?: return emptyList()
        val out = mutableListOf<IpaApp>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    IpaApp(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        bundleId = o.optString("bundleId"),
                        version = o.optString("version"),
                        build = o.optString("build"),
                        minOs = o.optString("minOs"),
                        iconFile = o.optString("iconFile"),
                        fileName = o.optString("fileName"),
                        importedAt = o.optLong("importedAt")
                    )
                )
            }
        }
        return out
    }

    fun saveIpas(context: Context, list: List<IpaApp>) {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("name", a.name)
                    .put("bundleId", a.bundleId)
                    .put("version", a.version)
                    .put("build", a.build)
                    .put("minOs", a.minOs)
                    .put("iconFile", a.iconFile)
                    .put("fileName", a.fileName)
                    .put("importedAt", a.importedAt)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_IPAS, arr.toString()).apply()
    }

    fun iconDir(context: Context): File = File(context.filesDir, ICON_DIR).also { it.mkdirs() }

    fun clearIcons(context: Context) {
        runCatching { iconDir(context).listFiles()?.forEach { it.delete() } }
    }

    fun downloadedIpswUri(context: Context): Uri? {
        val p = context.getSharedPreferences("ipsw_downloader", Context.MODE_PRIVATE)
        val done = p.getString("done_uri", null)
        if (!done.isNullOrBlank()) return Uri.parse(done)
        val legacy = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, IpswRepository.FILE_NAME) }
        if (legacy != null && legacy.exists() && legacy.length() > 0L) return Uri.fromFile(legacy)
        return null
    }
}

private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
    var count: Long = 0L
        private set

    override fun read(): Int {
        val b = super.read()
        if (b >= 0) count++
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) count += n
        return n
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()

private fun querySize(context: Context, uri: Uri): Long {
    val fromProvider = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
        } ?: 0L
    }.getOrDefault(0L)
    if (fromProvider > 0L) return fromProvider
    return runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }.let { if (it == null || it < 0) 0L else it }
    }.getOrDefault(0L)
}

object IpswFileReader {

    /**
     * Читает выбранный IPSW: находит внутри zip файл BuildManifest.plist и достаёт из него
     * ProductVersion / ProductBuildVersion / ProductType. Содержимое IPSW не изменяется.
     */
    fun read(context: Context, uri: Uri, onStage: (String) -> Unit): IpswManifest {
        val resolver = context.contentResolver
        val fileName = queryDisplayName(context, uri) ?: IpswRepository.FILE_NAME
        val size = querySize(context, uri)

        onStage("Открываем IPSW…")
        var manifestBytes: ByteArray? = null
        var scanned = 0L
        var lastReport = 0L
        val raw = resolver.openInputStream(uri) ?: throw IOException("Не удалось открыть выбранный файл")
        raw.use { input ->
            val counting = CountingInputStream(input)
            ZipInputStream(BufferedInputStream(counting, 1 shl 16)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name == "BuildManifest.plist") {
                        onStage("Читаем BuildManifest.plist…")
                        manifestBytes = readEntry(zip, 8 * 1024 * 1024)
                        break
                    }
                    scanned = counting.count
                    if (scanned - lastReport >= 32L * 1024 * 1024) {
                        lastReport = scanned
                        onStage("Ищем BuildManifest.plist… прочитано ${IpswRepository.formatBytes(scanned)}")
                    }
                }
            }
        }
        val bytes = manifestBytes
            ?: throw IOException("Внутри файла нет BuildManifest.plist — это не IPSW или архив повреждён")
        if (bytes.isEmpty()) throw IOException("BuildManifest.plist пустой")
        val text = String(bytes, Charsets.UTF_8)
        val version = Regex("<key>ProductVersion</key>\\s*<string>([^<]+)</string>").find(text)?.groupValues?.get(1)
            ?: throw IOException("В BuildManifest.plist не указана ProductVersion")
        val build = Regex("<key>ProductBuildVersion</key>\\s*<string>([^<]+)</string>").find(text)?.groupValues?.get(1)
            ?: "—"
        val type = Regex("<key>ProductType</key>\\s*<string>([^<]+)</string>").find(text)?.groupValues?.get(1)
            ?: "iPhone7,1"
        onStage("Прошивка распознана")
        return IpswManifest(
            productVersion = version,
            productBuild = build,
            productType = type,
            sizeBytes = size,
            fileName = fileName,
            source = "Файл IPSW выбран вручную",
            importedAt = System.currentTimeMillis()
        )
    }

    private fun readEntry(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = input.read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

object IpaFileReader {

    /**
     * Читает .ipa (это zip): находит Payload/<name>.app/Info.plist, разбирает его (binary или XML plist),
     * вытаскивает имя, bundle id, версию, минимальную iOS и иконку приложения.
     */
    fun read(context: Context, uri: Uri, onStage: (String) -> Unit): IpaApp {
        val resolver = context.contentResolver
        val fileName = queryDisplayName(context, uri) ?: "app.ipa"
        onStage("Открываем .ipa…")

        val firstPass = resolver.openInputStream(uri)?.use { input -> findInfoPlist(input, onStage) }
            ?: throw IOException("В .ipa не найден Payload/<name>.app/Info.plist — это не IPA-архив")
        val appDir = firstPass.first
        val pl = firstPass.second
        val plist = parsePlist(pl)
        val bundleId = plist.string("CFBundleIdentifier").ifBlank { "unknown.bundle" }
        val displayName = plist.string("CFBundleDisplayName").ifBlank { plist.string("CFBundleName") }.ifBlank { fileName.removeSuffix(".ipa") }
        val version = plist.string("CFBundleShortVersionString").ifBlank { plist.string("CFBundleVersion") }.ifBlank { "1.0" }
        val build = plist.string("CFBundleVersion").ifBlank { version }
        val minOs = plist.string("MinimumOSVersion").ifBlank { "—" }

        onStage("Ищем иконку приложения…")
        val iconCandidates = iconCandidatesOf(plist)
        val iconBytes = resolver.openInputStream(uri)?.use { input ->
            findBestIcon(input, appDir, iconCandidates, onStage)
        }

        onStage("Сохраняем данные приложения…")
        var iconPath = ""
        if (iconBytes != null && iconBytes.isNotEmpty()) {
            val safe = bundleId.replace(Regex("[^A-Za-z0-9._-]"), "_") + "_" + version.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val file = File(EmulatorStore.iconDir(context), "$safe.png")
            runCatching { file.writeBytes(iconBytes) }.onSuccess { iconPath = file.absolutePath }
        }
        onStage("Готово")
        return IpaApp(
            id = "$bundleId@$version",
            name = displayName,
            bundleId = bundleId,
            version = version,
            build = build,
            minOs = minOs,
            iconFile = iconPath,
            fileName = fileName,
            importedAt = System.currentTimeMillis()
        )
    }

    private fun findInfoPlist(input: InputStream, onStage: (String) -> Unit): Pair<String, ByteArray>? {
        val counting = CountingInputStream(input)
        ZipInputStream(BufferedInputStream(counting, 1 shl 16)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (name.startsWith("Payload/") && name.endsWith("/Info.plist") && name.count { it == '/' } == 2) {
                    onStage("Найден Info.plist, разбираем…")
                    val bytes = readEntryLimited(zip, 4 * 1024 * 1024) ?: return null
                    return name.substringBeforeLast('/') to bytes
                }
            }
        }
        return null
    }

    private fun findBestIcon(
        input: InputStream,
        appDir: String,
        candidates: List<String>,
        onStage: (String) -> Unit
    ): ByteArray? {
        var bestScore = 0
        var bestName = ""
        var bestBytes: ByteArray? = null
        val counting = CountingInputStream(input)
        ZipInputStream(BufferedInputStream(counting, 1 shl 16)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (!name.startsWith("$appDir/")) continue
                val base = name.substringAfterLast('/')
                if (!base.lowercase().endsWith(".png")) continue
                val stem = base.substringBeforeLast('.')
                val score = iconScore(stem, candidates)
                if (score > bestScore) {
                    val bytes = readEntryLimited(zip, 4 * 1024 * 1024) ?: continue
                    if (bytes.isNotEmpty()) {
                        bestScore = score
                        bestName = base
                        bestBytes = bytes
                    }
                    if (score >= 7) break
                }
            }
        }
        if (bestBytes != null) onStage("Извлечена иконка: $bestName")
        return bestBytes
    }

    private fun readEntryLimited(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = input.read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        val arr = out.toByteArray()
        return if (arr.isEmpty()) null else arr
    }

    private fun iconCandidatesOf(plist: Map<String, Any?>): List<String> {
        val names = mutableListOf<String>()
        fun add(value: Any?) {
            when (value) {
                is String -> if (value.isNotBlank()) names.add(value)
                is List<*> -> value.forEach { if (it is String && it.isNotBlank()) names.add(it) }
            }
        }
        val icons = plist["CFBundleIcons"] as? Map<*, *>
        val primary = icons?.get("CFBundlePrimaryIcon") as? Map<*, *>
        add(primary?.get("CFBundleIconFiles"))
        add(primary?.get("CFBundleIconName"))
        add(icons?.get("CFBundleIconName"))
        add(plist["CFBundleIconFiles"])
        add(plist["CFBundleIconFile"])
        val ipad = plist["CFBundleIcons~ipad"] as? Map<*, *>
        val ipadPrimary = ipad?.get("CFBundlePrimaryIcon") as? Map<*, *>
        add(ipadPrimary?.get("CFBundleIconFiles"))
        return names
    }

    private fun iconScore(stem: String, candidates: List<String>): Int {
        var baseScore = 0
        for (c in candidates) {
            val base = c.removeSuffix(".png").substringAfterLast('/')
            if (base.isBlank()) continue
            if (stem.equals(base, ignoreCase = true) || stem.startsWith(base + "@") || stem.startsWith(base + "~")) {
                baseScore = 3
                break
            }
        }
        if (baseScore == 0) {
            if (stem.startsWith("AppIcon") || stem == "Icon" || stem.startsWith("Icon@") || stem.startsWith("Icon-")) {
                baseScore = 1
            } else if (stem.contains("AppIcon", ignoreCase = true) || stem.startsWith("Icon", ignoreCase = true)) {
                baseScore = 1
            }
        }
        if (baseScore == 0) return 0
        val scale = when {
            stem.contains("@3x") -> 4
            stem.contains("@2x") -> 3
            else -> 2
        }
        return baseScore + scale
    }
}

// ---------------------------------------------------------------------------------------------
// Info.plist: binary plist (bplist00) + простой XML-fallback
// ---------------------------------------------------------------------------------------------

fun parsePlist(bytes: ByteArray): Map<String, Any?> {
    if (bytes.size >= 8 && String(bytes, 0, 6, Charsets.US_ASCII) == "bplist") {
        return runCatching { BinaryPlist(bytes).parseRoot() as? Map<String, Any?> ?: emptyMap() }.getOrDefault(emptyMap())
    }
    return parseXmlPlist(String(bytes, Charsets.UTF_8))
}

private fun Map<String, Any?>.string(key: String): String = when (val v = this[key]) {
    is String -> v.trim()
    is Number -> v.toString()
    is Boolean -> v.toString()
    else -> ""
}

private fun parseXmlPlist(text: String): Map<String, Any?> = runCatching {
    val parser = Xml.newPullParser()
    parser.setInput(StringReader(text))
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG && parser.name == "plist") {
            val value = parseXmlValue(parser)
            @Suppress("UNCHECKED_CAST")
            return@runCatching value as? Map<String, Any?> ?: emptyMap()
        }
        event = parser.next()
    }
    emptyMap()
}.getOrElse { parseXmlPlistFlat(text) }

/** Вызывается, когда парсер стоит на START_TAG значения (dict/array/string/...). */
private fun parseXmlValueAt(parser: XmlPullParser): Any? = when (parser.name) {
    "dict" -> parseXmlDict(parser)
    "array" -> parseXmlArray(parser)
    "string" -> readXmlText(parser)
    "integer" -> readXmlText(parser).trim().toLongOrNull() ?: 0L
    "real" -> readXmlText(parser).trim().toDoubleOrNull() ?: 0.0
    "true" -> { readXmlText(parser); true }
    "false" -> { readXmlText(parser); false }
    "date", "data" -> readXmlText(parser)
    else -> readXmlText(parser)
}

/** Вызывается, когда парсер стоит на END_TAG ключа или на START_TAG контейнера: доходит до START_TAG значения. */
private fun parseXmlValue(parser: XmlPullParser): Any? {
    var event = parser.next()
    while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_TAG && event != XmlPullParser.END_DOCUMENT) {
        event = parser.next()
    }
    if (event != XmlPullParser.START_TAG) return null
    return parseXmlValueAt(parser)
}

private fun parseXmlDict(parser: XmlPullParser): Map<String, Any?> {
    val map = LinkedHashMap<String, Any?>()
    while (true) {
        val event = parser.next()
        if (event == XmlPullParser.END_DOCUMENT) break
        if (event == XmlPullParser.END_TAG && parser.name == "dict") break
        if (event == XmlPullParser.START_TAG && parser.name == "key") {
            val key = readXmlText(parser)
            map[key] = parseXmlValue(parser)
        }
    }
    return map
}

private fun parseXmlArray(parser: XmlPullParser): List<Any?> {
    val list = ArrayList<Any?>()
    while (true) {
        var event = parser.next()
        while (event == XmlPullParser.TEXT && parser.text.isNullOrBlank()) event = parser.next()
        if (event == XmlPullParser.END_DOCUMENT) break
        if (event == XmlPullParser.END_TAG && parser.name == "array") break
        if (event == XmlPullParser.START_TAG) list.add(parseXmlValueAt(parser))
    }
    return list
}

private fun readXmlText(parser: XmlPullParser): String {
    val sb = StringBuilder()
    var event = parser.next()
    while (event != XmlPullParser.END_TAG && event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.TEXT) sb.append(parser.text ?: "")
        event = parser.next()
    }
    return sb.toString().trim()
}

private fun parseXmlPlistFlat(text: String): Map<String, Any?> {
    val map = LinkedHashMap<String, Any?>()
    val re = Regex("""<key>([^<]+)</key>\s*<(string|integer|real)>([^<]*)</(?:string|integer|real)>|<key>([^<]+)</key>\s*<(true|false)\s*/>""")
    for (m in re.findAll(text)) {
        if (m.groupValues[1].isNotEmpty()) {
            val key = m.groupValues[1]
            val value = m.groupValues[3]
            map[key] = if (m.groupValues[2] == "integer") value.toLongOrNull() ?: value else value
        } else if (m.groupValues[4].isNotEmpty()) {
            map[m.groupValues[4]] = m.groupValues[5] == "true"
        }
    }
    return map
}

private class BinaryPlist(private val data: ByteArray) {
    private val offsetSize: Int
    private val refSize: Int
    private val numObjects: Int
    private val topObject: Int
    private val offsets: IntArray

    init {
        if (data.size < 40) throw IOException("Повреждённый binary plist")
        val t = data.size - 32
        offsetSize = data[t + 6].toInt() and 0xFF
        refSize = data[t + 7].toInt() and 0xFF
        val count = readUInt(t + 8, 8)
        val top = readUInt(t + 16, 8)
        val tableOffset = readUInt(t + 24, 8)
        if (offsetSize !in 1..8 || refSize !in 1..8) throw IOException("Повреждённый binary plist")
        if (count <= 0L || count > 2_000_000L || top < 0 || top >= count) throw IOException("Повреждённый binary plist")
        if (tableOffset < 8 || tableOffset + count * offsetSize > data.size) throw IOException("Повреждённый binary plist")
        numObjects = count.toInt()
        topObject = top.toInt()
        offsets = IntArray(numObjects) { i ->
            val o = readUInt((tableOffset + i.toLong() * offsetSize).toInt(), offsetSize)
            if (o < 0 || o >= data.size) throw IOException("Повреждённый binary plist")
            o.toInt()
        }
    }

    fun parseRoot(): Any? = parseObject(topObject, 0)

    private fun readUInt(pos: Int, size: Int): Long {
        var v = 0L
        for (i in 0 until size) {
            v = (v shl 8) or (data[pos + i].toLong() and 0xFFL)
        }
        return v
    }

    private fun parseObject(index: Int, depth: Int): Any? {
        if (depth > 48 || index < 0 || index >= numObjects) return null
        val pos = intArrayOf(offsets[index])
        val marker = readByte(pos)
        val type = marker shr 4
        val low = marker and 0x0F
        return when (type) {
            0x0 -> when (low) {
                0x8 -> false
                0x9 -> true
                else -> null
            }
            0x1 -> {
                val byteCount = if (low == 0x0F) {
                    val m = readByte(pos)
                    1 shl (m and 0x0F)
                } else {
                    1 shl low
                }
                val v = readUIntChecked(pos, byteCount)
                if (byteCount == 8) v else v
            }
            0x2 -> {
                val byteCount = 1 shl low
                when (byteCount) {
                    4 -> Float.fromBits(readUIntChecked(pos, 4).toInt()).toDouble()
                    8 -> Double.fromBits(readUIntChecked(pos, 8))
                    else -> null
                }
            }
            0x3 -> if (pos[0] + 8 > data.size) null else Double.fromBits(readUIntChecked(pos, 8))
            0x4 -> {
                val len = readLength(pos, low)
                if (len < 0 || len > data.size - pos[0]) return null
                val arr = data.copyOfRange(pos[0], pos[0] + len.toInt())
                pos[0] += len.toInt()
                arr
            }
            0x5 -> {
                val len = readLength(pos, low)
                if (len < 0 || len > data.size - pos[0]) return null
                val s = String(data, pos[0], len.toInt(), Charsets.US_ASCII)
                pos[0] += len.toInt()
                s
            }
            0x6 -> {
                val len = readLength(pos, low)
                if (len < 0 || len * 2 > data.size - pos[0]) return null
                val s = String(data, pos[0], (len * 2).toInt(), Charsets.UTF_16BE)
                pos[0] += (len * 2).toInt()
                s
            }
            0x8 -> {
                val byteCount = low + 1
                readUIntChecked(pos, byteCount)
            }
            0xA, 0xC -> {
                val len = readLength(pos, low)
                if (len < 0 || len > 100_000) return null
                val list = ArrayList<Any?>(len.toInt())
                for (i in 0 until len.toInt()) {
                    val ref = readUIntChecked(pos, refSize).toInt()
                    list.add(parseObject(ref, depth + 1))
                }
                list
            }
            0xD -> {
                val len = readLength(pos, low)
                if (len < 0 || len > 100_000) return null
                val keys = ArrayList<Int>(len.toInt())
                for (i in 0 until len.toInt()) keys.add(readUIntChecked(pos, refSize).toInt())
                val map = LinkedHashMap<String, Any?>()
                for (i in 0 until len.toInt()) {
                    val ref = readUIntChecked(pos, refSize).toInt()
                    val key = parseObject(keys[i], depth + 1)?.toString() ?: continue
                    map[key] = parseObject(ref, depth + 1)
                }
                map
            }
            else -> null
        }
    }

    private fun readByte(pos: IntArray): Int {
        if (pos[0] >= data.size) throw IOException("Повреждённый binary plist")
        return data[pos[0]++].toInt() and 0xFF
    }

    private fun readLength(pos: IntArray, low: Int): Long {
        if (low != 0x0F) return low.toLong()
        val m = readByte(pos)
        val byteCount = 1 shl (m and 0x0F)
        if (byteCount > 8) return -1
        return readUIntChecked(pos, byteCount)
    }

    private fun readUIntChecked(pos: IntArray, size: Int): Long {
        if (size !in 1..8 || pos[0] + size > data.size) throw IOException("Повреждённый binary plist")
        val v = readUInt(pos[0], size)
        pos[0] += size
        return v
    }
}
