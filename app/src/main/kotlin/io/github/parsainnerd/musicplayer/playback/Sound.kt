package io.github.parsainnerd.musicplayer.playback

import kotlin.math.pow

/** Speed in percent of normal. */
const val NORMAL_SPEED = 100
const val MIN_SPEED = 50
const val MAX_SPEED = 200
const val SPEED_STEP = 5

/** Pitch in semitones from normal; twelve is one octave (half or double the frequency). */
const val NORMAL_PITCH = 0
const val MAX_PITCH = 12

/** The equalizer bands, in Hz, and how far each goes up or down, in dB. */
val BAND_FREQUENCIES = listOf(60, 230, 910, 3600, 14000)
const val MAX_BAND_GAIN = 12
val FLAT_BANDS = listOf(0, 0, 0, 0, 0)

/** One filter of the clear voice sound. */
data class VoiceFilter(val hertz: Int, val gainDb: Int, val q: Double)

/** Clear voice: less boom, more presence, softer highs. Added on top of the bands. */
val CLEAR_VOICE_FILTERS = listOf(
    VoiceFilter(150, -4, 0.8),
    VoiceFilter(600, 2, 0.8),
    VoiceFilter(1500, 3, 0.9),
    VoiceFilter(3200, 3, 1.0),
    VoiceFilter(8500, -3, 1.2),
)

const val DEFAULT_STRENGTH = 50
const val MAX_PRESET_NAME = 40

fun speedFactor(percent: Int): Float = percent / 100f

fun pitchFactor(semitones: Int): Float = 2f.pow(semitones / 12f)

/** A built-in preset. [CUSTOM] has no gains of its own: it is what was last set by hand. */
enum class BuiltInPreset(val gains: List<Int>) {
    FLAT(FLAT_BANDS),
    BASS(listOf(6, 4, 2, 0, 0)),
    BASS_BOOST_PLUS(listOf(9, 6, 3, 0, -1)),
    TREBLE(listOf(0, 0, 1, 4, 6)),
    VOCAL(listOf(-2, -1, 3, 4, 2)),
    ROCK(listOf(5, 3, -1, 3, 5)),
    POP(listOf(-1, 2, 4, 3, -1)),
    JAZZ(listOf(4, 2, 1, 2, 4)),
    CLASSICAL(listOf(3, 2, 0, 2, 3)),
    DANCE(listOf(7, 4, 1, 3, 5)),
    ELECTRONIC(listOf(7, 3, 0, 3, 6)),
    HIP_HOP(listOf(8, 5, 1, 2, 3)),
    ACOUSTIC(listOf(3, 2, 2, 3, 2)),
    LOUDNESS(listOf(6, 3, -2, 3, 6)),
    CUSTOM(FLAT_BANDS),
}

/** An effect's switch and intensity (percent). The intensity is kept while off. */
data class EffectSetting(val on: Boolean = false, val strength: Int = DEFAULT_STRENGTH) {
    /** What is heard: two switched-off effects are alike whatever their intensity. */
    val heard: Int get() = if (on) strength else -1
}

/** Everything a saved preset holds. */
data class SoundValues(
    val bands: List<Int> = FLAT_BANDS,
    val bass: EffectSetting = EffectSetting(),
    val virtualizer: EffectSetting = EffectSetting(),
    val loudness: EffectSetting = EffectSetting(),
    val speedPercent: Int = NORMAL_SPEED,
    val pitchSemitones: Int = NORMAL_PITCH,
    val clearVoice: Boolean = false,
) {
    fun soundsLike(other: SoundValues): Boolean =
        bands == other.bands && bass.heard == other.bass.heard &&
            virtualizer.heard == other.virtualizer.heard && loudness.heard == other.loudness.heard &&
            speedPercent == other.speedPercent && pitchSemitones == other.pitchSemitones &&
            clearVoice == other.clearVoice
}

/**
 * The sound as it is now. [enabled] is the equalizer's switch: it covers the bands and the
 * three effects, not speed and pitch. [selection] names the marked chip.
 */
data class SoundState(
    val enabled: Boolean = true,
    val values: SoundValues = SoundValues(),
    val selection: String = BuiltInPreset.FLAT.name,
    val customBands: List<Int> = FLAT_BANDS,
) {
    /** After any slider or effect switch was moved by hand. */
    fun edited(changed: SoundValues): SoundState =
        if (changed == values) {
            this
        } else {
            copy(values = changed, selection = BuiltInPreset.CUSTOM.name, customBands = changed.bands)
        }

    fun withBand(index: Int, gain: Int): SoundState = edited(
        values.copy(
            bands = values.bands.mapIndexed { i, old ->
                if (i == index) gain.coerceIn(-MAX_BAND_GAIN, MAX_BAND_GAIN) else old
            },
        ),
    )

    /** Its own switch, so the marked chip stays. */
    fun withClearVoice(on: Boolean): SoundState = copy(values = values.copy(clearVoice = on))

    /** A built-in preset sets the bands only; Custom brings back the bands set by hand. */
    fun withBuiltIn(preset: BuiltInPreset): SoundState {
        val bands = if (preset == BuiltInPreset.CUSTOM) customBands else preset.gains
        return copy(values = values.copy(bands = bands), selection = preset.name)
    }

    fun withUser(preset: UserPreset): SoundState =
        copy(values = preset.values, selection = preset.selection)

    /** Bands flat, effects off, normal speed and pitch. Intensities are kept. */
    fun reset(): SoundState = copy(
        values = SoundValues(
            bass = values.bass.copy(on = false),
            virtualizer = values.virtualizer.copy(on = false),
            loudness = values.loudness.copy(on = false),
        ),
        selection = BuiltInPreset.FLAT.name,
    )
}

/** A preset the user saved. */
data class UserPreset(val id: Long, val name: String, val values: SoundValues) {
    val selection: String get() = "user:$id"
}

/** One line, without the characters the storage uses. */
fun cleanPresetName(name: String): String =
    name.replace(Regex("[\\t\\r\\n]"), " ").trim().take(MAX_PRESET_NAME).trim()

fun nameTaken(presets: List<UserPreset>, name: String, except: Long? = null): Boolean =
    presets.any { it.id != except && it.name.equals(cleanPresetName(name), ignoreCase = true) }

/** Another preset that sounds exactly like [values], if any. */
fun twinOf(presets: List<UserPreset>, values: SoundValues, except: Long? = null): UserPreset? =
    presets.firstOrNull { it.id != except && it.values.soundsLike(values) }

fun nextPresetId(presets: List<UserPreset>): Long = (presets.maxOfOrNull { it.id } ?: 0L) + 1

fun encodeBands(bands: List<Int>): String = bands.joinToString(",")

fun decodeBands(text: String?): List<Int> {
    val gains = text?.split(',')?.mapNotNull { it.toIntOrNull() } ?: return FLAT_BANDS
    if (gains.size != BAND_FREQUENCIES.size) return FLAT_BANDS
    return gains.map { it.coerceIn(-MAX_BAND_GAIN, MAX_BAND_GAIN) }
}

/** One preset per line: id, name and values, separated by tabs. */
fun encodePresets(presets: List<UserPreset>): String = presets.joinToString("\n") {
    val v = it.values
    listOf(
        it.id, cleanPresetName(it.name), encodeBands(v.bands),
        if (v.bass.on) 1 else 0, v.bass.strength,
        if (v.virtualizer.on) 1 else 0, v.virtualizer.strength,
        if (v.loudness.on) 1 else 0, v.loudness.strength,
        v.speedPercent, v.pitchSemitones,
        if (v.clearVoice) 1 else 0,
    ).joinToString("\t")
}

/** Damaged lines are left out. */
fun decodePresets(text: String?): List<UserPreset> = text.orEmpty().split('\n').mapNotNull { line ->
    val fields = line.split('\t')
    // Presets saved before clear voice have one field less.
    if (fields.size !in 11..12) return@mapNotNull null
    val id = fields[0].toLongOrNull() ?: return@mapNotNull null
    val numbers = fields.drop(3).map { it.toIntOrNull() ?: return@mapNotNull null }
    fun effect(at: Int) = EffectSetting(numbers[at] == 1, numbers[at + 1].coerceIn(0, 100))
    UserPreset(
        id,
        fields[1],
        SoundValues(
            decodeBands(fields[2]),
            effect(0),
            effect(2),
            effect(4),
            numbers[6].coerceIn(MIN_SPEED, MAX_SPEED),
            numbers[7].coerceIn(-MAX_PITCH, MAX_PITCH),
            numbers.getOrNull(8) == 1,
        ),
    )
}
