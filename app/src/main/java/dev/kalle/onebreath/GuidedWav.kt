package dev.kalle.onebreath

import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Runs only on service IO. Preserves speech PCM, fades residual tails and writes zero-filled gaps. */
internal object GuidedWav {
    private val assembly = Mutex()
    suspend fun create(context: Context, plan: String): File = assembly.withLock { createLocked(context, plan) }
    private suspend fun createLocked(context: Context, plan: String): File {
        val timeline = GuidedPlan.resolve(plan)
        val spans = timeline.spans
        // Change processing identity even for a resumed plan, avoiding an old un-faded cached WAV.
        val directory = File(context.cacheDir, "guided-tail-v1").apply { mkdirs() }
        val hash = MessageDigest.getInstance("SHA-256").digest(plan.toByteArray()).joinToString("") { "%02x".format(it) }
        val output = File(directory, "$hash.wav")
        val expectedBytes = 44L + timeline.frames * 2
        if(output.isFile && output.length() == expectedBytes) return output
        check(android.os.StatFs(directory.absolutePath).availableBytes >= expectedBytes + 4_194_304) { uiText("Insufficient space for guided audio", "Det finns inte tillräckligt med utrymme för guidat ljud") }
        val temporary = File(directory, "$hash.partial")
        try {
            RandomAccessFile(temporary, "rw").use { wav ->
                wav.setLength(0)
                fun number(value: Long, bytes: Int) { repeat(bytes) { wav.write((value shr (it * 8)).toInt() and 255) } }
                wav.writeBytes("RIFF"); number(expectedBytes - 8, 4); wav.writeBytes("WAVEfmt ")
                number(16, 4); number(1, 2); number(1, 2); number(GuidedMix.RATE.toLong(), 4)
                number(GuidedMix.RATE * 2L, 4); number(2, 2); number(16, 2)
                wav.writeBytes("data"); number(timeline.frames * 2, 4)
                val zeros = ByteArray(64 * 1024)
                var remaining = timeline.frames * 2
                while(remaining > 0) {
                    currentCoroutineContext().ensureActive()
                    val count = minOf(remaining, zeros.size.toLong()).toInt(); wav.write(zeros, 0, count); remaining -= count
                }
                for(span in spans) {
                    currentCoroutineContext().ensureActive()
                    context.assets.open("${span.clip}.wav").use { source ->
                        // Sources have ordinary PCM WAV headers; scan chunks rather than assuming a header length.
                        fun readNumber(bytes: Int): Long { var n = 0L; repeat(bytes) { val b = source.read(); require(b >= 0); n = n or (b.toLong() shl (it * 8)) }; return n }
                        fun text(): String = ByteArray(4).also { bytes -> repeat(4) { val b = source.read(); require(b >= 0); bytes[it] = b.toByte() } }.decodeToString()
                        require(text() == "RIFF"); readNumber(4)
                        require(text() == "WAVE")
                        while(true) {
                            val chunk = text(); val size = readNumber(4)
                            if(chunk == "data") {
                                require(size == span.frames * 2)
                                wav.seek(44 + span.start * 2)
                                var count = size
                                val buffer = ByteArray(32 * 1024)
                                while(count > 0) {
                                    currentCoroutineContext().ensureActive()
                                    val n = source.read(buffer, 0, minOf(count, buffer.size.toLong()).toInt()); require(n > 0)
                                    // InputStream is allowed to return an odd count; complete its PCM sample.
                                    val aligned = if(n % 2 == 0) n else n+1
                                    if(aligned != n) { val next=source.read(); require(next>=0); buffer[n]=next.toByte() }
                                    val fade = GuidedPcm.tailFrames(span.clip)
                                    if(fade > 0) GuidedPcm.fadeTail(buffer,aligned,(size-count)/2,span.frames,fade)
                                    wav.write(buffer, 0, aligned); count -= aligned
                                }
                                break
                            }
                            require(size in 0..1_000_000)
                            var skip = size + size % 2
                            while(skip > 0) { val n = source.skip(skip); require(n > 0); skip -= n }
                        }
                    }
                }
                require(wav.length() == expectedBytes)
            }
            currentCoroutineContext().ensureActive()
            check(temporary.renameTo(output))
            directory.listFiles()?.filter { it != output }?.forEach { it.delete() }
            return output
        } finally { temporary.delete() }
    }
}
