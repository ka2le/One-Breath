package dev.kalle.onebreath

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class GuidedPcmTest {
    private fun samples(values: IntArray) = ByteBuffer.allocate(values.size*2).order(ByteOrder.LITTLE_ENDIAN)
        .apply { values.forEach { putShort(it.toShort()) } }.array()
    @Test fun fadePreservesSpeechAndEndsAtZeroForBothPolarities() {
        for(sign in listOf(-1,1)) {
            val original=samples(IntArray(10_000) { sign*10_000 })
            val faded=original.copyOf()
            GuidedPcm.fadeTail(faded,faded.size,0,10_000)
            assertArrayEquals(original.copyOfRange(0,(10_000-GuidedPcm.TAIL_FRAMES)*2),faded.copyOfRange(0,(10_000-GuidedPcm.TAIL_FRAMES)*2))
            val values=ByteBuffer.wrap(faded).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            var previous=10_000
            while(values.hasRemaining()) { val value=kotlin.math.abs(values.get().toInt()); assertTrue(value<=previous); previous=value }
            assertEquals(0,previous)
        }
    }
    @Test fun streamingAcrossTheTailUsesTheSameEnvelopeAsAWholeClip() {
        val original=samples(IntArray(40_001) { if(it%2==0) 12_345 else -12_345 })
        val full=original.copyOf(); GuidedPcm.fadeTail(full,full.size,0,40_001)
        val streamed=original.copyOf()
        var frame=0
        while(frame<40_001) {
            val count=minOf(997,40_001-frame)
            val block=original.copyOfRange(frame*2,(frame+count)*2)
            GuidedPcm.fadeTail(block,block.size,frame.toLong(),40_001)
            block.copyInto(streamed,frame*2); frame+=count
        }
        assertArrayEquals(full,streamed)
    }
    @Test fun shippedTailWindowsAreQuietAndOnlyThoseSamplesChange() {
        val assets=listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        val phrases=assets.walkTopDown().filter { it.extension=="wav" &&
            GuidedPcm.tailFrames(it.relativeTo(assets).invariantSeparatorsPath.removeSuffix(".wav")) > 0 }.toList()
        assertTrue(phrases.size>=58)
        phrases.forEach { file ->
            val bytes=file.readBytes()
            var offset=12
            while(String(bytes,offset,4)!="data") {
                val size=ByteBuffer.wrap(bytes,offset+4,4).order(ByteOrder.LITTLE_ENDIAN).int
                offset+=8+size+size%2
            }
            val size=ByteBuffer.wrap(bytes,offset+4,4).order(ByteOrder.LITTLE_ENDIAN).int
            val original=bytes.copyOfRange(offset+8,offset+8+size)
            val clip=file.relativeTo(assets).invariantSeparatorsPath.removeSuffix(".wav")
            val tail=GuidedPcm.tailFrames(clip)
            val start=original.size-tail*2
            val values=ByteBuffer.wrap(original,start,tail*2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            var sum=0.0
            while(values.hasRemaining()) { val v=values.get().toDouble(); sum+=v*v }
            val rms=kotlin.math.sqrt(sum/tail)/32768.0
            // These are inspected post-word residual tails, at least 35dB below full scale.
            assertTrue("${file.name}: tail RMS $rms",rms<0.018)
            val faded=original.copyOf(); GuidedPcm.fadeTail(faded,faded.size,0,(size/2).toLong(),tail)
            assertArrayEquals(original.copyOfRange(0,start),faded.copyOfRange(0,start))
            assertEquals(0,faded[faded.lastIndex].toInt())
            assertEquals(0,faded[faded.lastIndex-1].toInt())
        }
    }
    @Test fun completeNewBodyPlansFitTheirMediaLengthAndEndEveryClipAtZero() {
        val assets=listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
        for(minutes in listOf(10,14)) {
            val id=GuidedMeditations.bodyScan.id
            val timeline=GuidedPlan.resolve(GuidedPlan.choose(guidedConfiguration(GuidedMeditations.bodyScan)
                .copy(guidedPauseSeconds=GuidedPauses.forMinutes(id,minutes)))!!)
            var end=0L
            for(span in timeline.spans) {
                assertTrue(span.start>=end)
                val file=File(assets,"${span.clip}.wav")
                val data=file.readBytes()
                var header=12
                while(String(data,header,4)!="data") {
                    val size=ByteBuffer.wrap(data,header+4,4).order(ByteOrder.LITTLE_ENDIAN).int
                    header+=8+size+size%2
                }
                val size=ByteBuffer.wrap(data,header+4,4).order(ByteOrder.LITTLE_ENDIAN).int
                assertEquals(span.frames*2,size.toLong())
                val pcm=data.copyOfRange(header+8,header+8+size)
                GuidedPcm.fadeTail(pcm,size,0,span.frames,GuidedPcm.tailFrames(span.clip))
                assertEquals(0,pcm.last().toInt()); assertEquals(0,pcm[pcm.lastIndex-1].toInt())
                end=span.start+span.frames
            }
            assertEquals("body-scan/finish-expanded--over", timeline.spans.last().clip)
            assertEquals(timeline.frames, end)
        }
    }
}
