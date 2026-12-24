package live.tufan.app.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Audio boost: makes quiet movies louder and dialogue clearer.
 *
 * - Everything gets about twice as loud (+6 dB).
 * - On 5.1 sound the centre channel, where the speech is, gets another lift, so dialogue doesn't drown
 *   when a stereo TV mixes 5.1 down.
 * - A limiter keeps loud scenes from crackling: when a peak would clip, the level dips smoothly instead.
 * - Switching it on or off fades over a moment, so there's no click.
 * When it's off the sound passes through untouched.
 */
@OptIn(UnstableApi::class)
class BoostProcessor : BaseAudioProcessor() {
    @Volatile var enabled = false

    private var channels = 2
    private var gain = 1f          // current overall gain (fades toward the target)
    private var centre = 1f        // current extra lift for the centre channel
    private var limit = 1f         // limiter's current reduction (1 = none)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        channels = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining)
        val targetGain = if (enabled) 2.0f else 1f
        val targetCentre = if (enabled && channels >= 6) 1.4f else 1f
        // untouched when off and done fading
        if (!enabled && gain <= 1.0005f && centre <= 1.0005f) {
            gain = 1f; centre = 1f; limit = 1f
            out.put(inputBuffer); out.flip(); return
        }
        val inS = inputBuffer.order(ByteOrder.nativeOrder())
        val ceiling = 0.89f * 32767f
        val frame = FloatArray(channels)
        while (inS.remaining() >= channels * 2) {
            // fade toward the target over ~50 ms
            gain += (targetGain - gain) * 0.0005f
            centre += (targetCentre - centre) * 0.0005f
            var peak = 0f
            for (c in 0 until channels) {
                var v = inS.short.toFloat() * gain
                if (c == 2 && channels >= 6) v *= centre
                frame[c] = v
                val a = if (v < 0) -v else v
                if (a > peak) peak = a
            }
            // limiter: dip at once when a peak would clip, recover slowly (~0.5 s)
            val need = if (peak * limit > ceiling) ceiling / peak else 1f
            limit = if (need < limit) need else limit + (1f - limit) * 0.00004f
            for (c in 0 until channels) {
                val s = (frame[c] * limit).coerceIn(-32768f, 32767f)
                out.putShort(s.toInt().toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    override fun onFlush() { limit = 1f }
    override fun onReset() { gain = 1f; centre = 1f; limit = 1f }
}
