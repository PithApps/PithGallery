package com.zariep.pithgallery

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

class ViewerView(c: Context) : View(c) {

	interface Host {
		fun onTap()
		fun onIndex(i: Int)
		fun onFailedTap(item: Item)
		fun onDismiss()
	}

	private companion object { const val AXIS_NONE = 0; const val AXIS_PAGE = 1; const val AXIS_DISMISS = 2 }

	private class Page(val d: Drawable?, val w: Int, val h: Int)

	var host: Host? = null
	var index = 0
		private set
	private var items: List<Item> = emptyList()
	private val pages = HashMap<Int, Page>()
	private val loading = HashSet<Int>()
	private val pool = Executors.newSingleThreadExecutor()
	private val ui = Handler(Looper.getMainLooper())

	private var s = 1f
	private var tx = 0f
	private var ty = 0f
	private var pageDx = 0f
	private var flingV = 0f
	private var flingVy = 0f
	private var dismissY = 0f // <= 0 while the picture is being dragged up
	private var axis = AXIS_NONE // locked for the whole gesture
	private var multiTouch = false
	private var closing = false
	private var anim: ValueAnimator? = null
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val d = c.resources.displayMetrics.density

	fun setItems(list: List<Item>, start: Int) {
		anim?.cancel()
		anim = null
		items = list
		index = start.coerceIn(0, maxOf(0, list.size - 1))
		pages.clear()
		loading.clear()
		pageDx = 0f
		dismissY = 0f
		closing = false
		load(index)
		load(index + 1)
		load(index - 1)
		host?.onIndex(index)
		invalidate()
	}

	// loading //

	private fun load(i: Int) {
		if (i !in items.indices || pages.containsKey(i) || !loading.add(i)) return
		val m = items[i]
		val target = (maxOf(width, height, 1) * 2).coerceIn(1024, 4096)
		pool.execute {
			val p = try { decode(m, target) } catch (_: Throwable) { Page(null, 0, 0) }
			ui.post {
				loading.remove(i)
				if (items.getOrNull(i) === m) {
					pages[i] = p
					if (i == index) resetTransform()
					invalidate()
				}
			}
		}
	}

	private fun decode(m: Item, target: Int): Page {
		if (Build.VERSION.SDK_INT >= 28 && m.gif) {
			try {
				val doc = m.doc
				val src = if (doc != null) ImageDecoder.createSource(context.contentResolver, doc) else ImageDecoder.createSource(File(m.path))
				val dr = ImageDecoder.decodeDrawable(src)
				return Page(dr, dr.intrinsicWidth, dr.intrinsicHeight)
			} catch (_: Throwable) { /* fall back to a still frame */ }
		}
		val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		m.open(context).use { BitmapFactory.decodeStream(it, null, o) }
		if (o.outWidth <= 0) return Page(null, 0, 0)
		var bmp: Bitmap = Thumbs.decodeImage(context, m, target) ?: return Page(null, 0, 0)
		val deg = try {
			val exif = if (Build.VERSION.SDK_INT >= 24) m.open(context).use { ExifInterface(it) } else ExifInterface(m.path)
			when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
				ExifInterface.ORIENTATION_ROTATE_90 -> 90f
				ExifInterface.ORIENTATION_ROTATE_180 -> 180f
				ExifInterface.ORIENTATION_ROTATE_270 -> 270f
				else -> 0f
			}
		} catch (_: Exception) { 0f }
		var w = o.outWidth
		var h = o.outHeight
		if (deg != 0f) {
			bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
			if (deg != 180f) { val t = w; w = h; h = t }
		}
		return Page(BitmapDrawable(resources, bmp), w, h)
	}

	// transform //

	private fun fit(p: Page) = minOf(width.toFloat() / p.w, height.toFloat() / p.h)

	private fun resetTransform() {
		val p = pages[index]
		if (p?.d == null || width == 0) { s = 1f; tx = 0f; ty = 0f; return }
		s = fit(p)
		tx = (width - p.w * s) / 2
		ty = (height - p.h * s) / 2
	}

	override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { resetTransform(); load(index); invalidate() }

	private fun clampT(p: Page): Float {
		val cw = p.w * s
		val ch = p.h * s
		var left = 0f
		if (cw <= width) tx = (width - cw) / 2 else {
			val c = tx.coerceIn(width - cw, 0f)
			left = tx - c
			tx = c
		}
		ty = if (ch <= height) (height - ch) / 2 else ty.coerceIn(height - ch, 0f)
		return left
	}

	private fun zoomAt(p: Page, ns: Float, fx: Float, fy: Float) {
		val f = ns / s
		tx = fx - (fx - tx) * f
		ty = fy - (fy - ty) * f
		s = ns
		clampT(p)
	}

	// drawing //

	override fun onDraw(canvas: Canvas) {
		val gap = 16 * d
		canvas.save()
		canvas.translate(0f, dismissY)
		for (k in index - 1..index + 1) {
			val off = pageDx + (k - index) * (width + gap)
			if (off >= width || off + width <= 0) continue
			val p = pages[k]
			if (p == null) continue
			val dr = p.d
			if (dr == null) {
				paint.color = 0xCCFFFFFF.toInt()
				paint.textAlign = Paint.Align.CENTER
				paint.textSize = 15 * d
				canvas.drawText(context.getString(R.string.cant_display), off + width / 2f, height / 2f, paint)
				continue
			}
			canvas.save()
			if (k == index) {
				canvas.translate(off + tx, ty)
				canvas.scale(s, s)
			} else {
				val f = fit(p)
				canvas.translate(off + (width - p.w * f) / 2, (height - p.h * f) / 2)
				canvas.scale(f, f)
			}
			dr.setBounds(0, 0, p.w, p.h)
			dr.callback = this
			(dr as? Animatable)?.let { if (!it.isRunning && k == index) it.start() }
			dr.draw(canvas)
			canvas.restore()
		}
		canvas.restore()
	}

	override fun invalidateDrawable(who: Drawable) { invalidate() }

	// touch //

	private val sd = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
		override fun onScale(det: ScaleGestureDetector): Boolean {
			val p = pages[index]
			if (p?.d == null) return true
			val f = fit(p)
			zoomAt(p, (s * det.scaleFactor).coerceIn(f * 0.8f, f * 8f), det.focusX, det.focusY)
			invalidate()
			return true
		}
		override fun onScaleEnd(det: ScaleGestureDetector) {
			val p = pages[index] ?: return
			if (p.d != null && s < fit(p)) { resetTransform(); invalidate() }
		}
	})

	private val gd = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
		override fun onDown(e: MotionEvent) = true
		override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
			val p = pages[index]
			val zoomed = p?.d != null && s > fit(p) * 1.01f
			if (axis == AXIS_NONE) {
				val up = dy > 0 && dy > abs(dx)
				axis = if (up && !zoomed && !multiTouch && pageDx == 0f) AXIS_DISMISS else AXIS_PAGE
			}
			if (axis == AXIS_DISMISS) {
				if (!multiTouch) dismissY = minOf(0f, dismissY - dy)
				invalidate()
				return true
			}
			if (p?.d == null || pageDx != 0f || !zoomed) {
				pageDx -= dx
			} else {
				tx -= dx
				ty -= dy
				pageDx += -clampT(p) // leftover pushes the page swipe once the edge is reached
			}
			if ((index == 0 && pageDx > 0) || (index == items.size - 1 && pageDx < 0)) pageDx = pageDx.coerceIn(-width / 5f, width / 5f)
			invalidate()
			return true
		}
		override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean { flingV = vx; flingVy = vy; return false }
		override fun onDoubleTap(e: MotionEvent): Boolean {
			val p = pages[index] ?: return false
			if (p.d == null) return false
			val f = fit(p)
			if (s > f * 1.1f) resetTransform() else zoomAt(p, minOf(f * 3f, f * 8f), e.x, e.y)
			invalidate()
			return true
		}
		override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
			performClick()
			val p = pages[index]
			if (p != null && p.d == null) host?.onFailedTap(items[index]) else host?.onTap()
			return true
		}
	})

	override fun performClick(): Boolean = super.performClick()

	override fun onTouchEvent(e: MotionEvent): Boolean {
		if (closing) return true
		when (e.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				anim?.end()
				flingV = 0f
				flingVy = 0f
				axis = AXIS_NONE
				multiTouch = false
			}
			MotionEvent.ACTION_POINTER_DOWN -> { // a pinch never closes the viewer
				multiTouch = true
				dismissY = 0f
				invalidate()
			}
		}
		sd.onTouchEvent(e)
		if (!sd.isInProgress) gd.onTouchEvent(e)
		val cancel = e.actionMasked == MotionEvent.ACTION_CANCEL
		if ((e.actionMasked == MotionEvent.ACTION_UP || cancel) && !sd.isInProgress) {
			if (dismissY < 0f) settleDismiss(cancel) else settle()
		}
		return true
	}

	private fun settle() {
		val w = width.toFloat()
		val n = items.size
		val dir = when {
			n <= 1 -> 0
			pageDx < -w / 4 || (pageDx < 0 && flingV < -900) -> if (index + 1 in items.indices) 1 else 0
			pageDx > w / 4 || (pageDx > 0 && flingV > 900) -> if (index - 1 in items.indices) -1 else 0
			else -> 0
		}
		val target = if (dir != 0) -dir * (w + 16 * d) else 0f
		if (pageDx == 0f && target == 0f) return
		animate(pageDx, target, { pageDx = it }) { if (dir != 0) commit(dir) }
	}

	private fun settleDismiss(cancel: Boolean) {
		val far = dismissY < -height / 5f
		val flung = flingVy < -900 && dismissY < -24 * d
		closing = !cancel && (far || flung)
		val close = closing
		animate(dismissY, if (close) -height.toFloat() else 0f, { dismissY = it }) { if (close) host?.onDismiss() }
	}

	private fun animate(from: Float, to: Float, update: (Float) -> Unit, end: () -> Unit) {
		var cancelled = false
		anim = ValueAnimator.ofFloat(from, to).apply {
			duration = 180
			addUpdateListener { update(it.animatedValue as Float); invalidate() }
			addListener(object : AnimatorListenerAdapter() {
				override fun onAnimationCancel(a: Animator) { cancelled = true }
				override fun onAnimationEnd(a: Animator) {
					anim = null
					if (!cancelled) end()
				}
			})
			start()
		}
	}

	private fun commit(dir: Int) {
		val ni = index + dir
		if (ni !in items.indices) { pageDx = 0f; invalidate(); return }
		(pages[index]?.d as? Animatable)?.stop()
		index = ni
		pageDx = 0f
		pages.keys.removeAll { it < index - 1 || it > index + 1 }
		resetTransform()
		load(index)
		load(index + 1)
		load(index - 1)
		if (isAttachedToWindow && items.isNotEmpty()) host?.onIndex(index)
		invalidate()
	}
}
