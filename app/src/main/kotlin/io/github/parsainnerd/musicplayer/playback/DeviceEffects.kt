package io.github.parsainnerd.musicplayer.playback

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class EffectKind { BASS, VIRTUALIZER, LOUDNESS }

/** Which effects this phone has, and which of them have an adjustable intensity. */
data class EffectSupport(
    val available: Set<EffectKind> = emptySet(),
    val adjustable: Set<EffectKind> = emptySet(),
)

/**
 * Android's bass boost, virtualizer and loudness enhancer on the player's audio session.
 * An effect exists only while switched on. Main thread only.
 */
internal class DeviceEffects {
    companion object {
        /** Filled in by the service; the screen shows only what is listed. */
        val support = MutableStateFlow(EffectSupport())
    }

    private var session = 0
    private val active = mutableMapOf<EffectKind, AudioEffect>()

    /** Tries every effect once, to learn what the phone really supports. */
    fun probe(sessionId: Int) {
        val available = mutableSetOf<EffectKind>()
        val adjustable = mutableSetOf<EffectKind>()
        EffectKind.entries.forEach { kind ->
            val effect = create(kind, sessionId) ?: return@forEach
            try {
                available += kind
                val strength = when (effect) {
                    is BassBoost -> effect.strengthSupported
                    is Virtualizer -> effect.strengthSupported
                    else -> true
                }
                if (strength) adjustable += kind
            } catch (error: RuntimeException) {
                Log.w("Music", "Could not read effect $kind", error)
            } finally {
                effect.release()
            }
        }
        support.value = EffectSupport(available, adjustable)
    }

    fun apply(sessionId: Int, enabled: Boolean, values: SoundValues) {
        if (sessionId != session) {
            release()
            session = sessionId
        }
        set(EffectKind.BASS, enabled && values.bass.on, values.bass.strength)
        set(EffectKind.VIRTUALIZER, enabled && values.virtualizer.on, values.virtualizer.strength)
        set(EffectKind.LOUDNESS, enabled && values.loudness.on, values.loudness.strength)
    }

    private fun set(kind: EffectKind, on: Boolean, strength: Int) {
        if (!on || kind !in support.value.available) {
            active.remove(kind)?.release()
            return
        }
        val effect = active[kind] ?: create(kind, session)?.also { active[kind] = it }
        try {
            when (effect) {
                is BassBoost -> if (effect.strengthSupported) effect.setStrength((strength * 10).toShort())
                is Virtualizer -> if (effect.strengthSupported) effect.setStrength((strength * 10).toShort())
                // Up to 10 dB, in millibels.
                is LoudnessEnhancer -> effect.setTargetGain(strength * 10)
                else -> null
            }
            effect?.setEnabled(true)
        } catch (error: RuntimeException) {
            // Another audio app may hold the effect; drop it and show it as missing.
            Log.w("Music", "Could not set effect $kind", error)
            active.remove(kind)?.release()
            support.update { it.copy(available = it.available - kind) }
        }
    }

    private fun create(kind: EffectKind, sessionId: Int): AudioEffect? = try {
        when (kind) {
            EffectKind.BASS -> BassBoost(0, sessionId)
            EffectKind.VIRTUALIZER -> Virtualizer(0, sessionId)
            EffectKind.LOUDNESS -> LoudnessEnhancer(sessionId)
        }
    } catch (error: RuntimeException) {
        Log.w("Music", "Effect $kind is not supported", error)
        null
    }

    fun release() {
        active.values.forEach { it.release() }
        active.clear()
    }
}
