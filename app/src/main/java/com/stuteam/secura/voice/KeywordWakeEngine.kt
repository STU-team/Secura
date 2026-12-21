package com.stuteam.secura.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlin.math.abs

/**
 * 麦克风侧的关键词检测，只在语音唤醒开启期间占用麦克风。
 * 命中「安引」后立刻放掉麦克风，把判断交给前摄复核。
 */
class KeywordWakeEngine(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var spotter: KeywordSpotter? = null
    private var recognizer: OfflineRecognizer? = null
    private var record: AudioRecord? = null
    private var worker: Thread? = null
    private var asrAttempted = false

    @Volatile
    private var running = false

    @Volatile
    private var generation = 0

    fun start(onHit: () -> Unit) {
        if (running) return
        running = true
        val gen = ++generation
        // 模型只加载一次，复核失败或再次唤起时复用，避免每次重听都重新加载 200MB 多方言模型
        worker = Thread({
            try {
                if (spotter == null) {
                    spotter = runCatching { KeywordSpotter(context.assets, config()) }.getOrElse {
                        Log.w(TAG, "关键词模型加载失败 " + it.message)
                        if (generation == gen) running = false
                        return@Thread
                    }
                }
                if (!running || generation != gen) return@Thread
                Log.d(TAG, "开始听关键词")
                if (!asrAttempted) {
                    asrAttempted = true
                    // 多方言模型体积大，放后台线程加载，不挡住关键词检测先开始听
                    Thread({
                        val loaded = loadAsr()
                        if (generation != gen) {
                            runCatching { loaded?.release() }
                            return@Thread
                        }
                        recognizer = loaded
                    }, "secura-asr").apply { isDaemon = true }.start()
                }
                loop(spotter!!, onHit)
            } catch (error: Exception) {
                Log.w(TAG, "关键词检测中断 " + error.message)
            } finally {
                releaseRecord()
                if (gen == generation) {
                    running = false
                } else {
                    runCatching { spotter?.release() }
                    spotter = null
                    runCatching { recognizer?.release() }
                    recognizer = null
                    asrAttempted = false
                }
            }
        }, "secura-kws").also {
            it.isDaemon = true
            it.start()
        }
    }

    fun stop() {
        generation++
        running = false
        releaseRecord()
    }

    private fun config(): KeywordSpotterConfig = KeywordSpotterConfig(
        FeatureConfig(SAMPLE_RATE, FEATURE_DIM, 0f),
        modelConfig(),
        MAX_ACTIVE_PATHS,
        KEYWORDS_ASSET,
        KEYWORD_SCORE,
        KEYWORD_THRESHOLD,
        TRAILING_BLANKS
    )

    private fun modelConfig(): OnlineModelConfig {
        val config = OnlineModelConfig()
        config.transducer = OnlineTransducerModelConfig(
            ENCODER,
            DECODER,
            JOINER
        )
        config.tokens = TOKENS
        config.numThreads = THREADS
        // 关键词写成拼音音节，建模单位要与之一致
        config.modelingUnit = "ppinyin"
        return config
    }

    private fun loadAsr(): OfflineRecognizer? = runCatching {
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(SAMPLE_RATE, FEATURE_DIM, 0f),
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = ASR_MODEL,
                    language = ASR_LANGUAGE,
                    useInverseTextNormalization = true
                ),
                tokens = ASR_TOKENS,
                numThreads = THREADS,
                debug = false,
                provider = "cpu"
            ),
            decodingMethod = "greedy_search"
        )
        OfflineRecognizer(context.assets, config)
    }.onFailure {
        Log.w(TAG, "多方言识别模型加载失败 " + it.message)
    }.getOrNull()

    private fun loop(spotter: KeywordSpotter, onHit: () -> Unit) {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBuffer, CHUNK * 2 * 4)
        val recorder = runCatching {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .build()
        }.getOrElse {
            Log.w(TAG, "麦克风打开失败 " + it.message)
            return
        }

        record = recorder
        runCatching { recorder.startRecording() }.onFailure {
            Log.w(TAG, "麦克风启动失败 " + it.message)
            recorder.release()
            record = null
            return
        }

        val stream = spotter.createStream(EMPTY)
        val buffer = ShortArray(CHUNK)
        val segment = FloatArray(MAX_SEGMENT_SAMPLES)
        var segmentCount = 0
        var speaking = false
        var silenceChunks = 0
        try {
            while (running) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) continue
                val samples = FloatArray(read) { buffer[it] / 32768f }
                stream.acceptWaveform(samples, SAMPLE_RATE)
                while (spotter.isReady(stream)) spotter.decode(stream)
                val result = spotter.getResult(stream)
                if (result.keyword.isNotEmpty()) {
                    Log.d(TAG, "听到关键词 " + result.keyword)
                    // 命中后先停麦克风，前摄复核期间不再录音
                    running = false
                    main.post { onHit() }
                    break
                }

                // 关键词模型只认普通话；同一路音频做能量切句后交给多语种模型兜底粤语等方言
                val asr = recognizer ?: continue
                val level = samples.fold(0f) { acc, v -> acc + abs(v) } / samples.size
                if (!speaking) {
                    if (level >= SPEECH_LEVEL) {
                        speaking = true
                        silenceChunks = 0
                        segmentCount = minOf(read, segment.size)
                        samples.copyInto(segment, 0, 0, segmentCount)
                    }
                    continue
                }
                val copyCount = minOf(read, segment.size - segmentCount)
                if (copyCount > 0) {
                    samples.copyInto(segment, segmentCount, 0, copyCount)
                    segmentCount += copyCount
                }
                if (level >= SPEECH_LEVEL) silenceChunks = 0 else silenceChunks++
                val enoughSpeech = segmentCount >= MIN_SEGMENT_SAMPLES
                val finished = (silenceChunks >= SILENCE_CHUNKS && enoughSpeech) || segmentCount >= segment.size
                if (!finished) continue
                val hit = recognize(asr, segment, segmentCount)
                speaking = false
                segmentCount = 0
                silenceChunks = 0
                if (hit) {
                    running = false
                    main.post { onHit() }
                    break
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "关键词检测中断 " + error.message)
        } finally {
            runCatching { stream.release() }
        }
    }

    private fun recognize(recognizer: OfflineRecognizer, data: FloatArray, count: Int): Boolean {
        val samples = data.copyOf(count)
        return runCatching {
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                val text = result.text.trim()
                if (text.isNotEmpty()) Log.d(TAG, "多方言识别 " + text + " [" + result.lang + "]")
                matchesWake(text)
            } finally {
                stream.release()
            }
        }.onFailure {
            Log.w(TAG, "多方言识别失败 " + it.message)
        }.getOrDefault(false)
    }

    private fun matchesWake(text: String): Boolean {
        val compact = text.filter { it.isLetterOrDigit() }
        return WAKE_PATTERN.containsMatchIn(compact)
    }

    private fun releaseRecord() {
        val recorder = record ?: return
        record = null
        runCatching { if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop() }
        runCatching { recorder.release() }
    }

    private companion object {
        const val TAG = "SecuraWake"
        const val SAMPLE_RATE = 16000
        const val FEATURE_DIM = 80
        const val CHUNK = 1600
        const val THREADS = 2
        const val MAX_ACTIVE_PATHS = 4
        const val KEYWORD_SCORE = 2.0f
        const val KEYWORD_THRESHOLD = 0.55f
        const val TRAILING_BLANKS = 1
        const val EMPTY = ""
        const val ENCODER = "kws/encoder.int8.onnx"
        const val DECODER = "kws/decoder.onnx"
        const val JOINER = "kws/joiner.int8.onnx"
        const val TOKENS = "kws/tokens.txt"
        const val KEYWORDS_ASSET = "kws/keywords.txt"
        const val ASR_MODEL = "asr/model.int8.onnx"
        const val ASR_TOKENS = "asr/tokens.txt"
        const val ASR_LANGUAGE = "auto"
        const val SPEECH_LEVEL = 0.015f
        const val SILENCE_CHUNKS = 7
        const val MIN_SEGMENT_SAMPLES = SAMPLE_RATE * 4 / 10
        const val MAX_SEGMENT_SAMPLES = SAMPLE_RATE * 3

        // 方言口音下只要求「小安」重复两次或「安引」近音，避免单字误触发
        val WAKE_PATTERN = Regex("(小|晓|筱|肖|曉)安.{0,2}(小|晓|筱|肖|曉)安|安[引隐隱影]")
    }
}
