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

fun speedFactor(percent: Int): Float = percent / 100f

fun pitchFactor(semitones: Int): Float = 2f.pow(semitones / 12f)
