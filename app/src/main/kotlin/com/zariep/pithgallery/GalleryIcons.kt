package com.zariep.pithgallery

import com.zariep.pithlib.theme.Icons
import com.zariep.pithlib.theme.icon

object GalleryIcons {
	init {
		Icons.register(
			icon("pin") {
				move(16f, 12f); line(16f, 4f); line(17f, 4f); line(17f, 2f); line(7f, 2f); line(7f, 4f); line(8f, 4f)
				line(8f, 12f); line(6f, 14f); line(6f, 16f); line(11.2f, 16f); line(11.2f, 22f); line(12.8f, 22f)
				line(12.8f, 16f); line(18f, 16f); line(18f, 14f); close()
				paint.strokeWidth = 0f; fill(); paint.strokeWidth = 2f
			}
		)
	}

	fun ensure() = Unit
}
