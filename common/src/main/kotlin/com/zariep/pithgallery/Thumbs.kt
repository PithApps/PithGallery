package com.zariep.pithgallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit


object Thumbs {

	private class Lifo : LinkedBlockingDeque<Runnable>() {
		override fun offer(e: Runnable): Boolean = offerFirst(e)
	}

	private val ui = Handler(Looper.getMainLooper())
	private val pool = ThreadPoolExecutor(3, 3, 0L, TimeUnit.MILLISECONDS, Lifo())
	private val budget = (Runtime.getRuntime().maxMemory() / 10).toInt().coerceIn(6 shl 20, 32 shl 20)
	private val cache = object : LruCache<String, Bitmap>(budget) {
		override fun sizeOf(key: String, value: Bitmap) = value.byteCount
	}
	private val seen = ConcurrentHashMap<String, Int>()
	private val busy = ConcurrentHashMap<String, Boolean>()
	private val failed = ConcurrentHashMap<String, Boolean>()
	@Volatile var frame = 0

	private val anims = object : LruCache<String, Drawable>(6) {
		override fun entryRemoved(evicted: Boolean, key: String, old: Drawable, new: Drawable?) {
			(old as? android.graphics.drawable.Animatable)?.stop()
		}
	}

	fun bucket(px: Int) = if (px > 300) 512 else if (px > 140) 256 else 128

	// Returns the cached bitmap or null and schedules a decode
	fun get(ctx: Context, it: Item, px: Int, loaded: () -> Unit): Bitmap? {
		val size = bucket(px)
		val key = it.path + "@" + size
		seen[key] = frame
		cache.get(key)?.let { return it }
		if (failed.containsKey(key)) return null
		if (busy.putIfAbsent(key, true) != null) return null
		val app = ctx.applicationContext
		pool.execute {
			try {
				if ((seen[key] ?: -9) < frame - 2) return@execute // scrolled away
				val b = decode(app, it, size)
				if (b != null) { cache.put(key, b); ui.post(loaded) } else failed[key] = true
			} catch (_: Throwable) {
				failed[key] = true
			} finally {
				busy.remove(key)
				if (seen.size > 3000) seen.entries.removeAll { e -> e.value < frame - 3 }
			}
		}
		return null
	}

	fun cached(it: Item, px: Int): Bitmap? = cache.get(it.path + "@" + bucket(px))

	fun clear() { cache.evictAll(); failed.clear(); anims.evictAll() }

	@Suppress("DEPRECATION")
	private fun decode(ctx: Context, it: Item, size: Int): Bitmap? {
		val cr = ctx.contentResolver
		val uri = it.uri
		if (uri != null && it.doc == null) {
			try {
				if (Build.VERSION.SDK_INT >= 29) return cr.loadThumbnail(uri, Size(size, size), null)
				val kind = if (size <= 128) MediaStore.Images.Thumbnails.MICRO_KIND else MediaStore.Images.Thumbnails.MINI_KIND
				val b = if (it.video) MediaStore.Video.Thumbnails.getThumbnail(cr, it.id, kind, null)
				else MediaStore.Images.Thumbnails.getThumbnail(cr, it.id, kind, null)
				if (b != null) return b
			} catch (_: Exception) { /* fall through to the file */ }
		}
		val doc = it.doc
		if (it.video) {
			if (doc == null) return ThumbnailUtils.createVideoThumbnail(it.path, MediaStore.Video.Thumbnails.MINI_KIND)
			val r = MediaMetadataRetriever()
			return try { r.setDataSource(ctx, doc); r.frameAtTime } finally { r.release() }
		}
		return decodeImage(ctx, it, size)
	}

	// Downsampled still picture, by path or through SAF
	fun decodeImage(ctx: Context, it: Item, target: Int): Bitmap? {
		val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		it.open(ctx).use { s -> BitmapFactory.decodeStream(s, null, o) }
		if (o.outWidth <= 0) return null
		var n = 1
		while (maxOf(o.outWidth, o.outHeight) / (n * 2) >= target) n *= 2
		val opts = BitmapFactory.Options().apply { inSampleSize = n }
		return it.open(ctx).use { s -> BitmapFactory.decodeStream(s, null, opts) }
	}

	// animated GIF (API 28+)

	fun animCached(it: Item): Drawable? = anims.get(it.path)

	fun anim(ctx: Context, it: Item, width: Int, loaded: () -> Unit) {
		if (Build.VERSION.SDK_INT < 28) return
		val key = "gif:" + it.path
		val cr = ctx.applicationContext.contentResolver
		if (busy.putIfAbsent(key, true) != null || failed.containsKey(key)) return
		pool.execute {
			try {
				if ((seen[it.path + "@" + bucket(width)] ?: -9) < frame - 2) return@execute
				val doc = it.doc
				val src = if (doc != null) ImageDecoder.createSource(cr, doc) else ImageDecoder.createSource(File(it.path))
				val d = ImageDecoder.decodeDrawable(src) { dec, info, _ ->
					dec.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / maxOf(width, 1)))
				}
				anims.put(it.path, d)
				ui.post(loaded)
			} catch (_: Throwable) {
				failed[key] = true
			} finally {
				busy.remove(key)
			}
		}
	}
}
