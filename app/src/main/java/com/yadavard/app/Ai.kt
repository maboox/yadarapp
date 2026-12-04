package com.yadavard.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The OpenRouter key is typed on the phone, encrypted with Android Keystore and never leaves it except to OpenRouter. */
class AiSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("local_ai_settings", Context.MODE_PRIVATE)
    private val alias = "yadar_openrouter_key_v1"

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }

    fun saveKey(value: String) {
        if (clean(value).isBlank()) { prefs.edit().remove("key").apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val encrypted = cipher.doFinal(clean(value).toByteArray(StandardCharsets.UTF_8))
        prefs.edit().putString("key", Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)).apply()
    }

    fun key(): String? {
        val stored = prefs.getString("key", null) ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.DEFAULT)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            }
            clean(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), StandardCharsets.UTF_8)).ifBlank { null }
        } catch (_: Exception) { null }
    }

    /**
     * Keys are plain ASCII. Pasting from chat apps or a Persian keyboard can add invisible characters
     * (direction marks, spaces, line breaks) or a "Bearer" prefix, which break the Authorization header.
     */
    private fun clean(value: String): String =
        value.filter { it.code in 33..126 }.removePrefix("Bearer").removePrefix("bearer")

    fun hasKey(): Boolean = !key().isNullOrBlank()

    var model: String
        get() = prefs.getString("text_model", null)?.takeIf { it.isNotBlank() } ?: "openai/gpt-4o-mini"
        set(value) { prefs.edit().putString("text_model", value.trim()).apply() }

    var audioModel: String
        get() = prefs.getString("audio_model", null)?.takeIf { it.isNotBlank() } ?: FALLBACK_AUDIO_MODEL
        set(value) { prefs.edit().putString("audio_model", value.trim()).apply() }

    /**
     * "Use my own AI": requests go straight from the phone to the user's own provider with their key and use no
     * Yadimo tokens. Off by default; people who already saved a key before accounts existed keep using it.
     */
    var personal: Boolean
        get() = prefs.getBoolean("personal", hasKey())
        set(value) { prefs.edit().putBoolean("personal", value).apply() }

    /** OpenAI-compatible endpoint for the own key: OpenRouter, AvalAI, Liara… */
    var baseUrl: String
        get() = prefs.getString("base_url", null)?.takeIf { it.isNotBlank() }?.trimEnd('/') ?: OPENROUTER_URL
        set(value) { prefs.edit().putString("base_url", value.trim().trimEnd('/')).apply() }

    val isOpenRouter: Boolean get() = baseUrl.contains("openrouter.ai")
}

const val OPENROUTER_URL = "https://openrouter.ai/api/v1"
const val AVALAI_URL = "https://api.avalai.ir/v1"

/** How long one voice request may be: five minutes, with a warning in the last minute. */
object VoiceLimits {
    const val MAX_SECONDS = 300
    const val WARN_SECONDS = 240
    /** The longest part sent to be transcribed at once (stays under the server's upload limit). */
    private const val PART_SECONDS = 240

    /** "One minute left" style text for the last minute, or "" before it. */
    fun warning(seconds: Int): String {
        if (seconds < WARN_SECONDS) return ""
        val left = (MAX_SECONDS - seconds).coerceAtLeast(0)
        return if (left >= 60) t("۱ دقیقهٔ دیگر جا داری", "1 minute left") else t("${n(left)} ثانیهٔ دیگر جا داری", "$left s left")
    }

    /** Cuts a 16 kHz mono WAV made by [VoiceRecorder] into parts of at most four minutes (just the file when it is short). */
    fun split(file: java.io.File, dir: java.io.File): List<java.io.File> {
        val bytesPerSecond = 16_000 * 2
        val max = PART_SECONDS * bytesPerSecond
        val total = (file.length() - 44).toInt()
        if (total <= max + bytesPerSecond * 10) return listOf(file)
        val data = file.readBytes()
        val out = mutableListOf<java.io.File>()
        var offset = 44
        while (offset < data.size) {
            val len = minOf(max, data.size - offset)
            if (len < bytesPerSecond / 2) break
            val part = java.io.File.createTempFile("voice-part-", ".wav", dir)
            part.outputStream().use { o ->
                fun int(v: Int) = o.write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
                fun short(v: Int) = o.write(byteArrayOf(v.toByte(), (v shr 8).toByte()))
                o.write("RIFF".toByteArray()); int(36 + len); o.write("WAVE".toByteArray())
                o.write("fmt ".toByteArray()); int(16); short(1); short(1); int(16_000); int(bytesPerSecond); short(2); short(16)
                o.write("data".toByteArray()); int(len); o.write(data, offset, len)
            }
            out += part
            offset += len
        }
        return out.ifEmpty { listOf(file) }
    }
}

/**
 * Records the user's voice as 16 kHz mono WAV inside the app, so no system assistant (such as Mi AI) is involved.
 * WAV works both with transcription models and as audio input for multimodal chat models.
 */
class VoiceRecorder(private val context: Context) {
    private val rate = 16_000
    private var record: android.media.AudioRecord? = null
    private var thread: Thread? = null
    private val pcm = java.io.ByteArrayOutputStream()
    @Volatile private var running = false
    @Volatile var level = 0f
        private set
    val active get() = running

    @android.annotation.SuppressLint("MissingPermission")
    fun start() {
        discard()
        val min = android.media.AudioRecord.getMinBufferSize(rate, android.media.AudioFormat.CHANNEL_IN_MONO,
            android.media.AudioFormat.ENCODING_PCM_16BIT)
        val r = android.media.AudioRecord(android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
            android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6_400) * 2)
        if (r.state != android.media.AudioRecord.STATE_INITIALIZED) { r.release(); error("microphone unavailable") }
        synchronized(pcm) { pcm.reset() }
        r.startRecording()
        record = r
        running = true
        thread = Thread {
            val buffer = ByteArray(3_200)
            while (running) {
                val n = r.read(buffer, 0, buffer.size)
                if (n <= 0) continue
                synchronized(pcm) { if (pcm.size() < rate * 2 * VoiceLimits.MAX_SECONDS) pcm.write(buffer, 0, n) }
                var peak = 0
                var i = 0
                while (i + 1 < n) { val v = kotlin.math.abs((buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)); if (v > peak) peak = v; i += 2 }
                level = (peak / 32768f).coerceIn(0f, 1f)
            }
        }.also { it.start() }
    }

    /** Stops and returns a WAV file, or null if the recording was too short. */
    fun stop(): java.io.File? {
        if (!running) return null
        running = false
        thread?.join(500); thread = null
        record?.let { runCatching { it.stop() }; it.release() }
        record = null
        val data = synchronized(pcm) { pcm.toByteArray() }
        if (data.size < rate) return null // shorter than half a second
        val file = java.io.File.createTempFile("voice-", ".wav", context.cacheDir)
        file.outputStream().use { out ->
            fun int(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
            fun short(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte()))
            out.write("RIFF".toByteArray()); int(36 + data.size); out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray()); int(16); short(1); short(1); int(rate); int(rate * 2); short(2); short(16)
            out.write("data".toByteArray()); int(data.size); out.write(data)
        }
        return file
    }

    fun discard() {
        running = false
        thread?.join(300); thread = null
        record?.let { runCatching { it.stop() }; it.release() }
        record = null
        synchronized(pcm) { pcm.reset() }
    }
}

/** Multimodal model that accepts audio input on OpenRouter; used by default for voice. */
const val FALLBACK_AUDIO_MODEL = "google/gemini-2.5-flash"
const val FALLBACK_TEXT_MODEL = "openai/gpt-4o-mini"

/** Models known to understand Persian speech through audio input; shown first in the voice-model picker. */
val RECOMMENDED_AUDIO_MODELS = listOf("google/gemini-2.5-flash-lite", "google/gemini-2.5-flash",
    "google/gemini-2.5-pro", "openai/gpt-4o-audio-preview")

/** Quick, inexpensive text models; reasoning and free models can take minutes. */
val RECOMMENDED_TEXT_MODELS = listOf("google/gemini-2.5-flash-lite", "openai/gpt-4o-mini", "openai/gpt-4.1-mini", "google/gemini-2.5-flash")

/** Models known to be slow for short requests (thinking models or free queues). */
fun isSlowModel(id: String): Boolean = id.endsWith(":free") || listOf("-r1", "/r1", "thinking", "/o1", "/o3", "/o4", "qwq", "-pro")
    .any { id.contains(it, ignoreCase = true) }

class OpenRouter(private val context: Context) {
    private val settings = AiSettings(context)
    data class Model(val id: String, val name: String, val free: Boolean)

    private fun fa() = Prefs.language(context) == AppLanguage.FA
    private fun requireKey(): String = settings.key()?.takeIf { it.isNotBlank() }
        ?: error(if (fa()) "ابتدا کلید هوش مصنوعی خودت را در تنظیمات وارد کن" else "Enter your AI key in settings first")

    private fun read(conn: HttpURLConnection): String {
        val code = conn.responseCode
        if (code in 300..399) error((if (fa()) "سرویس هوش مصنوعی درخواست را جای دیگری فرستاد" else "The AI service redirected the request") +
            " ($code → ${conn.getHeaderField("Location")}). " + (if (fa()) "اگر VPN یا پروکسی روشن است، یک‌بار بدون آن امتحان کن." else "If a VPN or proxy is on, try without it."))
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error((if (fa()) "خطای سرویس هوش مصنوعی" else "AI service error") + " ($code): " + body.take(200))
        return body
    }

    suspend fun models(transcription: Boolean = false): List<Model> = withContext(Dispatchers.IO) {
        val url = settings.baseUrl + "/models" + if (transcription && settings.isOpenRouter) "?output_modalities=all" else ""
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer ${requireKey()}")
            // A redirect would silently drop the Authorization header (and turn POST into GET).
            instanceFollowRedirects = false
        }
        try {
            val data = JSONObject(read(conn)).getJSONArray("data")
            buildList {
                for (i in 0 until data.length()) {
                    val item = data.getJSONObject(i)
                    val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val outputs = item.optJSONObject("architecture")?.optJSONArray("output_modalities")
                    val inputs = item.optJSONObject("architecture")?.optJSONArray("input_modalities")
                    fun has(a: JSONArray?, v: String) = a != null && (0 until a.length()).any { a.optString(it) == v }
                    // Voice models must take audio in and give text out (excludes video/music generators).
                    // Providers other than OpenRouter may not describe modalities; then every model is listed.
                    if (transcription && inputs != null) { if (!(has(inputs, "audio") && (outputs == null || has(outputs, "text"))) && !has(outputs, "transcription")) continue }
                    else if (outputs != null && !has(outputs, "text")) continue
                    val pricing = item.optJSONObject("pricing")
                    val free = id.endsWith(":free") || (pricing != null && pricing.length() > 0 &&
                        pricing.keys().asSequence().all { pricing.optString(it).toDoubleOrNull() == 0.0 })
                    add(Model(id, item.optString("name", id).ifBlank { id }, free))
                }
            }.sortedWith(compareByDescending<Model> { it.free }.thenBy { it.name.lowercase() })
        } finally { conn.disconnect() }
    }

    /**
     * Turns a WAV recording into text. Multimodal chat models get the audio directly; transcription models
     * (for example Whisper) use the transcription endpoint, falling back to a multimodal model if that fails.
     */
    suspend fun transcribe(file: java.io.File): String = withContext(Dispatchers.IO) {
        // A long recording (more than about four minutes) goes in parts, so each one stays under the upload limit.
        val parts = VoiceLimits.split(file, context.cacheDir)
        if (parts.size > 1) {
            file.delete()
            return@withContext parts.mapIndexed { i, part ->
                runCatching { transcribeOne(part) }.getOrElse { e -> parts.drop(i + 1).forEach { it.delete() }; throw e }
            }.joinToString(" ").trim()
        }
        transcribeOne(file)
    }

    private fun transcribeOne(file: java.io.File): String = run {
        // Signed-in users without their own key: the Yadimo server transcribes and deducts tokens.
        if (!settings.personal) return@run try { Account.transcribe(context, file).trim()
            .ifBlank { error(if (fa()) "صدایی تشخیص داده نشد" else "No speech recognized") } } finally { file.delete() }
        if (!Account.isLoggedIn(context)) { Account.loginRequested.value = true; file.delete()
            throw LoggedOutException(if (fa()) "برای استفاده از هوش مصنوعی وارد حسابت شو" else "Sign in to use the assistant") }
        try {
            val model = settings.audioModel
            val speechOnly = listOf("whisper", "transcribe").any { model.contains(it, ignoreCase = true) }
            val attempts = buildList<Pair<String, () -> String>> {
                add(model to { if (speechOnly) transcriptionEndpoint(file, model) else chatTranscribe(file, model) })
                if (model != FALLBACK_AUDIO_MODEL) add(FALLBACK_AUDIO_MODEL to { chatTranscribe(file, FALLBACK_AUDIO_MODEL) })
            }
            val errors = mutableListOf<String>()
            for ((name, attempt) in attempts) {
                val text = runCatching(attempt).onFailure { errors += "$name: ${it.message}" }.getOrNull()?.trim()
                if (!text.isNullOrBlank()) return@run text
            }
            error(errors.joinToString("\n").ifBlank { if (fa()) "صدایی تشخیص داده نشد" else "No speech recognized" })
        } finally { file.delete() }
    }

    /** Checks the saved key against OpenRouter and returns a short description of the account. */
    suspend fun testKey(): String = withContext(Dispatchers.IO) {
        if (!settings.isOpenRouter) {
            // Other providers have no key-info endpoint; listing models proves the key works.
            val count = models().size
            return@withContext (if (fa()) "کلید معتبر است ✓ • $count مدل" else "Key is valid ✓ • $count models")
        }
        val conn = (URL(settings.baseUrl + "/key").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer ${requireKey()}")
            instanceFollowRedirects = false
        }
        try {
            val data = JSONObject(read(conn)).optJSONObject("data")
            val label = data?.optString("label").orEmpty()
            val remaining = data?.opt("limit_remaining")?.takeIf { it != JSONObject.NULL }?.toString()
            (if (fa()) "کلید معتبر است ✓" else "Key is valid ✓") + (if (label.isNotBlank()) " ($label)" else "") +
                (remaining?.let { if (fa()) " • اعتبار باقی‌مانده: $it" else " • remaining: $it" } ?: "")
        } finally { conn.disconnect() }
    }

    private fun transcriptionEndpoint(file: java.io.File, model: String): String {
        val boundary = "Yadimo${System.currentTimeMillis()}"
        val conn = (URL(settings.baseUrl + "/audio/transcriptions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 20_000; readTimeout = 90_000
            setRequestProperty("Authorization", "Bearer ${requireKey()}")
            // A redirect would silently drop the Authorization header (and turn POST into GET).
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("X-Title", "Yadimo")
        }
        try {
            conn.outputStream.use { out ->
                fun field(name: String, value: String) =
                    out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
                field("model", model)
                field("language", if (fa()) "fa" else "en")
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\nContent-Type: audio/wav\r\n\r\n".toByteArray())
                file.inputStream().use { it.copyTo(out) }
                out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            return JSONObject(read(conn)).optString("text")
        } finally { conn.disconnect() }
    }

    private fun chatTranscribe(file: java.io.File, model: String): String {
        val audio = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        val instruction = "Transcribe this voice note exactly as spoken, in its original language (usually Persian). " +
            "Reply with the transcript only, no quotes or explanations."
        val body = JSONObject().put("model", model).put("temperature", 0).put("max_tokens", 1000)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", JSONArray()
                .put(JSONObject().put("type", "text").put("text", instruction))
                .put(JSONObject().put("type", "input_audio").put("input_audio", JSONObject().put("data", audio).put("format", "wav"))))))
        return complete(body, 60_000)
    }

    /**
     * Sends a chat completion and returns the message text. Reasoning ("thinking") is switched off because it
     * made simple requests take minutes; models that cannot turn it off are retried with their default.
     */
    private fun complete(body: JSONObject, timeout: Int): String {
        // Without an own key, the Yadimo server answers (it picks the model and deducts tokens).
        if (!settings.personal) return Account.chat(context, body)
        if (!Account.isLoggedIn(context)) { Account.loginRequested.value = true
            throw LoggedOutException(if (fa()) "برای استفاده از هوش مصنوعی وارد حسابت شو" else "Sign in to use the assistant") }
        fun send(payload: JSONObject): String {
            val conn = (URL(settings.baseUrl + "/chat/completions").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = timeout
                setRequestProperty("Authorization", "Bearer ${requireKey()}")
                // A redirect would silently drop the Authorization header (and turn POST into GET).
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Title", "Yadimo")
            }
            try {
                conn.outputStream.use { it.write(payload.toString().toByteArray(StandardCharsets.UTF_8)) }
                return JSONObject(read(conn)).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
            } finally { conn.disconnect() }
        }
        if (!settings.isOpenRouter) return send(body)
        val fast = JSONObject(body.toString())
            .put("reasoning", JSONObject().put("enabled", false).put("exclude", true))
            .put("provider", JSONObject().put("sort", "latency"))
        return try { send(fast) } catch (e: IllegalStateException) {
            // 400 = the model rejected an option (for example mandatory reasoning); try once more without them.
            if (e.message?.contains("(400)") == true) send(body) else throw e
        }
    }

    /** One medicine found in a spoken or typed description. [times] are minutes after midnight. */
    data class MedDraft(val name: String, val form: String, val strength: String, val dose: Double, val unit: String, val times: List<Int>,
                        val everyDays: Int, val weekdays: Int, val asNeeded: Boolean, val stock: Double?, val food: String,
                        val courseDays: Int?, val note: String)

    /** Understands "metformin 500 morning and night after meals, 60 tablets" into medicines with times, dose, schedule and stock. */
    suspend fun extractMeds(text: String): List<MedDraft> = withContext(Dispatchers.IO) {
        val prompt = """You turn a spoken or typed description of medicines into data for a medicine reminder app.
The user usually speaks Persian. Return ONLY JSON: {"meds":[{"name":"<name as said>","form":"PILL|CAPSULE|SYRUP|INJECTION|DROPS|INHALER|CREAM|OTHER","strength":"<e.g. 500 mg or empty>","dose":<amount each time, default 1>,"unit":"<tablet, ml, drop, puff, unit… in the user's language, or empty>","times":["HH:mm",...],"every_days":<1 = every day, 2 = every other day…>,"weekdays":[ISO 1=Monday..7=Sunday] or [],"as_needed":<true if only when needed>,"stock":<how many the user has, or null>,"food":"ANY|BEFORE|AFTER|WITH|EMPTY","course_days":<number of days of the course or null>,"note":"<extra said, or empty>"}]}
Rules: one entry per medicine; take names only from what was said, never invent medicines. Times of day: morning/صبح 08:00, noon/ظهر 13:00, afternoon/عصر 16:00, evening/عصر-غروب 19:00, night/شب 22:00, before sleep/قبل از خواب 23:00. "Twice a day" = 08:00 and 20:00; "three times a day" = 08:00, 14:00, 20:00; "four times" = 08:00, 12:00, 16:00, 20:00; "every 8 hours" = 06:00, 14:00, 22:00; "every 12 hours" = 08:00 and 20:00; "once a day" with no time = 08:00. "قبل از غذا"=BEFORE, "بعد از غذا"=AFTER, "همراه غذا"=WITH, "ناشتا / معده خالی"=EMPTY, otherwise ANY. "یک روز در میان" = every_days 2. Weekly on given days = weekdays. If no schedule is said at all, use every_days 1 and one time at 08:00.
User said: $text"""
        val raw = chat(prompt)
        val json = runCatching { JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1)) }.getOrElse {
            error(if (fa()) "نتوانستم داروها را بفهمم؛ دوباره و کوتاه‌تر بگو." else "Couldn't read the medicines; try again, shorter.")
        }
        val arr = json.optJSONArray("meds") ?: JSONArray()
        (0 until minOf(arr.length(), 50)).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.str("name")?.trim()?.take(80)?.ifBlank { null } ?: return@mapNotNull null
            val times = o.optJSONArray("times")?.let { a -> (0 until a.length()).mapNotNull { j ->
                val bits = a.optString(j).trim().split(':'); val h = bits.getOrNull(0)?.toIntOrNull(); val m = bits.getOrNull(1)?.toIntOrNull() ?: 0
                if (h != null && h in 0..23 && m in 0..59) h * 60 + m else null
            } }.orEmpty().distinct().sorted().ifEmpty { listOf(8 * 60) }
            var mask = 0
            o.optJSONArray("weekdays")?.let { d -> for (j in 0 until d.length()) d.optInt(j).takeIf { it in 1..7 }?.let { mask = mask or (1 shl (it - 1)) } }
            MedDraft(name, o.str("form")?.uppercase()?.takeIf { it in MedLogic.forms } ?: "PILL", o.str("strength").orEmpty().take(40),
                o.optDouble("dose", 1.0).takeIf { it > 0 && it <= 1000 } ?: 1.0, o.str("unit").orEmpty().take(20), times,
                (o.int("every_days") ?: 1).coerceIn(1, 365), mask, o.optBoolean("as_needed"), o.optDouble("stock", -1.0).takeIf { it >= 0 },
                o.str("food")?.uppercase()?.takeIf { it in listOf("ANY", "BEFORE", "AFTER", "WITH", "EMPTY") } ?: "ANY",
                o.int("course_days")?.takeIf { it in 1..3650 }, o.str("note").orEmpty().take(200))
        }
    }

    /** One person found in a spoken or typed list: a level of the app, or a gap in days of their own. */
    data class PersonDraft(val name: String, val levelId: String?, val everyDays: Int?, val note: String)

    /**
     * Understands a list such as "Sara and Ali every week, grandma every two weeks, Reza only on Eids" and says which level
     * each person belongs to. People are only taken from what was said.
     */
    suspend fun extractPeople(text: String, levels: List<RelLevel>): List<PersonDraft> = withContext(Dispatchers.IO) {
        val rules = levels.joinToString("\n") { l ->
            "- id=${l.id} | ${l.name} | " + buildList {
                if (l.everyDays > 0) add("every ${l.everyDays} days")
                if (l.occasions.isNotEmpty() || l.birthday) add("on occasions (Eids, Nowruz…)" + if (l.birthday) " and birthdays" else "")
            }.joinToString("; ")
        }
        val prompt = """You turn a spoken or typed list of people into data for an app that reminds the user to keep in touch.
The user usually speaks Persian. Levels the app has (id | name | rule):
$rules
Return ONLY JSON: {"people":[{"name":"<name as said>","level":"<id of the best level, or null>","every_days":<integer or null>,"note":"<extra said about them or empty>"}]}
Rules: one entry per person; take names only from what was said, never invent people. Choose the level whose name or rule matches what was said ("هر هفته" = weekly, "فقط عیدها" = the occasions level…). If a gap is said that no level has (e.g. "هر ۱۰ روز", "هر سه ماه"), set level to null and every_days to that gap in days. If nothing was said for a person, set level to null and every_days to null.
User said: $text"""
        val raw = chat(prompt)
        val json = runCatching { JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1)) }.getOrElse {
            error(if (fa()) "نتوانستم اسم‌ها را بفهمم؛ دوباره و کوتاه‌تر بگو." else "Couldn't read the names; try again, shorter.")
        }
        val arr = json.optJSONArray("people") ?: JSONArray()
        (0 until minOf(arr.length(), 200)).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.str("name")?.trim()?.take(80)?.ifBlank { null } ?: return@mapNotNull null
            val level = o.str("level")?.takeIf { id -> levels.any { it.id == id } }
            PersonDraft(name, level, o.int("every_days")?.takeIf { it in 1..3650 }, o.str("note").orEmpty().take(200))
        }
    }

    /**
     * Turns a sentence (or a voice transcript) into one or more reminder drafts with every option the user
     * mentioned. Options the user did not mention keep the app defaults.
     */
    suspend fun parseMany(text: String): List<Reminder> = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val calendar = Prefs.calendar(context)
        val today = Dates.formatDate(now.toLocalDate(), CalendarSystem.PERSIAN, AppLanguage.EN)
        val prompt = """You turn what the user said into reminders. The user may mention SEVERAL separate tasks; create one reminder per task.
Return ONLY compact JSON: {"reminders":[ ... ]} with no prose. Leave out fields that are null, empty or default to keep it short.
Current local time: $now (time zone $zone, ${now.dayOfWeek}). Today in the Persian calendar: $today. Default calendar: $calendar.
The user usually speaks Persian (or English). Interpret dates with the default calendar; 14xx years are Persian, 20xx Gregorian.
Fields of each reminder (use null for anything the user did not mention):
- title: short task in the user's language, without date/time or option words
- note: extra details the user gave, or null
- first_at: ISO-8601 local date-time WITH offset of the first due moment, in the future
- unit: NONE | HOURS | DAYS | WEEKS | MONTHS | YEARS | AFTER_DONE_DAYS
- every: integer >= 1
- weekdays: ISO weekday numbers (1=Monday..7=Sunday) for WEEKS, else []
- month_day: 1..31 for a fixed day of month, -1 for the last day, 0 otherwise
- calendar: PERSIAN | GREGORIAN | HIJRI for monthly/yearly rules (the calendar the rule counts in)
- occasion, date_calendar, date_month, date_day, date_year, offset_days, save_as: see the note on other calendars below
- until: ISO date (yyyy-MM-dd, Gregorian) when the repetition ends, or null
- category: one key from this list, the best fit for the task (medicine/pills → MEDICINE, doctor/dentist/clinic → DOCTOR, gym/running → SPORT…); GENERAL if nothing fits: ${Categories.promptList(context)}
- important: true only if the user says it is important/urgent/مهم/فوری
- alert_style: "ALARM" if the user asks for an alarm, ringing, loud sound, full screen, wake me up, زنگ, آلارم, تمام صفحه, با صدا, بیدارم کن; "NOTIFICATION" if they explicitly ask for a normal/silent notification; otherwise null
- lead_minutes: advance notice in minutes if the user asks to be told earlier (e.g. "۱۰ دقیقه قبلش خبرم کن" = 10, "یه روز قبل" = 1440, "یک هفته قبل" = 10080), else null
- nag_minutes: if the user asks to keep reminding until done ("تا انجامش ندادم هر ۵ دقیقه یادم بنداز"), the interval in minutes (default 10), else null
Rules: "every 20 days" = DAYS/every=20; "20th of every month" = MONTHS/month_day=20; "every 8 hours" = HOURS/every=8; "10 days after I do it" = AFTER_DONE_DAYS/every=10.
${Occasions.PROMPT}
Default times: morning 09:00, noon 12:00, afternoon 16:00, evening 18:00, night 21:00; a date without a time = 09:00.
No date: today if the time is still ahead, otherwise tomorrow.
User said: $text"""
        val body = JSONObject().put("model", settings.model).put("temperature", 0).put("max_tokens", 12_000)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val raw = complete(body, 60_000)
        val items = parseJson(raw)
        if (items.size > AssistantLimits.MAX_ACTIONS) error(if (fa()) "درخواست خیلی زیاد بود (${items.size} مورد)؛ در هر بار حداکثر ${AssistantLimits.MAX_ACTIONS} یادآوری می‌سازم."
            else "Too many at once (${items.size}); at most ${AssistantLimits.MAX_ACTIONS} reminders per request.")
        val result = items.mapNotNull { runCatching { toReminder(it, text, zone, calendar) }.getOrNull() }
        if (result.isEmpty()) error(if (fa()) "یادآوری‌ای از این جمله پیدا نشد" else "No reminder found in that sentence")
        result
    }

    private fun chat(prompt: String, history: List<Pair<String, String>> = emptyList()): String {
        val messages = JSONArray()
        history.takeLast(3).forEach { (q, a) ->
            messages.put(JSONObject().put("role", "user").put("content", q))
            messages.put(JSONObject().put("role", "assistant").put("content", a))
        }
        messages.put(JSONObject().put("role", "user").put("content", prompt))
        val body = JSONObject().put("model", settings.model).put("temperature", 0).put("max_tokens", 12_000).put("messages", messages)
        return try { complete(body, 45_000) } catch (e: Exception) {
            // A busy or slow model (timeouts, 429, 5xx) gets one retry on a quick default model.
            val retry = e is java.io.IOException || Regex("\\((429|5\\d\\d)\\)").containsMatchIn(e.message.orEmpty())
            if (!retry || !settings.personal || settings.model == FALLBACK_TEXT_MODEL) throw e
            complete(JSONObject(body.toString()).put("model", FALLBACK_TEXT_MODEL), 45_000)
        }
    }

    /**
     * The Yadimo assistant: understands requests to create, change, delete, complete or postpone reminders
     * and questions about the schedule. [history] holds earlier (user text, assistant reply) turns.
     */
    suspend fun assist(text: String, history: List<Pair<String, String>> = emptyList()): AssistantResult = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val calendar = Prefs.calendar(context)
        val lang = Prefs.language(context)
        val today = Dates.formatDate(now.toLocalDate(), CalendarSystem.PERSIAN, AppLanguage.FA, withWeekday = true)
        val prompt = """You are «یادیمو», a friendly reminder assistant inside an Android app. The user talks to you (usually in Persian).
Current local time: $now (${now.dayOfWeek}), time zone $zone. Today in the Persian calendar: $today. Default calendar: $calendar.
Reply language: ${if (lang == AppLanguage.FA) "Persian (Farsi), colloquial and short" else "English, short"}.${Prefs.userName(context).takeIf { it.isNotBlank() }?.let { "\nThe user likes to be called \"$it\"; use the name now and then, not in every reply." }.orEmpty()}

${Assistant.context(context)}
Decide what the user wants and return ONLY JSON, no prose:
{"reply": "<what to say back, plain text, max 3 short sentences, no markdown or emojis>", "actions": [ ... ], "show": [ ... ], "choices": [ ... ]}
Action objects:
- {"type":"create","reminder":{...}}  new reminder
- {"type":"update","id":<id>,"changes":{...only the fields that change...}}
- {"type":"delete","id":<id>}   when the user cancels/deletes/removes something
- {"type":"complete","id":<id>} when the user says it is done
- {"type":"missed","id":<id>} when the user says they did NOT do it / missed it / it passed (انجام ندادم، قضا شد، از دستم رفت); this is recorded, unlike delete
- {"type":"postpone","id":<id>,"minutes":<n>} when the user says remind me later / postpone by some time
${if (Plugins.notesOn) """- {"type":"note_create","title":"...","body":"..."} when the user asks to write/save a note (یادداشت، نوت); not a reminder unless they want to be reminded""" else ""}
${if (Plugins.notesOn) """- {"type":"note_update","id":<N id number>, ...} to change a note, with any of: "title"; "append":"<lines to add>"; "check":["item",...] / "uncheck":[...] / "remove":[...] to tick, untick or delete list items (give the item text); "body":"<full new text>" only to rewrite the whole note""" else ""}
${if (Plugins.notesOn) """- {"type":"note_delete","id":<N id number>}""" else ""}
${Finance.promptActions(context)}
"show" lists existing items to display as cards when answering a question (what do I have next week, do I have a work meeting, whose birthday is next, what did I write about X):
- {"type":"reminder","id":<id>,"at":"<ISO local date-time of the relevant occurrence, optional>"}
${if (Plugins.notesOn) """- {"type":"note","id":<N id number>}""" else ""}
Show only the items that answer the question, in time order, at most 20.
${if (Plugins.notesOn) """Note text is plain; lists are one item per line: "• item" for a bullet, "☐ item" for a to-do or shopping item, "☑ item" for a ticked one, "1. item" for numbered steps. Write shopping and to-do lists with ☐ (e.g. body "☐ شیر\n☐ نان"), and add to a list with "append" in the same style.""" else ""}
Keep the JSON compact: leave out every field that is null, empty or not mentioned.
Reminder and change fields (omit when not mentioned):
title, note, first_at (ISO-8601 local date-time WITH offset), unit (NONE|HOURS|DAYS|WEEKS|MONTHS|YEARS|AFTER_DONE_DAYS), every,
weekdays (ISO 1=Monday..7=Sunday), month_day (1..31, -1 = last day), calendar (PERSIAN|GREGORIAN|HIJRI), occasion / date_calendar / date_month / date_day / date_year / offset_days / save_as (see the note on other calendars), until (yyyy-MM-dd Gregorian or null to remove),
category (one key from: ${Categories.promptList(context)}; pick the best fit for new reminders, GENERAL if none fits), important (bool),
alert_style ("ALARM" for alarm / ringing / full screen / wake me up / زنگ / آلارم / تمام صفحه; "NOTIFICATION" only when the user explicitly asks for a plain/silent notification; otherwise leave it out so the user's default is used),
lead_minutes (advance notice), nag_minutes (keep reminding every N minutes until done).
Rules:
- Find existing reminders by meaning, not exact words. Use their #id. Never invent ids.
- If the request is ambiguous (several reminders could match) or unclear, do NOT act: return no actions and ask a short question in "reply".
- Whenever "reply" asks the user something, also give "choices": 2 to 4 very short answers they can tap (e.g. ["صبح","شب"] or the titles of the matching reminders). The user's next message is their answer to your question; then do what they asked originally.
- For questions ("what do I have this week?", "what's tomorrow?", "when is the next birthday?", "what is in my shopping note?") return no actions, put the matching items in "show", and give a short summary in "reply" (the cards show the details, so do not list everything in the text). "Next week" means the 7 days after this week ends (weeks start on Saturday in Persian).
- The user may ask for several things at once; return one action per thing, but never more than ${AssistantLimits.MAX_ACTIONS} actions in one answer.
- Refuse unreasonable or wasteful requests instead of doing them: huge amounts (e.g. "make 10,000 reminders", "a reminder for every minute of the year"), long writing jobs (a book, a long essay or translation into a note), or the same thing repeated many times. Return no actions and reply in one short sentence that it is too much, suggesting a smaller request.
- Rescheduling ("move it to Friday 5pm") is an update with first_at. Changing to repeat is an update with unit/every/...
- Default times: morning 09:00, noon 12:00, afternoon 16:00, evening 18:00, night 21:00; a date without time keeps the reminder's time (or 09:00 for new ones).
- "every 20 days" = DAYS/every=20; "20th of every month" = MONTHS/month_day=20; "every 8 hours" = HOURS/every=8.
- ${Occasions.PROMPT}
- For actions, "reply" briefly says what you will do (e.g. «باشه، قرار دندانپزشکی رو برای جمعه ساعت ۵ گذاشتم»).
User: $text"""
        val raw = chat(prompt, history)
        // A very long answer can be cut off; keep every action that arrived complete instead of failing.
        val json = runCatching { JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1)) }.getOrElse {
            val salvaged = salvageArray(raw, "actions")
            val shownSalvaged = salvageArray(raw, "show")
            if (salvaged.isEmpty() && shownSalvaged.isEmpty()) throw IllegalStateException(if (fa()) "پاسخ دستیار ناقص بود؛ درخواست را کوتاه‌تر یا در چند بخش بگو." else "The answer was cut off; try a shorter request.")
            val reply = Regex("\"reply\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(raw)?.groupValues?.get(1)
                ?.let { runCatching { JSONObject("{\"r\":\"$it\"}").getString("r") }.getOrNull() }.orEmpty()
            JSONObject().put("reply", reply).put("actions", JSONArray(salvaged)).put("show", JSONArray(shownSalvaged))
        }
        val reply = json.optString("reply").trim()
        val all = Repo.all(context).associateBy { it.id }
        val notes = Repo.notes(context).associateBy { it.id }
        fun noteId(a: JSONObject) = a.optString("id").trim().removePrefix("N").removePrefix("n").toLongOrNull() ?: -1L
        val actions = mutableListOf<AssistantAction>()
        val list = json.optJSONArray("actions") ?: JSONArray()
        for (i in 0 until list.length()) {
            val a = list.optJSONObject(i) ?: continue
            val target = all[a.optLong("id", -1)]
            runCatching {
                when (a.optString("type").lowercase()) {
                    "create" -> actions += AssistantAction.Create(toReminder(a.optJSONObject("reminder") ?: a, text, zone, calendar))
                    "update" -> if (target != null) {
                        val after = Assistant.applyChanges(context, target, a.optJSONObject("changes") ?: JSONObject())
                        if (after != target) actions += AssistantAction.Update(target, after)
                    }
                    "delete" -> if (target != null) actions += AssistantAction.Delete(target)
                    "complete", "done" -> if (target != null && !target.done) actions += AssistantAction.Complete(target)
                    "missed", "miss", "not_done" -> if (target != null && !target.done) actions += AssistantAction.Miss(target)
                    "postpone", "snooze" -> if (target != null) actions += AssistantAction.Postpone(target, a.optInt("minutes", 60).coerceIn(1, 60 * 24 * 30))
                    "note_create" -> {
                        val title = a.optString("title").trim().take(200)
                        val body = a.optString("body").trim().take(20_000)
                        if (title.isNotBlank() || body.isNotBlank()) actions += AssistantAction.NoteCreate(Note(title = title.ifBlank { body.lineSequence().first().take(40) }, body = body))
                    }
                    "note_update" -> notes[noteId(a)]?.let { before ->
                        var after = before
                        a.optString("title").trim().takeIf { a.has("title") && it.isNotBlank() }?.let { after = after.copy(title = it.take(200)) }
                        if (a.has("body") && !a.isNull("body")) after = after.copy(body = a.optString("body").take(20_000))
                        a.optString("append").trim().takeIf { it.isNotBlank() }?.let { add ->
                            after = after.copy(body = (after.body.trimEnd() + "\n" + add).trim().take(20_000))
                        }
                        fun items(key: String) = a.optJSONArray(key)?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }.orEmpty()
                        val body = NoteText.edit(after.body, check = items("check"), uncheck = items("uncheck"), remove = items("remove"))
                        if (body != after.body) after = after.copy(body = body)
                        if (after != before) actions += AssistantAction.NoteUpdate(before, after.copy(updatedAt = System.currentTimeMillis()))
                    }
                    "note_delete" -> notes[noteId(a)]?.let { actions += AssistantAction.NoteDelete(it) }
                    "expense", "income" -> if (Finance.enabled(context)) Finance.draftFrom(context, a, text, zone)?.let { actions += AssistantAction.ExpenseCreate(it) }
                }
            }
        }
        val shown = mutableListOf<ShownItem>()
        val showList = json.optJSONArray("show") ?: JSONArray()
        for (i in 0 until minOf(showList.length(), 30)) {
            val o = showList.optJSONObject(i) ?: continue
            when (o.optString("type").lowercase()) {
                "note" -> notes[noteId(o)]?.let { shown += ShownItem(note = it) }
                else -> all[o.optString("id").trim().removePrefix("#").toLongOrNull() ?: -1L]?.let { r ->
                    val at = o.optString("at").takeIf { it.isNotBlank() }?.let { v ->
                        runCatching { ZonedDateTime.parse(v).toInstant().toEpochMilli() }.getOrElse {
                            runCatching { java.time.LocalDateTime.parse(v.take(19)).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
                        }
                    } ?: r.displayAt(System.currentTimeMillis())
                    shown += ShownItem(reminder = r, at = at)
                }
            }
        }
        val choices = json.optJSONArray("choices")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it).trim().take(60) }.filter { it.isNotBlank() && it != "null" }.distinct().take(4)
        }.orEmpty().takeIf { actions.isEmpty() }.orEmpty()
        // more than a sensible amount at once is not done at all (it would flood the phone and cost many tokens)
        if (actions.size > AssistantLimits.MAX_ACTIONS) return@withContext AssistantResult(text,
            if (fa()) "این درخواست خیلی زیاد بود (${actions.size} مورد). در هر درخواست حداکثر ${AssistantLimits.MAX_ACTIONS} مورد را انجام می‌دهم؛ کوچک‌ترش کن."
            else "That was too much (${actions.size} items). I do at most ${AssistantLimits.MAX_ACTIONS} per request; make it smaller.", emptyList(), emptyList(), emptyList())
        AssistantResult(text, reply.ifBlank { if (actions.isEmpty() && shown.isEmpty()) (if (fa()) "متوجه نشدم؛ دوباره بگو." else "Sorry, I didn't get that.") else "" },
            actions, shown.distinctBy { (it.reminder?.id ?: -(it.note?.id ?: 0)) to it.at }, choices)
    }

    suspend fun parse(text: String): Reminder = parseMany(text).first()

    /** Complete objects inside the array [key] of a possibly truncated JSON text. */
    private fun salvageArray(raw: String, key: String): List<JSONObject> {
        val keyAt = raw.indexOf("\"$key\"").takeIf { it >= 0 } ?: return emptyList()
        var i = raw.indexOf('[', keyAt).takeIf { it >= 0 } ?: return emptyList()
        val out = mutableListOf<JSONObject>()
        var depth = 0; var start = -1; var inString = false; var escaped = false
        while (++i < raw.length) {
            val c = raw[i]
            if (inString) {
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> { if (depth == 0) start = i; depth++ }
                '}' -> { depth--; if (depth == 0 && start >= 0) { runCatching { out += JSONObject(raw.substring(start, i + 1)) }; start = -1 } }
                ']' -> if (depth == 0) break
            }
        }
        return out
    }

    private fun parseJson(raw: String): List<JSONObject> {
        val start = raw.indexOfFirst { it == '{' || it == '[' }
        require(start >= 0) { "no JSON" }
        val trimmed = raw.substring(start)
        if (trimmed.startsWith("[")) {
            val array = JSONArray(trimmed.substring(0, trimmed.lastIndexOf(']') + 1))
            return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        }
        val obj = runCatching { JSONObject(trimmed.substring(0, trimmed.lastIndexOf('}') + 1)) }.getOrElse {
            return salvageArray(trimmed, "reminders").ifEmpty { throw it }
        }
        val list = obj.optJSONArray("reminders") ?: return listOf(obj)
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
    }

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).trim().takeIf { it.isNotBlank() && it != "null" }
    private fun JSONObject.int(name: String): Int? = if (isNull(name) || !has(name)) null else optString(name).trim().toDoubleOrNull()?.toInt()

    private fun asksForNotification(text: String): Boolean =
        Regex("اعلان|نوتیف|ناتیف|بی ?صدا|بی‌صدا|بدون (زنگ|صدا)|ساکت|notif|silent|quiet", RegexOption.IGNORE_CASE).containsMatchIn(text)

    private fun toReminder(json: JSONObject, text: String, zone: ZoneId, calendar: CalendarSystem): Reminder {
        val today = java.time.LocalDate.now(zone)
        val said = Occasions.resolve(json.str("occasion"), json.str("date_calendar") ?: json.str("calendar"), json.int("date_month"),
            json.int("date_day"), json.int("date_year"), today)
        val unit0 = runCatching { RepeatUnit.valueOf(json.str("unit")?.uppercase() ?: "NONE") }.getOrDefault(RepeatUnit.NONE)
        val offset = (json.int("offset_days") ?: 0).coerceIn(-Recurrence.MAX_OFFSET, Recurrence.MAX_OFFSET)
        val ruleOffset = if (said != null && (unit0 == RepeatUnit.MONTHS || unit0 == RepeatUnit.YEARS)) offset else 0
        val due = if (said != null) {
            // The model gives the time of day; the app gives the day (in the calendar it was said in).
            val time = json.str("first_at")?.let { runCatching { ZonedDateTime.parse(it).toLocalTime() }.getOrNull() }
                ?: java.time.LocalTime.of(9, 0)
            said.date.plusDays(offset.toLong()).atTime(time).atZone(zone).toInstant().toEpochMilli()
        } else ZonedDateTime.parse(json.getString("first_at")).toInstant().toEpochMilli()
        val unit = runCatching { RepeatUnit.valueOf(json.str("unit")?.uppercase() ?: "NONE") }.getOrDefault(RepeatUnit.NONE)
        var mask = 0
        json.optJSONArray("weekdays")?.let { days -> for (i in 0 until days.length()) days.optInt(i).takeIf { it in 1..7 }?.let { mask = mask or (1 shl (it - 1)) } }
        val title = json.str("title")?.take(200) ?: text.trim().take(200)
        val alert = when (json.str("alert_style")?.uppercase()) {
            "ALARM" -> AlertStyle.ALARM
            // Models sometimes add "NOTIFICATION" unasked; only honour it when the user said so.
            "NOTIFICATION" -> if (asksForNotification(text)) AlertStyle.NOTIFICATION else Prefs.defaultAlert(context)
            else -> Prefs.defaultAlert(context)
        }
        val until = json.str("until")?.let { v ->
            runCatching { java.time.LocalDate.parse(v.take(10)).atTime(23, 59).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        }
        var r = Recurrence.align(Reminder(title = title, note = json.str("note").orEmpty(),
            category = Categories.resolve(context, json.str("category")),
            important = json.optBoolean("important", false),
            firstAt = due, unit = unit, every = (json.int("every") ?: 1).coerceIn(1, 10_000),
            weekdays = mask, monthDay = (json.int("month_day") ?: 0).coerceIn(-1, 31), offsetDays = ruleOffset,
            untilAt = if (unit == RepeatUnit.NONE || unit == RepeatUnit.AFTER_DONE_DAYS) null else until,
            leadMinutes = (json.int("lead_minutes") ?: Prefs.defaultLead(context)).coerceIn(0, 525_600),
            nagMinutes = (json.int("nag_minutes") ?: 0).coerceIn(0, 1440), zone = zone.id,
            calendar = runCatching { CalendarSystem.valueOf(json.str("save_as")?.uppercase() ?: said?.calendar?.name ?: json.str("calendar")?.uppercase() ?: calendar.name) }.getOrDefault(calendar),
            alertStyle = alert))
        // A repeating rule whose first date already passed continues from its next occurrence.
        if (r.repeating && r.nextAt <= System.currentTimeMillis())
            Recurrence.nextAfter(r, System.currentTimeMillis())?.let { r = r.copy(nextAt = it) }
        return r
    }
}
