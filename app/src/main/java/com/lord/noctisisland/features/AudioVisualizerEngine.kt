package com.lord.noctisisland.features

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.core.content.ContextCompat
import com.lord.noctisisland.core.IslandHub
import com.lord.noctisisland.core.IslandPrefs
import kotlin.math.hypot
import kotlin.math.log10

/**
 * Captura opcional de espectro FFT em 5 bandas (graves -> agudos) usando Visualizer.
 * Caso o usuário não conceda RECORD_AUDIO, desative a opção, ou o HyperOS devolva zeros,
 * desliga o sensor e entrega sinal inativo para o AudioBarsView rodar a onda orgânica 120 Hz.
 */
class AudioVisualizerEngine(private val context: Context) {
    private var visualizer: Visualizer? = null
    private var isRunning = false
    private val smoothed = FloatArray(5)
    private var zeroFrameStreak = 0
    private var runningPeak = 18f

    fun start() {
        if (isRunning) return
        if (!IslandPrefs.useRealVisualizer) {
            IslandHub.updateVisualizer(FloatArray(5), false)
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            IslandHub.updateVisualizer(FloatArray(5), false)
            return
        }

        try {
            val v = Visualizer(0).apply {
                val range = Visualizer.getCaptureSizeRange()
                captureSize = range[0].coerceAtLeast(128).coerceAtMost(range[1])
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            vis: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int
                        ) {
                        }

                        override fun onFftDataCapture(
                            vis: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (fft == null || fft.size < 16) return
                            processFft(fft)
                        }
                    },
                    (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(10000),
                    false,
                    true
                )
                enabled = true
            }
            visualizer = v
            isRunning = true
            zeroFrameStreak = 0
        } catch (_: Exception) {
            stop()
            IslandHub.updateVisualizer(FloatArray(5), false)
        }
    }

    private fun processFft(fft: ByteArray) {
        val bins = fft.size / 2
        // 5 bandas logarítmicas cobrindo graves, médio-graves, médios, médio-agudos e agudos
        val ranges = arrayOf(
            1 to (bins * 0.08).toInt().coerceAtLeast(2),
            (bins * 0.08).toInt().coerceAtLeast(2) to (bins * 0.18).toInt().coerceAtLeast(4),
            (bins * 0.18).toInt().coerceAtLeast(4) to (bins * 0.34).toInt().coerceAtLeast(7),
            (bins * 0.34).toInt().coerceAtLeast(7) to (bins * 0.58).toInt().coerceAtLeast(11),
            (bins * 0.58).toInt().coerceAtLeast(11) to (bins - 1).coerceAtLeast(12)
        )

        val rawBands = FloatArray(5)
        var maxInFrame = 0f
        for (b in 0 until 5) {
            val start = ranges[b].first.coerceIn(1, bins - 1)
            val end = ranges[b].second.coerceIn(start + 1, bins)
            var sum = 0f
            var count = 0
            for (i in start until end) {
                val r = fft[i * 2].toFloat()
                val im = fft[i * 2 + 1].toFloat()
                sum += hypot(r, im)
                count++
            }
            val mag = if (count > 0) sum / count else 0f
            // Noise gate + curva logarítmica para resposta musical equilibrada
            val gated = if (mag < 2.2f) 0f else (log10(1f + mag) * 14f)
            rawBands[b] = gated
            if (gated > maxInFrame) maxInFrame = gated
        }

        if (maxInFrame < 0.5f) {
            zeroFrameStreak++
            if (zeroFrameStreak > 12) {
                IslandHub.updateVisualizer(FloatArray(5), false)
                return
            }
        } else {
            zeroFrameStreak = 0
        }

        // AGC suave (acompanha volume alto e baixo sem estourar)
        runningPeak = if (maxInFrame > runningPeak) {
            runningPeak * 0.7f + maxInFrame * 0.3f
        } else {
            (runningPeak * 0.985f).coerceAtLeast(12f)
        }

        for (i in 0 until 5) {
            val norm = (rawBands[i] / runningPeak).coerceIn(0.08f, 1.0f)
            val factor = if (norm > smoothed[i]) 0.55f else 0.22f
            smoothed[i] = smoothed[i] + (norm - smoothed[i]) * factor
        }
        IslandHub.updateVisualizer(smoothed, true)
    }

    fun stop() {
        isRunning = false
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Exception) {
        }
        visualizer = null
        zeroFrameStreak = 0
        IslandHub.updateVisualizer(FloatArray(5), false)
    }
}
