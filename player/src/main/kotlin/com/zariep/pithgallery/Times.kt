package com.zariep.pithgallery

import java.util.Locale

object Times {
	fun format(ms: Int): String {
		val s = maxOf(0, ms) / 1000
		return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
		else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
	}

	fun parse(text: String): Int? {
		val parts = text.trim().split(':')
		if (parts.size > 3) return null
		var total = 0L
		for ((i, p) in parts.withIndex()) {
			if (p.isEmpty() || p.length > 6 || !p.all { it in '0'..'9' }) return null
			val n = p.toLong()
			if (i > 0 && n >= 60) return null
			total = total * 60 + n
		}
		return (total * 1000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
	}
}
