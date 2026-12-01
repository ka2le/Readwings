package dev.kalle.leaf

/** Complete, measured section counts. No estimate is presented as a book page. */
internal data class BookPages(val sectionPages: List<Int> = emptyList(), val notePages: Map<String,Int> = emptyMap(),
    val error: String? = null) {
    val ready get() = sectionPages.isNotEmpty() && sectionPages.all { it > 0 }
    val total: Int? get() = if(ready) sectionPages.sum() else null
    val counted get() = sectionPages.count { it > 0 }
    fun page(chapter: Int, localPage: Int): Int? = if(ready && chapter in sectionPages.indices)
        sectionPages.take(chapter).sum()+localPage.coerceIn(0,sectionPages[chapter]-1)+1 else null
    fun destination(page: Int): Pair<Int,Int>? {
        if(!ready || page !in 0 until sectionPages.sum()) return null
        var remaining=page
        sectionPages.forEachIndexed { chapter,count -> if(remaining<count) return chapter to remaining; remaining-=count }
        return null
    }
}
