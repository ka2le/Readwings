package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudiobookModelTest {
    @Test fun boundedMetadataFindsArchitectureWithoutTensorReads() {
        val out=ByteArrayOutputStream()
        fun u32(n: Int) { out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array()) }
        fun u64(n: Long) { out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(n).array()) }
        fun string(s: String) { val b=s.toByteArray(); u64(b.size.toLong()); out.write(b) }
        out.write("GGUF".toByteArray()); u32(3); u64(1); u64(2)
        string("general.name"); u32(8); string("My narration model")
        string("general.architecture"); u32(8); string("zonos3")
        assertEquals("zonos3",ggufArchitecture(ByteArrayInputStream(out.toByteArray())))
        assertTrue(runCatching { ggufArchitecture(ByteArrayInputStream("GGUF".toByteArray())) }.isFailure)
    }
    @Test fun sentenceChunksKeepEveryCharacterAndUnicodePair() {
        val text="First sentence contains enough words to be a complete passage. "+"A new paragraph. ".repeat(30)+"🐦".repeat(300)
        var cursor=0; val parts=mutableListOf<String>()
        while(cursor<text.length) {
            val end=speechChunkEnd(text,cursor)
            assertTrue(end>cursor && end-cursor<=220)
            assertFalse(end<text.length && text[end-1].isHighSurrogate() && text[end].isLowSurrogate())
            parts.add(text.substring(cursor,end)); cursor=end
        }
        assertEquals(text,parts.joinToString("")); assertTrue(parts.first().endsWith("."))
    }
    @Test fun npyVoiceRejectsWrongShapeAndNonFiniteValues() {
        val header="{'descr': '<f4', 'fortran_order': False, 'shape': (192,), }\n".toByteArray()
        fun voice(bad: Boolean): ByteArray {
            val out=ByteArrayOutputStream(); out.write(byteArrayOf(-109,78,85,77,80,89,1,0,header.size.toByte(),0)); out.write(header)
            val data=ByteBuffer.allocate(192*4).order(ByteOrder.LITTLE_ENDIAN)
            repeat(192) { data.putFloat(if(bad && it==12) Float.NaN else it/192f) }; out.write(data.array()); return out.toByteArray()
        }
        assertEquals(192,readVoice(ByteArrayInputStream(voice(false))).size)
        assertTrue(runCatching { readVoice(ByteArrayInputStream(voice(true))) }.isFailure)
        assertTrue(runCatching { readVoice(ByteArrayInputStream(ByteArray(896))) }.isFailure)
    }
    @Test fun setupRequiresMatchingVoiceAndSelectedModel() {
        val v=NarrationVoice("voice","Wyatt"); val m=NarrationModel("model","Custom","decoder",listOf(v))
        assertFalse(AudioModelState(models=listOf(m),selected="model").ready)
        assertTrue(AudioModelState(models=listOf(m),selected="model",voice="voice").ready)
        assertFalse(AudioModelState(models=listOf(m),selected="other",voice="voice").ready)
    }
}
