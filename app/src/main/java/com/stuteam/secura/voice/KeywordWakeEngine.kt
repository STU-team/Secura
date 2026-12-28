package com.stuteam.secura.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import kotlin.math.abs
import java.util.Locale

/**
 * 麦克风侧唤醒词检测：用 SenseVoice 多方言模型做能量切句与边说边识别，
 * 命中「小安小安」或「安引」近音后回调 onHit。
 */
class KeywordWakeEngine(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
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
        worker = Thread({
            try {
                // 模型只加载一次，复核失败或再次唤起时复用，避免每次重听都重新加载 200MB 多方言模型
                if (!asrAttempted) {
                    asrAttempted = true
                    Thread({
                        val loaded = loadAsr()
                        if (generation != gen) {
                            runCatching { loaded?.release() }
                            return@Thread
                        }
                        recognizer = loaded
                    }, "secura-asr").apply { isDaemon = true }.start()
                }
                if (!running || generation != gen) return@Thread
                WakeTrace.log(context, "开始听关键词")
                loop(onHit)
            } catch (error: Exception) {
                Log.w(TAG, "关键词检测中断 " + error.message)
            } finally {
                releaseRecord()
                if (gen == generation) {
                    running = false
                } else {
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

    private fun loop(onHit: () -> Unit) {
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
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

        val buffer = ShortArray(CHUNK)
        val segment = FloatArray(MAX_SEGMENT_SAMPLES)
        var segmentCount = 0
        var speaking = false
        var silenceChunks = 0
        var lastPartialCount = 0
        var peak = 0f
        var lastLevelTrace = 0L
        try {
            while (running) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) continue
                val samples = FloatArray(read) { buffer[it] / 32768f }
                val level = samples.fold(0f) { acc, v -> acc + abs(v) } / samples.size
                if (level > peak) peak = level
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastLevelTrace >= 1000L) {
                    WakeTrace.log(context, "mic peak=" + String.format(Locale.US, "%.4f", peak) + " asr=" + (recognizer != null))
                    peak = 0f
                    lastLevelTrace = nowMs
                }
                val asr = recognizer ?: continue
                if (!speaking) {
                    if (level >= SPEECH_LEVEL) {
                        speaking = true
                        silenceChunks = 0
                        lastPartialCount = 0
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

                // 说话过程中每 0.45 秒尝试一次，不必等整句停顿结束才判断
                if (segmentCount >= PARTIAL_MIN_SAMPLES && segmentCount - lastPartialCount >= PARTIAL_STEP_SAMPLES) {
                    lastPartialCount = segmentCount
                    if (recognize(asr, segment, segmentCount, verbose = false)) {
                        hit(onHit)
                        break
                    }
                }

                val enoughSpeech = segmentCount >= MIN_SEGMENT_SAMPLES
                val finished = (silenceChunks >= SILENCE_CHUNKS && enoughSpeech) || segmentCount >= segment.size
                if (!finished) continue
                val matched = recognize(asr, segment, segmentCount, verbose = true)
                speaking = false
                segmentCount = 0
                silenceChunks = 0
                lastPartialCount = 0
                if (matched) {
                    hit(onHit)
                    break
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "关键词检测中断 " + error.message)
        }
    }

    private fun hit(onHit: () -> Unit) {
        WakeTrace.log(context, "多方言命中唤醒词")
        running = false
        main.post { onHit() }
    }

    private fun recognize(recognizer: OfflineRecognizer, data: FloatArray, count: Int, verbose: Boolean): Boolean {
        val samples = data.copyOf(count)
        return runCatching {
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                val text = result.text.trim()
                if (verbose && text.isNotEmpty()) WakeTrace.log(context, "多方言识别 " + text + " [" + result.lang + "]")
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
        const val ASR_MODEL = "asr/model.int8.onnx"
        const val ASR_TOKENS = "asr/tokens.txt"
        // 当前阶段仅普通话：语言提示固定 zh，不启用 yue 等方言；SenseVoice 模型本身仍为多语种
        const val ASR_LANGUAGE = "zh"
        const val SPEECH_LEVEL = 0.012f
        const val SILENCE_CHUNKS = 4
        const val MIN_SEGMENT_SAMPLES = SAMPLE_RATE * 35 / 100
        const val PARTIAL_MIN_SAMPLES = SAMPLE_RATE * 45 / 100
        const val PARTIAL_STEP_SAMPLES = SAMPLE_RATE * 45 / 100
        const val MAX_SEGMENT_SAMPLES = SAMPLE_RATE * 3

        // 方言口音下只要求「小安」重复两次或「安引」近音，避免单字误触发
        val WAKE_PATTERN = Regex("(小|晓|筱|肖|曉)安.{0,2}(小|晓|筱|肖|曉)安|安[引隐隱影]")
    }
}