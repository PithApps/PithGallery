package com.zariep.pithgallery

import android.app.Activity
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.zariep.pithlib.theme.Palette
import com.zariep.pithlib.theme.icon

class TopBar(private val a: Activity, private val pal: Palette) : LinearLayout(a) {

	companion object { const val NONE = 0; const val BACK = 1; const val CAMERA = 2 }

	var onCrumb: (Int) -> Unit = {}
	var onLeft: () -> Unit = {}
	var onQuery: (String) -> Unit = {}
	val more = button("more", R.string.cd_more)
	private val left = button("back", R.string.cd_back)
	private val scroll = HorizontalScrollView(a)
	private val crumbs = LinearLayout(a)
	private val field = EditText(a)
	private val d = a.resources.displayMetrics.density
	private var leftMode = NONE

	val searching get() = field.visibility == View.VISIBLE

	init {
		orientation = HORIZONTAL
		gravity = Gravity.CENTER_VERTICAL
		setBackgroundColor(pal.bg2)
		scroll.isHorizontalScrollBarEnabled = false
		crumbs.orientation = HORIZONTAL
		crumbs.gravity = Gravity.CENTER_VERTICAL
		scroll.addView(crumbs, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))

		field.setSingleLine()
		field.setHint(R.string.search_hint)
		field.setTextColor(pal.fg)
		field.setHintTextColor((pal.fg and 0x00FFFFFF) or (0x80 shl 24))
		field.background = null
		field.visibility = View.GONE
		field.addTextChangedListener(object : TextWatcher {
			override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
			override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
			override fun afterTextChanged(s: Editable?) { onQuery(s?.toString() ?: "") }
		})

		val mid = FrameLayout(a)
		mid.addView(scroll, FrameLayout.LayoutParams(-1, -1))
		mid.addView(field, FrameLayout.LayoutParams(-1, -1))
		addView(left, LayoutParams((48 * d).toInt(), (52 * d).toInt()))
		addView(mid, LayoutParams(0, (52 * d).toInt(), 1f))
		addView(more, LayoutParams((48 * d).toInt(), (52 * d).toInt()))
		left.setOnClickListener { onLeft() }
		setLeftMode(NONE)
	}

	private fun button(id: String, desc: Int): ImageView {
		AppIcons.ensure()
		val v = ImageView(a)
		v.icon(id, pal.fg)
		v.contentDescription = a.getString(desc)
		val tv = TypedValue()
		a.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
		v.setBackgroundResource(tv.resourceId)
		v.scaleType = ImageView.ScaleType.CENTER
		return v
	}

	fun setLeftMode(mode: Int) {
		leftMode = mode
		left.visibility = if (mode == NONE) View.GONE else View.VISIBLE
		if (mode == BACK) { left.icon("back", pal.fg); left.contentDescription = a.getString(R.string.cd_back) }
		if (mode == CAMERA) { left.icon("camera", pal.fg); left.contentDescription = a.getString(R.string.cd_camera) }
		crumbs.setPadding(if (mode == NONE) (16 * d).toInt() else 0, 0, 0, 0)
	}

	fun setCrumbs(labels: List<String>, index: Int) {
		crumbs.removeAllViews()
		for (i in labels.indices) {
			if (i > 0) crumbs.addView(label("›", 0.5f, false))
			val t = label(labels[i], if (i <= index) 1f else 0.35f, true)
			t.setOnClickListener { onCrumb(i) }
			crumbs.addView(t)
		}
		crumbs.post {
			val v = crumbs.getChildAt(maxOf(0, index * 2)) ?: return@post
			scroll.smoothScrollTo(maxOf(0, v.right + crumbs.paddingLeft - scroll.width), 0)
		}
	}

	private fun label(s: String, alpha: Float, click: Boolean): TextView {
		val t = TextView(a)
		t.text = s
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
		t.setTextColor(pal.fg)
		t.alpha = alpha
		t.gravity = Gravity.CENTER_VERTICAL
		t.setPadding((if (click) 8 else 2) * d.toInt(), 0, (if (click) 8 else 2) * d.toInt(), 0)
		t.isSingleLine = true
		return t
	}

	fun startSearch() {
		scroll.visibility = View.GONE
		field.visibility = View.VISIBLE
		setLeftMode(BACK)
		field.setText("")
		field.requestFocus()
		field.post { (a.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, 0) }
	}

	fun stopSearch(mode: Int) {
		(a.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
		field.visibility = View.GONE
		scroll.visibility = View.VISIBLE
		setLeftMode(mode)
	}
}
