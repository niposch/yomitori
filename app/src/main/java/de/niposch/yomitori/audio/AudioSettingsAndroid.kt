package de.niposch.yomitori.audio

import android.content.Context
import de.niposch.yomitori.settings.preferences

fun AudioSettings(context: Context) = AudioSettings(context.preferences("audio"))

/** Word audio, with the local audio database where Yomitori keeps it ([AndroidLocalAudio]) */
fun AudioSettings.wordAudio(context: Context): WordAudio = wordAudio { AndroidLocalAudio.open(context) }
