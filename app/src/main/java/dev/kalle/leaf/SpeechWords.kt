package dev.kalle.leaf

import java.text.BreakIterator
import java.util.Locale
import kotlin.math.sqrt

/** Approximate phrase rhythm only; no claim of forced alignment with synthesized speech. */
internal class SpeechWords(val text: String) {
    data class Word(val start: Int,val end: Int,val until: Double)
    val words: List<Word>
    val weight: Double
    init {
        val iterator=BreakIterator.getWordInstance(Locale.ROOT).apply { setText(this@SpeechWords.text) }
        val spans=mutableListOf<Pair<Int,Int>>()
        var start=iterator.first(); var end=iterator.next()
        while(end!=BreakIterator.DONE) {
            if(text.substring(start,end).any { it.isLetterOrDigit() }) spans.add(start to end)
            start=end; end=iterator.next()
        }
        var sum=0.0
        words=spans.mapIndexed { i,(a,b) ->
            val tail=text.substring(b,spans.getOrNull(i+1)?.first ?: text.length)
            sum+=sqrt(text.codePointCount(a,b).coerceAtLeast(1).toDouble())+
                if(tail.any { it in ".!?…" }) 1.6 else if(tail.any { it in ",;:\n" }) .7 else 0.0
            Word(a,b,sum)
        }
        weight=sum
    }
    fun position(fraction: Double): Double {
        if(words.isEmpty()) return 0.0
        val target=fraction.coerceIn(0.0,1.0)*weight
        val i=words.indexOfFirst { it.until>target }.let { if(it<0) words.lastIndex else it }
        val before=words.getOrNull(i-1)?.until ?: 0.0
        return i+(target-before)/(words[i].until-before).coerceAtLeast(.01)
    }
}
