package io.github.parsainnerd.musicplayer.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Puts [EqDsp] into ExoPlayer's audio path, ahead of speed and pitch. It stays in the path
 * while flat, so a change is heard without restarting the track.
 */
@OptIn(UnstableApi::class)
internal class EqProcessor : BaseAudioProcessor() {
    /** Set from the main thread, read by the playback thread. */
    @Volatile
    var gains: List<Int> = FLAT_BANDS

    @Volatile
    var clearVoice = false

    private var dsp: EqDsp? = null
    private var format = 0 to 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        val dsp = dsp
        if (size == 0 || dsp == null) return
        val output = replaceOutputBuffer(size)
        dsp.process(inputBuffer, output, gains, clearVoice)
        output.flip()
    }

    // Also called between gapless tracks, so the filters carry on unless the format
    // changes. What is left in them after a seek dies away within milliseconds.
    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        if (!isActive) {
            dsp = null
            return
        }
        val next = inputAudioFormat.sampleRate to inputAudioFormat.channelCount
        if (dsp == null || next != format) {
            format = next
            dsp = EqDsp(next.first, next.second, gains, clearVoice)
        }
    }

    override fun onReset() {
        dsp = null
    }
}
