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
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

/**
 * 麦克风侧的关键词检测，只在语音唤醒开启期间占用麦克风。
 * 命中「安引」后立刻放掉麦克风，把判断交给前摄复核。
 */
class KeywordWakeEngine(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var spotter: KeywordSpotter? = null
    private var record: AudioRecord? = null
    private var worker: Thread? = null

    @Volatile
    private var running = false

    @Volatile
    private var generation = 0

    fun start(onHit: () -> Unit) {
        if (running) return
        running = true
        val gen = ++generation
        // 模型加载放到工作线程，避免在服务主线程初始化时卡住界面
        worker = Thread({
            val created = runCatching { KeywordSpotter(context.assets, config()) }.getOrElse {
                Log.w(TAG, "关键词模型加载失败 " + it.message)
                if (generation == gen) running = false
                return@Thread
            }
            if (!running || generation != gen) {
                created.release()
                return@Thread
            }
            spotter = created
            try {
                loop(created, onHit)
            } finally {
                runCatching { created.release() }
                if (spotter === created) spotter = null
                if (generation == gen) running = false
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
            }
        } catch (error: Exception) {
            Log.w(TAG, "关键词检测中断 " + error.message)
        } finally {
            runCatching { stream.release() }
            releaseRecord()
        }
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
    }
}
