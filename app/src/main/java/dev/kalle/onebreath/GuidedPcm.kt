package dev.kalle.onebreath

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/** Fade the audited post-speech tail, never the narration or an entire section.
 * Frame-relative positions make the envelope identical across streaming buffer boundaries.
 * Source WAVs stay intact; every new assembly (including resumed legacy plans) uses this.
 */
internal object GuidedPcm {
    const val TAIL_FRAMES = GuidedMix.RATE * 80 / 1000
    // This connected phrase has only a 20ms non-speech boundary after "arms".
    fun tailFrames(clip: String) = when {
        clip.startsWith("studio/") || clip.startsWith("breath-glen-a/") || clip.startsWith("body-scan-glen-a/") -> 0 // Delivered Glen PCM is already processed; copy unchanged.
        clip == "body-scan/paced-upper-arms" -> GuidedMix.RATE*20/1000
        else -> TAIL_FRAMES
    }
    fun fadeTail(bytes: ByteArray, count: Int, firstFrame: Long, totalFrames: Long, fadeFrames: Int = TAIL_FRAMES) {
        require(count % 2 == 0 && count <= bytes.size && firstFrame >= 0 && firstFrame+count/2 <= totalFrames)
        require(fadeFrames>0)
        val tail = minOf(fadeFrames.toLong(),totalFrames)
        val start = totalFrames-tail
        for(index in 0 until count/2) {
            val frame=firstFrame+index
            if(frame<start) continue
            val offset=index*2
            val sample=((bytes[offset].toInt() and 255) or (bytes[offset+1].toInt() shl 8)).toShort().toInt()
            val gain=if(tail<=1) 0.0 else (1.0+cos(PI*(frame-start)/(tail-1)))/2.0
            val value=(sample*gain).roundToInt()
            bytes[offset]=value.toByte(); bytes[offset+1]=(value shr 8).toByte()
        }
    }
}
