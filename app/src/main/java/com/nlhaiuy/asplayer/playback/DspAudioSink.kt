package com.nlhaiuy.asplayer.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.nlhaiuy.asplayer.core.PcmDsp
import com.nlhaiuy.asplayer.core.SampleType
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 在音频进入 [AudioSink] 之前做声道与增益处理。
 * Media3 的浮点高解析度路径会跳过自定义 AudioProcessor，所以放在外层才能对所有格式生效。
 */
@OptIn(UnstableApi::class)
class DspAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private var type: SampleType? = null
    private var channels = 0

    /** 尚未被下游完全接收的输入缓冲；重试时必须传回同一个对象。 */
    private var pending: ByteBuffer? = null
    private var processed: ByteBuffer? = null
    private var scratch: ByteBuffer = ByteBuffer.allocateDirect(0)

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        val format = audioSinkConfig.format
        type = if (format.sampleMimeType != MimeTypes.AUDIO_RAW) null else when (format.pcmEncoding) {
            C.ENCODING_PCM_16BIT -> SampleType.PCM16
            C.ENCODING_PCM_24BIT -> SampleType.PCM24
            C.ENCODING_PCM_32BIT -> SampleType.PCM32
            C.ENCODING_PCM_FLOAT -> SampleType.FLOAT
            else -> null
        }
        channels = format.channelCount
        super.configure(audioSinkConfig)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (pending !== buffer) {
            pending = buffer
            processed = process(buffer)
        }
        val output = processed
        val done = super.handleBuffer(output ?: buffer, presentationTimeUs, encodedAccessUnitCount)
        if (done) {
            if (output != null) buffer.position(buffer.limit())
            clear()
        }
        return done
    }

    /** 不需要处理时返回 null，原始数据一字节不改地送出。 */
    private fun process(input: ByteBuffer): ByteBuffer? {
        val sample = type ?: return null
        val settings = PlaybackBus.dsp.value
        if (settings.bypass || channels <= 0) return null
        val size = input.remaining()
        if (scratch.capacity() < size) scratch = ByteBuffer.allocateDirect(size)
        scratch.clear()
        scratch.order(ByteOrder.nativeOrder())
        PcmDsp.process(input, scratch, sample, channels, settings)
        scratch.flip()
        return scratch
    }

    private fun clear() {
        pending = null
        processed = null
    }

    override fun flush() {
        clear()
        super.flush()
    }

    override fun reset() {
        clear()
        super.reset()
    }
}
