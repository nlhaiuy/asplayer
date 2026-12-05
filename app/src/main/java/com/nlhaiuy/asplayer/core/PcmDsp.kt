package com.nlhaiuy.asplayer.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.tanh

/** 听音辅助处理。balance：-1 只剩左声道，1 只剩右声道。 */
data class DspSettings(
    val swap: Boolean = false,
    val mono: Boolean = false,
    val balance: Float = 0f,
    val boostDb: Float = 0f,
) {
    /** 默认值时完全不改动数据。 */
    val bypass: Boolean get() = !swap && !mono && balance == 0f && boostDb == 0f
}

enum class SampleType(val bytes: Int) { PCM16(2), PCM24(3), PCM32(4), FLOAT(4) }

/** 对交错排列的小端 PCM 做处理；互换、单声道、平衡只作用于双声道。 */
object PcmDsp {
    private const val KNEE = 0.89f

    /** 超过拐点的部分平滑压缩，增益放大时不产生硬削波。 */
    fun limit(x: Float): Float {
        val a = abs(x)
        return if (a <= KNEE) x else sign(x) * (KNEE + (1 - KNEE) * tanh((a - KNEE) / (1 - KNEE)))
    }

    /** 从 input 的当前位置读到末尾，按相同格式写入 output；不移动 input 的位置。 */
    fun process(input: ByteBuffer, output: ByteBuffer, type: SampleType, channels: Int, s: DspSettings) {
        val src = input.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        output.order(ByteOrder.LITTLE_ENDIAN)
        val frame = FloatArray(channels)
        val frameBytes = type.bytes * channels
        val gain = 10f.pow(s.boostDb / 20f)
        val left = if (s.balance > 0) 1 - s.balance else 1f
        val right = if (s.balance < 0) 1 + s.balance else 1f
        while (src.remaining() >= frameBytes) {
            for (c in 0 until channels) frame[c] = read(src, type)
            if (channels == 2) {
                var l = frame[0]
                var r = frame[1]
                if (s.swap) {
                    val t = l
                    l = r
                    r = t
                }
                if (s.mono) {
                    l = (l + r) / 2
                    r = l
                }
                frame[0] = l * left
                frame[1] = r * right
            }
            for (c in 0 until channels) {
                write(output, type, if (gain > 1f) limit(frame[c] * gain) else frame[c] * gain)
            }
        }
        while (src.hasRemaining()) output.put(src.get())
    }

    private fun read(b: ByteBuffer, type: SampleType): Float = when (type) {
        SampleType.PCM16 -> b.short / 32768f
        SampleType.PCM24 -> {
            val v = (b.get().toInt() and 0xFF) or ((b.get().toInt() and 0xFF) shl 8) or (b.get().toInt() shl 16)
            v / 8388608f
        }
        SampleType.PCM32 -> (b.int / 2147483648.0).toFloat()
        SampleType.FLOAT -> b.float
    }

    private fun write(b: ByteBuffer, type: SampleType, x: Float) {
        when (type) {
            SampleType.PCM16 -> b.putShort((x * 32768f).toInt().coerceIn(-32768, 32767).toShort())
            SampleType.PCM24 -> {
                val v = (x * 8388608f).toInt().coerceIn(-8388608, 8388607)
                b.put(v.toByte())
                b.put((v shr 8).toByte())
                b.put((v shr 16).toByte())
            }
            SampleType.PCM32 -> b.putInt((x * 2147483648.0).toLong().coerceIn(-2147483648L, 2147483647L).toInt())
            SampleType.FLOAT -> b.putFloat(x.coerceIn(-1f, 1f))
        }
    }
}
