package dev.kalle.onebreath

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** All bundled bells are 22.05 kHz mono PCM16, stored as ordinary WAV or lossless FLAC. */
internal fun Context.chimePcm(sound: ChimeSound): ByteArray {
    val id = sound.resource ?: return ByteArray(0)
    val expected = DataInputStream(resources.openRawResource(id)).use { input ->
        val header = ByteArray(44)
        input.readFully(header)
        val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        if(header.decodeToString(0,4) == "RIFF") {
            require(fields.getInt(24) == BELL_RATE && fields.getShort(22).toInt() == 1 &&
                fields.getShort(34).toInt() == 16 && header.decodeToString(36,40) == "data")
            return ByteArray(fields.getInt(40)).also { input.readFully(it) }
        }
        require(header.decodeToString(0,4) == "fLaC")
        // STREAMINFO contains the exact sample count in the low 36 bits.
        (fields.order(ByteOrder.BIG_ENDIAN).getLong(18) and 0xfffffffffL).toInt() * 2
    }
    val extractor = MediaExtractor()
    try {
        resources.openRawResourceFd(id).use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        extractor.selectTrack(0)
        val format = extractor.getTrackFormat(0)
        require(format.getInteger(MediaFormat.KEY_SAMPLE_RATE) == BELL_RATE &&
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1)
        // Some Android extractors already produce decoded PCM for a FLAC track.
        val mime = format.getString(MediaFormat.KEY_MIME)
        if(mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
            val result = ByteArray(expected)
            val chunk = ByteBuffer.allocate(64 * 1024)
            var cursor = 0
            do {
                chunk.clear()
                val count = extractor.readSampleData(chunk, 0)
                if(count < 0) break
                chunk.get(result, cursor, count)
                cursor += count
            } while(extractor.advance())
            check(cursor == expected) { "Incomplete chime audio" }
            return result
        }
        require(mime == MediaFormat.MIMETYPE_AUDIO_FLAC)
        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            return codec.decode(extractor, expected)
        } finally { codec.release() }
    } finally { extractor.release() }
}

private fun MediaCodec.decode(source: MediaExtractor, expected: Int): ByteArray {
    val pcm = ByteArrayOutputStream(expected)
    val info = MediaCodec.BufferInfo()
    var finishedInput = false
    val timeout = SystemClock.elapsedRealtime() + 30_000
    while(true) {
        check(SystemClock.elapsedRealtime() < timeout) { "FLAC decoder timed out" }
        if(!finishedInput) {
            val slot = dequeueInputBuffer(5_000)
            if(slot >= 0) {
                val count = source.readSampleData(requireNotNull(getInputBuffer(slot)), 0)
                if(count < 0) {
                    queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    finishedInput = true
                } else {
                    queueInputBuffer(slot, 0, count, source.sampleTime, 0)
                    source.advance()
                }
            }
        }
        val slot = dequeueOutputBuffer(info, 5_000)
        if(slot < 0) continue
        if(info.size > 0) {
            val data = ByteArray(info.size)
            requireNotNull(getOutputBuffer(slot)).get(data)
            pcm.write(data)
        }
        releaseOutputBuffer(slot, false)
        if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
    }
    check(pcm.size() == expected) { "Incomplete chime audio" }
    return pcm.toByteArray()
}
