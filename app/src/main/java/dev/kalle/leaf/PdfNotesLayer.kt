package dev.kalle.leaf

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.Build
import android.view.*
import androidx.annotation.RequiresApi
import kotlinx.coroutines.*
import kotlin.math.*

/** Android 15's PDF text selection, with page-space anchors and draggable endpoints. */
@RequiresApi(35)
internal class PdfNotesLayer(context: Context, private val renderer: PdfRenderer, private val scope: CoroutineScope,
    private val onSelection: (String) -> Unit, private val onComment: (String) -> Unit,private val onNarrate: (Int,Int) -> Unit) : View(context) {
    private data class Selected(val start: Int,val end: Int,val quote: String,val bounds: List<RectF>,val points: List<Int>)
    private var page=0; private var pageCount=1
    private var pdfWidth=1f; private var pdfHeight=1f
    private var zoom=1f; private var panX=0f; private var panY=0f
    private var selected: Selected?=null
    private var stored: List<Pair<String,Selected>> = emptyList()
    private var generation=0
    private var actionMode: ActionMode?=null
    private var startPoint=PointF(); private var endPoint=PointF()
    private var dragging=0
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val density=resources.displayMetrics.density
    private var speech: SpeechPlayback?=null
    private var speechAt=0L
    private var speechText: SpeechWords?=null
    private var speechBounds: List<RectF?> = emptyList()
    private var speechRequest=0
    private var speechChunk: SpeechChunk?=null
    private val speechA=RectF(); private val speechB=RectF(); private val speechBlend=RectF(); private val speechBand=RectF()
    private val scale get()=min(width/pdfWidth,height/pdfHeight)*zoom
    private val left get()=(width-pdfWidth*scale)/2+panX
    private val top get()=(height-pdfHeight*scale)/2+panY
    private fun screen(r: RectF)=RectF(left+r.left*scale,top+r.top*scale,left+r.right*scale,top+r.bottom*scale)
    private fun screen(r: RectF,out: RectF): RectF {
        val factor=scale; val x=left; val y=top
        out.set(x+r.left*factor,y+r.top*factor,x+r.right*factor,y+r.bottom*factor); return out
    }
    private fun document(x: Float,y: Float)=Point(((x-left)/scale).toInt().coerceIn(0,pdfWidth.toInt()),((y-top)/scale).toInt().coerceIn(0,pdfHeight.toInt()))
    private fun read(start: SelectionBoundary,end: SelectionBoundary): Selected? = synchronized(renderer) {
        renderer.openPage(page).use { p ->
            val s=p.selectContent(start,end) ?: return@use null
            val text=s.selectedTextContents.joinToString("\n") { it.text }
            val bounds=s.selectedTextContents.flatMap { it.bounds }
            if(text.isBlank() || bounds.isEmpty()) null else {
                val first=bounds.first(); val last=bounds.last()
                val a=start.point ?: Point((first.left+1).toInt(),first.centerY().toInt())
                val b=end.point ?: Point((last.right-1).toInt(),last.centerY().toInt())
                Selected(s.start.index.coerceAtLeast(0),s.stop.index.coerceAtLeast(s.start.index.coerceAtLeast(0)),text,bounds,listOf(a.x,a.y,b.x,b.y))
            }
        }
    }
    fun updatePage(number: Int,count: Int,w: Int,h: Int) {
        if(number!=page) { clearSelection(); speechChunk=null; speechBounds=emptyList(); speechRequest++ }
        page=number; pageCount=count; pdfWidth=w.toFloat(); pdfHeight=h.toFloat(); invalidate()
    }
    fun transform(value: Float,x: Float,y: Float) { zoom=value; panX=x; panY=y; invalidate(); actionMode?.invalidateContentRect() }
    fun followSpeech(value: SpeechPlayback?) {
        speech=value; speechAt=android.os.SystemClock.elapsedRealtime()
        if(value==null) { speechChunk=null; speechBounds=emptyList(); speechRequest++; invalidate(); return }
        if(value.chunk.start.chapter!=page) return
        if(speechChunk!==value.chunk) {
            speechChunk=value.chunk; speechText=SpeechWords(value.chunk.text); speechBounds=emptyList()
            val number=page; val request=++speechRequest; val words=speechText!!.words; val text=value.chunk.text
            scope.launch {
                val boxes=withContext(Dispatchers.IO) {
                    runCatching { synchronized(renderer) { renderer.openPage(number).use { p ->
                        var expected=value.chunk.start.offset
                        val matches=mutableMapOf<String,List<android.graphics.pdf.models.PageMatchBounds>>()
                        words.map { word ->
                            val query=text.substring(word.start,word.end)
                            val candidates=matches.getOrPut(query) { p.searchText(query) }
                            val match=candidates.filter { it.textStartIndex>=expected-2 }.minByOrNull { abs(it.textStartIndex-expected) }
                            if(match!=null) { expected=match.textStartIndex+query.length; match.bounds.firstOrNull()?.let(::RectF) } else null
                        }
                    } } }.getOrDefault(emptyList())
                }
                if(request==speechRequest && page==number) { speechBounds=boxes; invalidate() }
            }
        }
        invalidate()
    }
    fun notes(rows: List<BookNotesWire.Entry>,visible: Boolean) {
        val request=++generation
        val relevant=if(visible) rows.filter { it.passage?.page==page+1 } else emptyList()
        scope.launch {
            val values=withContext(Dispatchers.IO) { relevant.mapNotNull { row ->
                val p=row.passage!!
                runCatching { read(p.pdfPoints?.let { SelectionBoundary(Point(it[0],it[1])) } ?: SelectionBoundary(p.start),
                    p.pdfPoints?.let { SelectionBoundary(Point(it[2],it[3])) } ?: SelectionBoundary(p.end))?.takeIf { it.quote==p.quote }?.let { row.id to it } }.getOrNull()
            } }
            if(request==generation) { stored=values; invalidate() }
        }
    }
    fun hit(x: Float,y: Float): String? = stored.firstOrNull { (_,s) -> s.bounds.any { screen(it).apply { inset(-3*density,-3*density) }.contains(x,y) } }?.first
    fun begin(x: Float,y: Float) {
        val point=document(x,y); startPoint=PointF(point.x.toFloat(),point.y.toFloat()); endPoint=PointF(startPoint.x,startPoint.y)
        select(point,point)
    }
    private var selectionJob: Job?=null
    private fun select(a: Point,b: Point) {
        selectionJob?.cancel()
        selectionJob=scope.launch {
            val result=withContext(Dispatchers.IO) { runCatching { read(SelectionBoundary(a),SelectionBoundary(b)) }.getOrNull() }
            if(result!=null) {
                selected=result
                result.bounds.firstOrNull()?.let { startPoint=PointF(it.left,it.top) }
                result.bounds.lastOrNull()?.let { endPoint=PointF(it.right,it.bottom) }
                invalidate()
                if(actionMode==null) openActions() else actionMode?.invalidateContentRect()
            }
        }
    }
    val selecting get()=selected!=null
    fun clearSelection() { selectionJob?.cancel(); selected=null; actionMode?.finish(); actionMode=null; invalidate() }
    fun touch(event: MotionEvent): Boolean {
        val selection=selected ?: return false
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val first=screen(selection.bounds.firstOrNull() ?: return true)
                val last=screen(selection.bounds.lastOrNull() ?: return true)
                dragging=when {
                    hypot(event.x-first.left,event.y-first.bottom)<30*density -> 1
                    hypot(event.x-last.right,event.y-last.bottom)<30*density -> 2
                    else -> 0
                }
                if(dragging==0) clearSelection()
            }
            MotionEvent.ACTION_MOVE -> if(dragging!=0) {
                val p=document(event.x,event.y)
                if(dragging==1) startPoint=PointF(p.x.toFloat(),p.y.toFloat()) else endPoint=PointF(p.x.toFloat(),p.y.toFloat())
                select(Point(startPoint.x.toInt(),startPoint.y.toInt()),Point(endPoint.x.toInt(),endPoint.y.toInt()))
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> dragging=0
        }
        return true
    }
    private fun openActions() {
        actionMode=startActionMode(object: ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode,menu: Menu): Boolean {
                menu.add(0,android.R.id.textAssist,0,"Add note".ui()).setIcon(R.drawable.ic_note).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                menu.add(0,2,1,"Copy".ui()).setIcon(R.drawable.ic_copy).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                menu.add(0,3,2,"Read aloud from here".ui()).setIcon(R.drawable.ic_audio).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                return true
            }
            override fun onPrepareActionMode(mode: ActionMode,menu: Menu)=false
            override fun onActionItemClicked(mode: ActionMode,item: MenuItem): Boolean {
                val s=selected ?: return false
                if(item.itemId==3) onNarrate(page,s.start)
                else if(item.itemId==android.R.id.textAssist) onSelection(BookNotesWire.Passage(page,s.start,s.end,s.quote,page+1,(page+1.0)/pageCount*100,s.points).json().toString())
                else context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Book passage".ui(),s.quote))
                clearSelection(); return true
            }
            override fun onDestroyActionMode(mode: ActionMode) { selected=null; actionMode=null; invalidate() }
            override fun onGetContentRect(mode: ActionMode,view: View,outRect: Rect) {
                val r=selected?.bounds?.firstOrNull()?.let(::screen) ?: RectF(0f,0f,1f,1f)
                r.roundOut(outRect)
            }
        },ActionMode.TYPE_FLOATING)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.color=Color.argb(55,211,171,73)
        stored.forEach { (_,s) -> s.bounds.forEach { canvas.drawRect(screen(it),paint) } }
        speech?.let { s ->
            val extra=if(s.playing) (android.os.SystemClock.elapsedRealtime()-speechAt).coerceAtMost(200)*44.1*s.speed else 0.0
            val position=speechText?.position((s.frame+extra)/s.frames.coerceAtLeast(1)) ?: 0.0
            val i=position.toInt().coerceAtMost(speechBounds.lastIndex)
            val a=speechBounds.getOrNull(i)?.let { screen(it,speechA) }
            val b=speechBounds.getOrNull(i+1)?.let { screen(it,speechB) } ?: a
            if(a!=null && b!=null) {
                val t=if(s.playing) (position-position.toInt()).toFloat().coerceIn(0f,1f) else 0f
                fun band(r: RectF,alpha: Float) {
                    val rect=speechBand.apply { set(r); inset(-r.width()*.25f,0f) }
                    paint.color=Color.argb((alpha*57).toInt(),47,163,180); canvas.drawRoundRect(rect,4*density,4*density,paint)
                    paint.color=Color.argb((alpha*180).toInt(),30,133,154); canvas.drawRect(rect.left,rect.bottom-1.5f*density,rect.right,rect.bottom,paint)
                }
                if(abs(a.top-b.top)<min(a.height(),b.height())*.5f) {
                    speechBlend.set(a.left+(b.left-a.left)*t,a.top+(b.top-a.top)*t,
                        a.right+(b.right-a.right)*t,a.bottom+(b.bottom-a.bottom)*t)
                    band(speechBlend,1f)
                }
                else { band(a,1-t); band(b,t) }
            }
            if(s.playing) postInvalidateOnAnimation()
        }
        selected?.let { s ->
            paint.color=Color.argb(100,109,170,184); s.bounds.forEach { canvas.drawRect(screen(it),paint) }
            paint.color=Color.rgb(65,125,145)
            s.bounds.firstOrNull()?.let { val r=screen(it); canvas.drawCircle(r.left,r.bottom+7*density,7*density,paint) }
            s.bounds.lastOrNull()?.let { val r=screen(it); canvas.drawCircle(r.right,r.bottom+7*density,7*density,paint) }
        }
    }
}
