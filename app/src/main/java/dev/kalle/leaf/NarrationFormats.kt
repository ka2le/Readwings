package dev.kalle.leaf

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Read only bounded GGUF metadata, never tensor data, when scanning shared folders. */
internal fun ggufArchitecture(input: InputStream): String? {
    fun bytes(n: Int): ByteArray { require(n in 0..1048576); return ByteArray(n).also { var p=0; while(p<n) { val r=input.read(it,p,n-p); require(r>0); p+=r } } }
    fun u32()=ByteBuffer.wrap(bytes(4)).order(ByteOrder.LITTLE_ENDIAN).int
    fun u64()=ByteBuffer.wrap(bytes(8)).order(ByteOrder.LITTLE_ENDIAN).long.also { require(it in 0..1000000) }
    fun string()=bytes(u64().toInt()).toString(Charsets.UTF_8)
    fun skip(type: Int,depth: Int=0) {
        require(depth<3)
        when(type) { 0,1,7 -> bytes(1); 2,3 -> bytes(2); 4,5,6 -> bytes(4); 10,11,12 -> bytes(8); 8 -> string()
            9 -> { val element=u32(); val count=u64(); repeat(count.toInt()) { skip(element,depth+1) } }; else -> error("Invalid GGUF metadata") }
    }
    require(bytes(4).contentEquals(byteArrayOf(71,71,85,70)))
    require(u32() in 2..3); u64(); val count=u64()
    repeat(count.toInt().coerceAtMost(4096)) { val key=string(); val type=u32()
        if(key=="general.architecture") { require(type==8); return string() }; skip(type)
    }
    return null
}

internal fun readVoice(input: InputStream): FloatArray {
    val b=input.use { it.readBytes() }; require(b.size in 778..65536 && b.copyOfRange(0,6).contentEquals(byteArrayOf(-109,78,85,77,80,89))) { "Invalid voice embedding file." }
    val v=b[6].toInt(); val offset=if(v==1) 10+(b[8].toInt() and 255)+((b[9].toInt() and 255) shl 8) else 12+ByteBuffer.wrap(b,8,4).order(ByteOrder.LITTLE_ENDIAN).int
    require(offset>0 && offset+192*4==b.size) { "Choose a 192-value ZONOS3 voice embedding." }
    val header=b.copyOfRange(if(v==1) 10 else 12,offset).toString(Charsets.US_ASCII)
    require(header.contains("<f4") && header.contains("False") && header.contains("192")) { "Unsupported voice embedding format." }
    val data=ByteBuffer.wrap(b,offset,192*4).order(ByteOrder.LITTLE_ENDIAN)
    return FloatArray(192) { data.float.also { require(it.isFinite()) } }
}

internal fun voiceLabel(filename: String): String {
    val parts=filename.removeSuffix(".embedding.npy").split('_')
    if(parts.size<2) return parts.first()
    val code=parts[1].substringBefore('-')
    val language=mapOf("en" to "English","fr" to "French","de" to "German","hi" to "Hindi","it" to "Italian",
        "ko" to "Korean","zh" to "Mandarin Chinese","pt" to "Portuguese","es" to "Spanish","te" to "Telugu")[code] ?: code
    val style=parts[1].substringAfter('-',"").replace("announcervoice","announcer").replace("asrm","ASMR")
    return parts[0]+" · "+if(style.isBlank()) language else "$style $language"
}
