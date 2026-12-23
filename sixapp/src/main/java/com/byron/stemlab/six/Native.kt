package com.byron.stemlab.six

object Native {
    init { System.loadLibrary("stemlab") }
    external fun separate(model: String, input: String, output: String)
    external fun metrics(): String
    external fun resetSplit()
    external fun cancel()
    external fun progress(): Float
    external fun open(directory: String, hasOriginal: Boolean): Long
    external fun play(enabled: Boolean)
    external fun close()
    external fun control(index: Int, gain: Float, mute: Boolean, solo: Boolean)
    external fun original(enabled: Boolean)
    external fun seek(frame: Long)
    external fun position(): Long
}
