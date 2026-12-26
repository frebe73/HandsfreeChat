package se.handsfree.hallo

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.Html
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Spelar in tal tills du tystnar och gör om det till text med Whisper, helt på telefonen.
 * Överflyttad från pushtotalk. Publika metoder anropas på huvudtråden.
 */
class Dictation private constructor(private val app: Context) {

    companion object {
        private const val SAMPLE_RATE = 16000
        /** Whisper hanterar högst 30 s per anrop; längre inspelningar delas upp. */
        private const val MAX_CHUNK_SAMPLES = SAMPLE_RATE * 28
        /** Kortare än så här (eller tystare) räknas som ett misstag och ignoreras. */
        private const val MIN_SAMPLES = SAMPLE_RATE / 4
        private const val SILENCE_PEAK = 0.02f
        /** Fraser Whisper ofta "hittar på" vid tystnad/brus (från undertextad träningsdata). */
        private val HALLUCINATIONS = listOf("textning", "undertext", "tack för att du tittade", "tack för att ni tittade")
        private const val VAD_ASSET = "silero_vad.onnx"
        private const val VAD_WINDOW = 512
        private const val NO_SPEECH_TIMEOUT_S = 8
        private const val MAX_RECORD_S = 120
        /** Modellen tar flera hundra MB minne, så den släpps när den inte använts på ett tag. */
        private const val MODEL_IDLE_MS = 10 * 60 * 1000L

        @SuppressLint("StaticFieldLeak") // håller bara applikationskontexten
        private var instance: Dictation? = null

        @JvmStatic
        fun get(context: Context): Dictation =
            instance ?: Dictation(context.applicationContext).also { instance = it }
    }

    interface Listener {
        fun onListening()
        fun onTranscribing()
        /** [text] är null om inget användbart sades. */
        fun onResult(text: String?)
        fun onError(message: String)
    }

    private data class ModelFiles(val encoder: File, val decoder: File, val tokens: File)

    private val main = Handler(Looper.getMainLooper())
    /** Äger [recognizer]: laddning, avkodning och frigöring sker i tur och ordning här. */
    private val decodeExec = Executors.newSingleThreadExecutor()
    private var recognizer: OfflineRecognizer? = null
    private val audioManager = app.getSystemService(AudioManager::class.java)
    private val wakeLock = app.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "handsfreechat:dictation").apply { setReferenceCounted(false) }

    /** Körs när inspelningen är klar och mikrofonen har släppts. */
    var onIdle: (() -> Unit)? = null
    var isRecording = false; private set

    @Volatile private var running = false
    @Volatile private var listener: Listener? = null
    private val releaseModel = Runnable {
        decodeExec.execute { recognizer?.release(); recognizer = null }
    }

    init {
        Voice.prepare(app)
    }

    // ---------- Modell ----------

    private val modelDir get() = File(app.filesDir, "whisper")

    fun hasModel() = findModel(modelDir) != null

    /** Letar (rekursivt) efter encoder-, decoder- och tokens-fil. int8-varianter föredras. */
    private fun findModel(dir: File): ModelFiles? {
        if (!dir.isDirectory) return null
        val all = dir.walkTopDown().filter { it.isFile }.toList()
        fun pick(suffix: String) =
            all.firstOrNull { it.name.endsWith("$suffix.int8.onnx") } ?: all.firstOrNull { it.name.endsWith("$suffix.onnx") }
        return ModelFiles(
            pick("encoder") ?: return null,
            pick("decoder") ?: return null,
            all.firstOrNull { it.name.endsWith("tokens.txt") } ?: return null,
        )
    }

    /** Ersätter modellen med den som ligger uppackad i [source]. Körs i en bakgrundstråd. */
    fun installModel(source: File) {
        val files = findModel(source)
            ?: throw IllegalStateException("Hittade ingen Whisper-modell (encoder/decoder .onnx + tokens.txt)")
        modelDir.deleteRecursively()
        modelDir.mkdirs()
        for (f in listOf(files.encoder, files.decoder, files.tokens)) {
            check(f.renameTo(File(modelDir, f.name))) { "Kunde inte flytta ${f.name}" }
        }
        releaseModel.run()
    }

    private fun loadModel(): OfflineRecognizer {
        recognizer?.let { return it }
        val (encoder, decoder, tokens) = findModel(modelDir) ?: throw IllegalStateException("Ingen modell installerad")
        val config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = encoder.absolutePath,
                    decoder = decoder.absolutePath,
                    language = "sv",
                    task = "transcribe",
                ),
                tokens = tokens.absolutePath,
                numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                modelType = "whisper",
            ),
        )
        return OfflineRecognizer(null, config).also { recognizer = it }
    }

    // ---------- Inspelning ----------

    /** Returnerar false om en inspelning redan pågår. */
    fun start(l: Listener): Boolean {
        if (isRecording) return false
        listener = l
        isRecording = true
        running = true
        wakeLock.acquire(5 * 60 * 1000L)
        main.removeCallbacks(releaseModel)
        // Ladda modellen medan du pratar. Eventuella fel rapporteras vid avkodningen.
        decodeExec.execute { runCatching { loadModel() } }
        Thread { recordLoop(l) }.start()
        return true
    }

    /** Avslutar inspelningen; det som hunnit sägas transkriberas. */
    fun stop() {
        running = false
    }

    /** Avbryter för [l] utan att leverera något. */
    fun cancel(l: Listener) {
        if (listener === l) {
            listener = null
            running = false
        }
    }

    private fun post(l: Listener, block: Listener.() -> Unit) {
        main.post { if (listener === l) l.block() }
    }

    @SuppressLint("MissingPermission") // kontrolleras av HalloActivity
    private fun recordLoop(l: Listener) {
        val bt = BluetoothMic(app, audioManager)
        val sco = bt.start()
        var record: AudioRecord? = null
        var vad: Vad? = null
        val chunks = ArrayList<FloatArray>()
        var speechSeen = false
        var error: String? = null
        try {
            vad = createVad()
            if (sco) Thread.sleep(200) // headsetet kan annars klippa början av ordet
            // Vänta tills "Kom" har tystnat, så att mikrofonen inte spelar in det.
            Thread.sleep(Cues.play(app, Cues.Cue.START, sco) + 100)
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE),
            )
            bt.input?.let { record.setPreferredDevice(it) }
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Mikrofonen är upptagen" }
            post(l) { onListening() }

            val buf = ShortArray(SAMPLE_RATE / 10)
            val window = FloatArray(VAD_WINDOW)
            var wpos = 0
            var total = 0L
            while (running) {
                val n = record.read(buf, 0, buf.size)
                check(n >= 0) { "Läsfel $n" }
                val f = FloatArray(n) { buf[it] / 32768f }
                total += n
                chunks.add(f)
                for (x in f) {
                    window[wpos++] = x
                    if (wpos == VAD_WINDOW) { vad.acceptWaveform(window); wpos = 0 }
                }
                if (vad.isSpeechDetected()) speechSeen = true
                if (!vad.empty()) { speechSeen = true; running = false } // du har tystnat – klart
                val secs = total / SAMPLE_RATE
                if (!speechSeen && secs >= NO_SPEECH_TIMEOUT_S || secs >= MAX_RECORD_S) running = false
            }
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        } finally {
            record?.let { runCatching { it.stop() }; it.release() }
            vad?.release()
        }
        val understood = error == null && speechSeen && listener === l
        val cueMs = Cues.play(app, if (understood) Cues.Cue.STOP else Cues.Cue.CANCEL, sco)
        Thread.sleep(cueMs + 100) // så att ljudet hörs klart i headsetet innan det kopplas om
        bt.stop()

        val samples = FloatArray(chunks.sumOf { it.size })
        var pos = 0
        for (c in chunks) { c.copyInto(samples, pos); pos += c.size }
        main.post {
            isRecording = false
            when {
                listener !== l -> finished()
                error != null -> { l.onError("Mikrofonfel: $error"); finished() }
                !speechSeen || samples.size < MIN_SAMPLES || samples.maxOf { abs(it) } < SILENCE_PEAK -> {
                    l.onResult(null); finished()
                }
                else -> { l.onTranscribing(); transcribe(samples, l) }
            }
            onIdle?.invoke()
        }
    }

    private fun createVad() = Vad(
        app.assets,
        VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = VAD_ASSET,
                threshold = 0.5f,
                minSilenceDuration = 1.2f,
                minSpeechDuration = 0.25f,
                windowSize = VAD_WINDOW,
                maxSpeechDuration = MAX_RECORD_S.toFloat(),
            ),
            sampleRate = SAMPLE_RATE,
            numThreads = 1,
        ),
    )

    // ---------- Transkribering ----------

    private fun transcribe(samples: FloatArray, l: Listener) {
        decodeExec.execute {
            val result = runCatching {
                val rec = loadModel()
                (samples.indices step MAX_CHUNK_SAMPLES).joinToString(" ") { start ->
                    val stream = rec.createStream()
                    try {
                        stream.acceptWaveform(samples.copyOfRange(start, minOf(start + MAX_CHUNK_SAMPLES, samples.size)), SAMPLE_RATE)
                        rec.decode(stream)
                        plainText(rec.getResult(stream).text)
                    } finally {
                        stream.release()
                    }
                }.trim()
            }
            main.post {
                if (listener === l) {
                    result.fold(
                        { text ->
                            val message = text.takeUnless { it.isBlank() || isHallucination(it) }?.let(::formatSentence)
                            if (message == null) Cues.play(app, Cues.Cue.CANCEL) // "Uppfattat" har redan sagts, men inget skickas
                            l.onResult(message)
                        },
                        { l.onError("Fel vid transkribering: ${it.message}") },
                    )
                }
                finished()
            }
        }
    }

    private fun finished() {
        if (isRecording) return // en ny inspelning har hunnit börja
        if (wakeLock.isHeld) wakeLock.release()
        main.removeCallbacks(releaseModel)
        main.postDelayed(releaseModel, MODEL_IDLE_MS)
    }

    /** Whisper är tränad på undertexter och kan skriva HTML-koder, till exempel &amp; i stället för &. */
    private fun plainText(raw: String) = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim()

    /** En rad utan dubbla mellanslag, så att texten säkert kan jämföras med utkastet i Signal. */
    private fun formatSentence(raw: String): String {
        val s = raw.trim().replace(Regex("\\s+"), " ").replaceFirstChar { it.uppercase() }
        return if (s.last() in ".!?…") s else "$s."
    }

    private fun isHallucination(text: String) = text.lowercase().let { t -> HALLUCINATIONS.any { it in t } }
}

/**
 * Kopplar in Bluetooth-headsetets mikrofon (SCO). Blockerar tills ljudlänken är uppe (högst 3 s),
 * så kör i en bakgrundstråd. Utan headset används telefonens mikrofon.
 */
@Suppress("DEPRECATION")
private class BluetoothMic(private val app: Context, private val am: AudioManager) {
    var input: AudioDeviceInfo? = null; private set
    private var active = false

    fun start(): Boolean {
        val sco = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO } ?: return false
        val connected = CountDownLatch(1)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (!isInitialStickyBroadcast &&
                    i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1) == AudioManager.SCO_AUDIO_STATE_CONNECTED
                ) connected.countDown()
            }
        }
        // Skickas bara av systemet, så mottagaren behöver ingen exporteringsflagga.
        app.registerReceiver(receiver, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED))
        try {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            active = true
            if (!am.setCommunicationDevice(sco)) { stop(); return false }
            connected.await(3, TimeUnit.SECONDS)
        } finally {
            app.unregisterReceiver(receiver)
        }
        input = am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        return true
    }

    fun stop() {
        if (!active) return
        active = false
        runCatching {
            am.clearCommunicationDevice()
            am.mode = AudioManager.MODE_NORMAL
        }
    }
}
