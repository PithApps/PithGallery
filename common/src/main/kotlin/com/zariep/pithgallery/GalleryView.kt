package com.zariep.pithgallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.text.TextPaint
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import com.zariep.pithlib.theme.Palette
import kotlin.math.abs

class GalleryView(c: Context) : View(c) {

	interface Host {
		fun onCellClick(cell: Cell, index: Int)
		fun onSelectionChanged()
		fun onColsChanged(pictures: Boolean, n: Int)
		fun onEmptyClick()
		fun onCellLongPress(cell: Cell) {}
		fun onRefresh() {}
	}

	// First visible cell and its offset, so it holds after columns or files change
	class Position(val key: String, val offset: Float, val scroll: Float)

	var host: Host? = null
	var colors = Palette(0, 0, 0, 0, 0)
	var emptyText = ""
	var animGif = false
	var pins: Set<String> = emptySet()
	val selected = HashSet<String>()
	var picking = false
	var ticks = false

	var horizontal = false
		set(v) { if (field != v) { field = v; scroll = 0f; relayout() } }
	var colsP = 4
		set(v) { field = v; relayout() }
	var colsD = 2
		set(v) { field = v; relayout() }
	var cells: List<Cell> = emptyList()
		set(v) {
			field = v
			hasPic = v.any { it.type == T_PIC }
			hasDir = v.any { it.type == T_DIR }
			relayout()
		}

	private var hasPic = false
	private var hasDir = false
	private var r = FloatArray(0) // per cell: main0, main1, cross0, cross1
	private var total = 0f
	private var scroll = 0f
	private val scroller = OverScroller(c)
	private var pending: Position? = null // restore waiting for the first layout

	// swipe down to refresh
	private var pull = 0f
	private var pulling = false
	private var gestureDecided = false
	private var refreshing = false

	private val d = c.resources.displayMetrics.density
	private val gap = 2 * d
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
	private val rc = RectF()
	private val dst = RectF()
	private val src = Rect()
	private val path = Path()

	private var acc = 1f
	private var dragMode = false
	private var anchor = -1
	private var cur = -1
	private var dragBase = HashSet<String>()
	private var lastX = 0f
	private var lastY = 0f
	private var autoV = 0f

	private val sd = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
		override fun onScale(det: ScaleGestureDetector): Boolean {
			acc *= det.scaleFactor
			if (acc > 1.3f) { changeCols(-1, det.focusX, det.focusY); acc = 1f }
			else if (acc < 0.77f) { changeCols(1, det.focusX, det.focusY); acc = 1f }
			return true
		}
	})

	private val gd = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
		override fun onDown(e: MotionEvent): Boolean {
			scroller.forceFinished(true)
			pull = 0f; pulling = false; gestureDecided = false
			return true
		}
		override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
			if (!gestureDecided) {
				gestureDecided = true
				// only a downward swipe that starts at the top (anywhere when scrolling sideways)
				pulling = !picking && !refreshing && e2.pointerCount == 1 && dy < 0 && -dy > abs(dx) &&
					(horizontal || scroll <= 0f)
			}
			if (pulling) {
				pull = (pull - dy * 0.5f).coerceIn(0f, 96 * d)
				invalidate()
			} else scrollBy(if (horizontal) dx else dy)
			return true
		}
		override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
			if (pulling) return true
			val max = maxScroll().toInt()
			if (horizontal) scroller.fling(scroll.toInt(), 0, (-vx).toInt(), 0, 0, max, 0, 0)
			else scroller.fling(0, scroll.toInt(), 0, (-vy).toInt(), 0, 0, 0, max)
			postInvalidateOnAnimation(); return true
		}
		override fun onSingleTapUp(e: MotionEvent): Boolean { tap(e.x, e.y); return true }
		override fun onLongPress(e: MotionEvent) { longPress(e.x, e.y) }
	})

	// layout //

	private fun viewMain() = (if (horizontal) width else height).toFloat()

	private fun maxScroll() = maxOf(0f, total - viewMain())

	override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { relayout() }

	private fun relayout(anchorCell: Int = -1, anchorOffset: Float = 0f) {
		if (width == 0 || height == 0) return
		val n = cells.size
		if (r.size < n * 4) r = FloatArray(n * 4)
		val c0 = (if (horizontal) paddingTop else paddingLeft).toFloat()
		val c1 = (if (horizontal) height - paddingBottom else width - paddingRight).toFloat()
		val cw = c1 - c0
		var main = 0f
		var col = 0
		var rowH = 0f
		var prev = -1
		for (i in 0 until n) {
			val t = cells[i].type
			cells[i].ell = null
			val b = i * 4
			if (t == T_YEAR || t == T_MONTH) {
				if (col > 0) { main += rowH + gap; col = 0 }
				val th = if (t == T_YEAR) (if (horizontal) 64 else 60) * d else (if (horizontal) 44 else 40) * d
				r[b] = main; r[b + 1] = main + th; r[b + 2] = c0; r[b + 3] = c1
				main += th
			} else {
				val nc = if (t == T_DIR) colsD else colsP
				if (col > 0 && t != prev) { main += rowH + gap; col = 0 }
				if (prev == T_DIR && t == T_PIC && col == 0) main += gap * 3
				val size = (cw - gap * (nc - 1)) / nc
				r[b] = main; r[b + 1] = main + size
				r[b + 2] = c0 + col * (size + gap); r[b + 3] = r[b + 2] + size
				rowH = size
				col++
				if (col == nc) { main += rowH + gap; col = 0 }
			}
			prev = t
		}
		if (col > 0) main += rowH + gap
		total = main + (if (horizontal) paddingRight else paddingBottom)
		if (anchorCell in 0 until n) scroll = r[anchorCell * 4] - anchorOffset
		scroll = scroll.coerceIn(0f, maxScroll())
		pending?.let { apply(it) }
		invalidate()
	}

	fun scrollToStart() { scroller.forceFinished(true); pending = null; scroll = 0f; invalidate() }

	// null = at the start
	fun position(): Position? {
		pending?.let { return it }
		if (width == 0 || height == 0 || scroll <= 0f) return null
		val i = lowerBound(scroll)
		if (i >= cells.size) return null
		return Position(cells[i].key, r[i * 4] - scroll, scroll)
	}

	fun restore(p: Position?) {
		scrollToStart()
		if (p == null) return
		if (width == 0 || height == 0) pending = p else apply(p)
	}

	private fun apply(p: Position) {
		pending = null
		val i = cells.indexOfFirst { it.key == p.key }
		scroll = (if (i >= 0) r[i * 4] - p.offset else p.scroll).coerceIn(0f, maxScroll())
		invalidate()
	}

	fun startRefresh() { refreshing = true; invalidate() }

	fun endRefresh() {
		if (!refreshing) return
		refreshing = false
		invalidate()
	}

	private fun scrollBy(dv: Float) {
		val old = scroll
		scroll = (scroll + dv).coerceIn(0f, maxScroll())
		if (scroll == old) scroller.forceFinished(true)
		invalidate()
	}

	override fun computeScroll() {
		if (scroller.computeScrollOffset()) {
			scroll = (if (horizontal) scroller.currX else scroller.currY).toFloat().coerceIn(0f, maxScroll())
			postInvalidateOnAnimation()
		}
	}

	// First cell whose main1 >= pos
	private fun lowerBound(pos: Float): Int {
		var lo = 0
		var hi = cells.size
		while (lo < hi) {
			val mid = (lo + hi) ushr 1
			if (r[mid * 4 + 1] < pos) lo = mid + 1 else hi = mid
		}
		return lo
	}

	fun cellAt(x: Float, y: Float): Int {
		if (cells.isEmpty()) return -1
		val m = (if (horizontal) x else y) + scroll
		val cx = if (horizontal) y else x
		val start = lowerBound(m)
		var i = start
		while (i < cells.size && i - start < 24 && r[i * 4] <= m) {
			val b = i * 4
			if (m <= r[b + 1] && cx >= r[b + 2] && cx <= r[b + 3]) return i
			i++
		}
		return -1
	}

	// drawing //

	private fun cellRect(i: Int, out: RectF) {
		val b = i * 4
		if (horizontal) out.set(r[b] - scroll, r[b + 2], r[b + 1] - scroll, r[b + 3])
		else out.set(r[b + 2], r[b] - scroll, r[b + 3], r[b + 1] - scroll)
	}

	override fun onDraw(canvas: Canvas) {
		canvas.drawColor(colors.bg)
		Thumbs.frame++
		if (cells.isEmpty()) {
			if (emptyText.isNotEmpty()) {
				text.color = (colors.fg and 0x00FFFFFF) or (0x99 shl 24)
				text.textSize = 16 * d
				text.textAlign = Paint.Align.CENTER
				canvas.drawText(emptyText, width / 2f, height / 2f, text)
			}
			drawRefresh(canvas)
			return
		}
		val len = viewMain()
		val margin = len * 0.5f
		val selecting = ticks || selected.isNotEmpty()
		var i = lowerBound(scroll - margin)
		while (i < cells.size) {
			val b = i * 4
			if (r[b] > scroll + len + margin) break
			cellRect(i, rc)
			val onScreen = r[b + 1] >= scroll && r[b] <= scroll + len
			val cell = cells[i]
			when (cell.type) {
				T_YEAR, T_MONTH -> if (onScreen) drawHeader(canvas, cell)
				T_DIR -> drawDir(canvas, cell, onScreen, selecting)
				else -> drawPic(canvas, cell, onScreen, selecting)
			}
			i++
		}
		drawScrollbar(canvas, len)
		drawRefresh(canvas)
	}

	private fun drawRefresh(canvas: Canvas) {
		if (!refreshing && pull <= 0f) return
		val trigger = 64 * d
		val cx = width / 2f
		val cy = if (refreshing) 40 * d else pull - 20 * d
		paint.style = Paint.Style.FILL
		paint.color = colors.bg2
		canvas.drawCircle(cx, cy, 18 * d, paint)
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = 2.5f * d
		paint.color = if (refreshing || pull >= trigger) colors.accent else colors.fg
		rc.set(cx - 9 * d, cy - 9 * d, cx + 9 * d, cy + 9 * d)
		if (refreshing) {
			val angle = (android.os.SystemClock.uptimeMillis() % 800) * 0.45f
			canvas.drawArc(rc, angle, 270f, false, paint)
			postInvalidateOnAnimation()
		} else canvas.drawArc(rc, -90f, 330f * minOf(1f, pull / trigger), false, paint)
		paint.style = Paint.Style.FILL
		paint.strokeWidth = 0f
	}

	private fun drawHeader(canvas: Canvas, c: Cell) {
		text.color = colors.fg
		text.textAlign = Paint.Align.LEFT
		val year = c.type == T_YEAR
		text.isFakeBoldText = year
		text.textSize = (if (year) 26 else 15) * d
		if (!horizontal) {
			canvas.drawText(c.label, rc.left + 12 * d, rc.bottom - 10 * d, text)
		} else {
			canvas.save()
			canvas.translate(rc.left + (if (year) 40 else 28) * d, rc.top + 12 * d)
			canvas.rotate(90f)
			canvas.drawText(c.label, 0f, 0f, text)
			canvas.restore()
		}
		text.isFakeBoldText = false
	}

	private fun thumb(canvas: Canvas, cell: Cell, onScreen: Boolean): Boolean {
		val it = cell.item ?: return false
		val px = rc.width().toInt()
		val bmp: Bitmap? = Thumbs.get(context, it, px) { invalidate() }
		if (!onScreen) return false
		paint.style = Paint.Style.FILL
		paint.color = colors.bg2
		canvas.drawRect(dst, paint)
		var anim: Drawable? = null
		if (animGif && it.gif) {
			anim = Thumbs.animCached(it)
			if (anim == null) Thumbs.anim(context, it, px) { invalidate() }
		}
		if (anim != null) {
			val iw = anim.intrinsicWidth.coerceAtLeast(1)
			val ih = anim.intrinsicHeight.coerceAtLeast(1)
			val sc = maxOf(dst.width() / iw, dst.height() / ih)
			val w = (iw * sc).toInt()
			val h = (ih * sc).toInt()
			val l = (dst.centerX() - w / 2f).toInt()
			val t = (dst.centerY() - h / 2f).toInt()
			canvas.save()
			canvas.clipRect(dst)
			anim.setBounds(l, t, l + w, t + h)
			anim.callback = this
			(anim as? android.graphics.drawable.Animatable)?.let { a -> if (!a.isRunning) a.start() }
			anim.draw(canvas)
			canvas.restore()
			return true
		}
		if (bmp != null) {
			val bw = bmp.width
			val bh = bmp.height
			val sc = maxOf(dst.width() / bw, dst.height() / bh)
			val sw = dst.width() / sc
			val sh = dst.height() / sc
			src.set(((bw - sw) / 2).toInt(), ((bh - sh) / 2).toInt(), ((bw + sw) / 2).toInt(), ((bh + sh) / 2).toInt())
			canvas.drawBitmap(bmp, src, dst, paint)
		}
		return true
	}

	override fun invalidateDrawable(who: Drawable) { invalidate() }

	private fun drawPic(canvas: Canvas, cell: Cell, onScreen: Boolean, selecting: Boolean) {
		val sel = selected.contains(cell.key)
		val inset = if (sel) 6 * d else gap / 2
		dst.set(rc.left + inset, rc.top + inset, rc.right - inset, rc.bottom - inset)
		if (!thumb(canvas, cell, onScreen)) return
		val it = cell.item!!
		if (it.video) {
			paint.color = 0x99000000.toInt()
			canvas.drawCircle(dst.left + 16 * d, dst.bottom - 16 * d, 11 * d, paint)
			paint.color = 0xFFFFFFFF.toInt()
			path.reset()
			val cx = dst.left + 16 * d
			val cy = dst.bottom - 16 * d
			path.moveTo(cx - 3.5f * d, cy - 5 * d); path.lineTo(cx + 5.5f * d, cy); path.lineTo(cx - 3.5f * d, cy + 5 * d); path.close()
			canvas.drawPath(path, paint)
		}
		if (it.path in pins) {
			paint.color = colors.accent
			canvas.drawCircle(dst.right - 12 * d, dst.top + 12 * d, 7 * d, paint)
		}
		if (sel) {
			paint.color = (colors.accent and 0x00FFFFFF) or (0x33 shl 24)
			canvas.drawRect(dst, paint)
		}
		if (selecting) checkMark(canvas, dst.left + 15 * d, dst.top + 15 * d, sel)
	}

	private fun drawDir(canvas: Canvas, cell: Cell, onScreen: Boolean, selecting: Boolean) {
		val sel = selected.contains(cell.key)
		val inset = if (sel) 6 * d else gap
		dst.set(rc.left + inset, rc.top + inset, rc.right - inset, rc.bottom - inset)
		if (!onScreen) { thumb(canvas, cell, false); return }
		val radius = 10 * d
		canvas.save()
		path.reset()
		path.addRoundRect(dst, radius, radius, Path.Direction.CW)
		canvas.clipPath(path)
		if (!thumb(canvas, cell, true)) {
			paint.style = Paint.Style.FILL; paint.color = colors.bg2; canvas.drawRect(dst, paint)
		}

		// bottom scrim + name + count
		paint.style = Paint.Style.FILL
		paint.color = 0x99000000.toInt()
		val sh = minOf(dst.height(), 44 * d)
		canvas.drawRect(dst.left, dst.bottom - sh, dst.right, dst.bottom, paint)
		text.color = 0xFFFFFFFF.toInt()
		text.textAlign = Paint.Align.LEFT
		text.textSize = (if (dst.width() < 90 * d) 11 else 14) * d
		val maxW = dst.width() - 16 * d
		if (cell.ell == null) cell.ell = TextUtils.ellipsize(cell.label, text, maxW, TextUtils.TruncateAt.END)
		canvas.drawText(cell.ell!!, 0, cell.ell!!.length, dst.left + 8 * d, dst.bottom - sh / 2f + 1 * d, text)
		text.textSize = text.textSize * 0.8f
		text.color = 0xCCFFFFFF.toInt()
		if (dst.width() >= 90 * d) canvas.drawText(cell.count.toString(), dst.left + 8 * d, dst.bottom - 7 * d, text)
		if (sel) {
			paint.color = (colors.accent and 0x00FFFFFF) or (0x33 shl 24)
			canvas.drawRect(dst, paint)
		}
		canvas.restore()
		if (selecting) checkMark(canvas, dst.left + 15 * d, dst.top + 15 * d, sel)
	}

	private fun checkMark(canvas: Canvas, cx: Float, cy: Float, on: Boolean) {
		paint.style = Paint.Style.FILL
		paint.color = if (on) colors.accent else 0x66000000
		canvas.drawCircle(cx, cy, 10 * d, paint)
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = if (on) 0f else 1.5f * d
		paint.color = if (on) colors.accent else 0xFFFFFFFF.toInt()
		canvas.drawCircle(cx, cy, 10 * d, paint)
		if (on) {
			paint.strokeWidth = 2 * d
			paint.strokeCap = Paint.Cap.ROUND
			paint.color = colors.onAccent
			canvas.drawLine(cx - 4 * d, cy, cx - 1 * d, cy + 3 * d, paint)
			canvas.drawLine(cx - 1 * d, cy + 3 * d, cx + 4.5f * d, cy - 3 * d, paint)
			paint.strokeCap = Paint.Cap.BUTT
		}
		paint.style = Paint.Style.FILL
		paint.strokeWidth = 0f
	}

	private fun drawScrollbar(canvas: Canvas, len: Float) {
		if (total <= len * 1.5f) return
		val th = maxOf(36 * d, len * len / total)
		val pos = scroll / (total - len) * (len - th)
		paint.style = Paint.Style.FILL
		paint.color = (colors.fg and 0x00FFFFFF) or (0x55 shl 24)
		if (horizontal) rc.set(pos, height - 4 * d - paddingBottom, pos + th, height - paddingBottom - 1 * d)
		else rc.set(width - 4 * d, pos, width - 1 * d, pos + th)
		canvas.drawRoundRect(rc, 2 * d, 2 * d, paint)
	}

	// touch //

	override fun onTouchEvent(e: MotionEvent): Boolean {
		if (e.actionMasked == MotionEvent.ACTION_DOWN) { dragMode = false; autoV = 0f; acc = 1f }
		if (dragMode) { drag(e); return true }
		if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) { // a pinch never refreshes
			pulling = false; gestureDecided = true; pull = 0f
			invalidate()
		}
		sd.onTouchEvent(e)
		if (!sd.isInProgress) gd.onTouchEvent(e)
		if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
			val go = pulling && e.actionMasked == MotionEvent.ACTION_UP && pull >= 64 * d
			pulling = false
			pull = 0f
			invalidate()
			if (go) host?.onRefresh()
		}
		return true
	}

	override fun performClick(): Boolean = super.performClick()

	private fun tap(x: Float, y: Float) {
		performClick()
		val i = cellAt(x, y)
		if (i < 0) { if (cells.isEmpty()) host?.onEmptyClick(); return }
		val cell = cells[i]
		if (picking) { if (cell.type >= T_DIR) host?.onCellClick(cell, i); return }
		if (selected.isNotEmpty()) {
			when (cell.type) {
				T_PIC, T_DIR -> toggle(cell.key)
				else -> selectSection(i)
			}
		} else if (cell.type >= T_DIR) host?.onCellClick(cell, i)
	}

	private fun toggle(key: String) {
		if (!selected.remove(key)) selected.add(key)
		invalidate(); host?.onSelectionChanged()
	}

	// Tapping a date header while selecting selects every picture below it
	private fun selectSection(i: Int) {
		val level = cells[i].type
		var k = i + 1
		while (k < cells.size && cells[k].type > level) { if (cells[k].type == T_PIC) selected.add(cells[k].key); k++ }
		invalidate(); host?.onSelectionChanged()
	}

	private fun longPress(x: Float, y: Float) {
		val i = cellAt(x, y)
		if (i < 0 || cells[i].type < T_DIR) return
		performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
		if (picking) { host?.onCellLongPress(cells[i]); return }
		dragBase = HashSet(selected)
		selected.add(cells[i].key)
		anchor = i; cur = i
		dragMode = cells[i].type == T_PIC // no drag select on folders
		lastX = x; lastY = y
		invalidate(); host?.onSelectionChanged()
	}

	private fun drag(e: MotionEvent) {
		when (e.actionMasked) {
			MotionEvent.ACTION_MOVE -> {
				lastX = e.x; lastY = e.y
				hover()
				val p = if (horizontal) e.x else e.y
				val edge = 72 * d
				val len = viewMain()
				val v = if (p < edge) -(edge - p) / edge * 18 * d else if (p > len - edge) (p - (len - edge)) / edge * 18 * d else 0f
				val was = autoV
				autoV = v
				if (v != 0f && was == 0f) postOnAnimation(auto)
			}
			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragMode = false; autoV = 0f }
		}
	}

	private val auto = object : Runnable {
		override fun run() {
			if (!dragMode || autoV == 0f) return
			scrollBy(autoV)
			hover()
			postOnAnimation(this)
		}
	}

	private fun hover() {
		val i = cellAt(lastX, lastY)
		if (i < 0 || cells[i].type != T_PIC || i == cur) return
		cur = i
		selected.clear()
		selected.addAll(dragBase)
		for (k in minOf(anchor, cur)..maxOf(anchor, cur)) if (cells[k].type == T_PIC) selected.add(cells[k].key)
		invalidate()
		host?.onSelectionChanged()
	}

	private fun changeCols(delta: Int, fx: Float, fy: Float) {
		val i = cellAt(fx, fy)
		val t = if (i >= 0) cells[i].type else T_PIC
		val pic = if (hasPic && hasDir) t != T_DIR else hasPic
		if (!hasPic && !hasDir) return
		val old = if (pic) colsP else colsD
		val n = (old + delta).coerceIn(1, if (pic) 12 else 5)
		if (n == old) return
		val a = if (i >= 0) i else lowerBound(scroll)
		val off = (if (a < cells.size) r[a * 4] else 0f) - scroll
		if (pic) colsP = n else colsD = n
		relayout(a, off)
		host?.onColsChanged(pic, n)
	}

	// selection

	fun hasSelection() = selected.isNotEmpty()

	fun clearSelection() { selected.clear(); invalidate(); host?.onSelectionChanged() }

	fun selectAll() {
		for (c in cells) {
			if (c.type >= T_DIR) selected.add(c.key)
		}
		invalidate()
		host?.onSelectionChanged()
	}

	fun reverseSelection() {
		for (c in cells) {
			if (c.type >= T_DIR && !selected.remove(c.key)) selected.add(c.key)
		}
		invalidate()
		host?.onSelectionChanged()
	}

	fun selectedCells(): List<Cell> = cells.filter { it.type >= T_DIR && selected.contains(it.key) }
}
