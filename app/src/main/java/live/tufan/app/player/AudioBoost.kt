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
    /** Audio boost: louder overall, extra lift for speech on 5.1. */
    @Volatile var enabled = false
    /** Night mode: loud moments are turned down and quiet ones up, so explosions don't wake the house. */
    @Volatile var night = false

    private var channels = 2
    private var gain = 1f          // current overall gain (fades toward the target)
    private var centre = 1f        // current extra lift for the centre channel
    private var limit = 1f         // limiter's current reduction (1 = none)
    private var env = 0f           // night mode: how loud it is right now
    private var nightMix = 0f      // night mode fades in and out too

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        channels = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining)
        val on = enabled; val nightOn = night
        val targetGain = if (on) 2.0f else 1f
        val targetCentre = if ((on || nightOn) && channels >= 6) 1.4f else 1f
        val targetNight = if (nightOn) 1f else 0f
        // untouched when everything is off and done fading
        if (!on && !nightOn && gain <= 1.0005f && centre <= 1.0005f && nightMix <= 0.0005f) {
            gain = 1f; centre = 1f; limit = 1f; nightMix = 0f
            out.put(inputBuffer); out.flip(); return
        }
        val inS = inputBuffer.order(ByteOrder.nativeOrder())
        val ceiling = 0.89f * 32767f
        val threshold = 0.12f * 32767f   // night mode starts turning down above about -18 dB
        val frame = FloatArray(channels)
        while (inS.remaining() >= channels * 2) {
            gain += (targetGain - gain) * 0.0005f
            centre += (targetCentre - centre) * 0.0005f
            nightMix += (targetNight - nightMix) * 0.0005f
            var peak = 0f
            for (c in 0 until channels) {
                var v = inS.short.toFloat()
                if (c == 2 && channels >= 6) v *= centre
                frame[c] = v
                val a = if (v < 0) -v else v
                if (a > peak) peak = a
            }
            // night mode: follow the loudness (fast up, slow down) and squeeze everything above the threshold 3:1
            var g = gain
            if (nightMix > 0.001f) {
                env = if (peak > env) env + (peak - env) * 0.01f else env + (peak - env) * 0.0002f
                val squeeze = if (env > threshold) Math.pow((threshold / env).toDouble(), 2.0 / 3.0).toFloat() else 1f
                // quiet parts come up a little too, so speech stays clear at a low volume
                val night = squeeze * 1.6f
                g *= 1f + (night - 1f) * nightMix
            }
            var loud = 0f
            for (c in 0 until channels) { frame[c] *= g; val a = if (frame[c] < 0) -frame[c] else frame[c]; if (a > loud) loud = a }
            // limiter: dip at once when a peak would clip, recover slowly (~0.5 s)
            val need = if (loud * limit > ceiling) ceiling / loud else 1f
            limit = if (need < limit) need else limit + (1f - limit) * 0.00004f
            for (c in 0 until channels) {
                val sOut = (frame[c] * limit).coerceIn(-32768f, 32767f)
                out.putShort(sOut.toInt().toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    override fun onFlush() { limit = 1f }
    override fun onReset() { gain = 1f; centre = 1f; limit = 1f; env = 0f; nightMix = 0f }
}
