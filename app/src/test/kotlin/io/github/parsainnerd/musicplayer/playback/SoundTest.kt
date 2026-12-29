package io.github.parsainnerd.musicplayer.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundTest {
    @Test
    fun builtInPresetValues() {
        val expected = listOf(
            listOf(0, 0, 0, 0, 0), listOf(6, 4, 2, 0, 0), listOf(9, 6, 3, 0, -1), listOf(0, 0, 1, 4, 6),
            listOf(-2, -1, 3, 4, 2), listOf(5, 3, -1, 3, 5), listOf(-1, 2, 4, 3, -1), listOf(4, 2, 1, 2, 4),
            listOf(3, 2, 0, 2, 3), listOf(7, 4, 1, 3, 5), listOf(7, 3, 0, 3, 6), listOf(8, 5, 1, 2, 3),
            listOf(3, 2, 2, 3, 2), listOf(6, 3, -2, 3, 6),
        )
        assertEquals(expected, BuiltInPreset.entries.filter { it != BuiltInPreset.CUSTOM }.map { it.gains })
    }

    @Test
    fun movingABandBecomesCustomAndCustomBringsItBack() {
        val rock = SoundState().withBuiltIn(BuiltInPreset.ROCK)
        assertEquals("ROCK", rock.selection)
        val moved = rock.withBand(0, 20)
        assertEquals("CUSTOM", moved.selection)
        assertEquals(listOf(12, 3, -1, 3, 5), moved.values.bands)
        val back = moved.withBuiltIn(BuiltInPreset.POP).withBuiltIn(BuiltInPreset.CUSTOM)
        assertEquals(moved.values.bands, back.values.bands)
    }

    @Test
    fun anUnchangedValueKeepsThePreset() {
        val flat = SoundState()
        assertEquals("FLAT", flat.withBand(2, 0).selection)
    }

    @Test
    fun resetFlattensAndKeepsIntensities() {
        val loud = SoundValues(
            bands = listOf(1, 2, 3, 4, 5),
            bass = EffectSetting(true, 80),
            virtualizer = EffectSetting(true, 30),
            loudness = EffectSetting(true, 10),
            speedPercent = 150,
            pitchSemitones = -3,
        )
        val reset = SoundState(enabled = false).edited(loud).reset()
        assertEquals(
            SoundValues(
                bass = EffectSetting(false, 80),
                virtualizer = EffectSetting(false, 30),
                loudness = EffectSetting(false, 10),
            ),
            reset.values,
        )
        assertEquals("FLAT", reset.selection)
        assertEquals(false, reset.enabled)
    }

    @Test
    fun twinsIgnoreTheIntensityOfAnEffectThatIsOff() {
        val saved = listOf(UserPreset(1, "Car", SoundValues(bass = EffectSetting(false, 90))))
        assertEquals("Car", twinOf(saved, SoundValues())?.name)
        assertNull(twinOf(saved, SoundValues(), except = 1))
        assertNull(twinOf(saved, SoundValues(speedPercent = 105)))
    }

    @Test
    fun clearVoiceKeepsTheChipAndResetTurnsItOff() {
        val rock = SoundState().withBuiltIn(BuiltInPreset.ROCK).withClearVoice(true)
        assertEquals("ROCK", rock.selection)
        assertTrue(rock.values.clearVoice)
        assertTrue(rock.withBuiltIn(BuiltInPreset.POP).values.clearVoice)
        assertEquals(false, rock.reset().values.clearVoice)
    }

    @Test
    fun clearVoiceIsSavedWithAPreset() {
        val saved = UserPreset(1, "Talk", SoundValues(clearVoice = true))
        assertEquals(listOf(saved), decodePresets(encodePresets(listOf(saved))))
        assertNull(twinOf(listOf(saved), SoundValues()))
        assertTrue(SoundState().withUser(saved).values.clearVoice)
        // A preset stored before clear voice existed.
        val old = encodePresets(listOf(saved)).substringBeforeLast('\t')
        assertEquals(false, decodePresets(old).single().values.clearVoice)
    }

    @Test
    fun clearVoiceGains() {
        assertEquals(
            listOf(150 to -4, 600 to 2, 1500 to 3, 3200 to 3, 8500 to -3),
            CLEAR_VOICE_FILTERS.map { it.hertz to it.gainDb },
        )
    }

    @Test
    fun presetsSurviveStorage() {
        val presets = listOf(
            UserPreset(1, "ماشین, شب", SoundValues(listOf(-12, 0, 1, 2, 12), EffectSetting(true, 0), speedPercent = 50)),
            UserPreset(2, "B", SoundValues(pitchSemitones = -12, loudness = EffectSetting(true, 100))),
        )
        assertEquals(presets, decodePresets(encodePresets(presets)))
        assertEquals(3L, nextPresetId(presets))
        assertTrue(nameTaken(presets, " b "))
        assertEquals("a b", cleanPresetName(" a\tb\n"))
        assertEquals(emptyList<UserPreset>(), decodePresets("broken\n1\tx"))
        assertEquals(FLAT_BANDS, decodeBands("1,2"))
    }
}
