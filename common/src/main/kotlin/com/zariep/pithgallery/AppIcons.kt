package com.zariep.pithgallery

import com.zariep.pithlib.theme.Icons
import com.zariep.pithlib.theme.icon

object AppIcons {
	init {
		Icons.register(
			icon("edit", android.R.drawable.ic_menu_edit) {
				move(3f, 17.25f); line(3f, 21f); line(6.75f, 21f); line(17.8f, 9.95f); line(14.05f, 6.2f); close(); fill()
				move(15.5f, 4.75f); line(17f, 3.25f); quad(17.65f, 2.65f, 18.35f, 3.25f); line(20.75f, 5.65f)
				quad(21.35f, 6.35f, 20.75f, 7f); line(19.25f, 8.5f); close(); fill()
			},
			icon("camera", android.R.drawable.ic_menu_camera) {
				move(9f, 4f); line(15f, 4f); line(17f, 6.5f); line(21f, 6.5f); line(21f, 19.5f)
				line(3f, 19.5f); line(3f, 6.5f); line(7f, 6.5f); close(); stroke()
				ring(12f, 13f, 4f)
			}
		)
	}

	fun ensure() = Unit
}
