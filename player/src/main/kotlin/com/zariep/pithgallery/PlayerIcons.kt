package com.zariep.pithgallery

import com.zariep.pithlib.theme.Icons
import com.zariep.pithlib.theme.icon

object PlayerIcons {
	init {
		Icons.register(
			icon("speed") {
				ring(12f, 12f, 9f)
				move(12f, 12f); line(16.5f, 7.5f); stroke()
				move(6.5f, 12f); line(8f, 12f); stroke()
				move(12f, 6.5f); line(12f, 8f); stroke()
			},
			icon("play") {
				move(7f, 4f); line(20f, 12f); line(7f, 20f); close(); fill()
			},
			icon("pause") {
				move(6f, 4f); line(10f, 4f); line(10f, 20f); line(6f, 20f); close(); fill()
				move(14f, 4f); line(18f, 4f); line(18f, 20f); line(14f, 20f); close(); fill()
			}
		)
	}

	fun ensure() = Unit
}
