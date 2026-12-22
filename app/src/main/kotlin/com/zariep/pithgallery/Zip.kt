package com.zariep.pithgallery

import android.app.Activity
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.io.BufferedOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Zip {
	const val RC_ZIP = 0x7002

	fun zip(a: Activity, items: List<Item>, out: Uri, done: (Boolean) -> Unit) {
		val cr = a.contentResolver
		val ui = Handler(Looper.getMainLooper())
		Toast.makeText(a, R.string.working, Toast.LENGTH_SHORT).show()
		Thread {
			var ok = true
			try {
				ZipOutputStream(BufferedOutputStream(cr.openOutputStream(out)!!)).use { z ->
					z.setLevel(Deflater.BEST_SPEED)
					val names = HashSet<String>()
					for (m in items) {
						val base = m.name.substringBeforeLast('.')
						val ext = m.name.substringAfterLast('.', "")
						var n = m.name
						var k = 1
						while (!names.add(n)) { n = if (ext.isEmpty()) "${base}_${k++}" else "${base}_${k++}.$ext" }
						z.putNextEntry(ZipEntry(n))
						m.open(a).use { it.copyTo(z) }
						z.closeEntry()
					}
				}
			} catch (_: Exception) { ok = false }
			ui.post { done(ok) }
		}.start()
	}
}
