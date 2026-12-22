package com.zariep.pithgallery

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.zariep.pithlib.theme.PithTheme
import com.zariep.pithlib.theme.icon
import kotlin.math.abs

class PlayerActivity : Activity(), SurfaceHolder.Callback {

	companion object {
		const val EXTRA_INDEX = "index"
		private const val HIDE_MS = 4000L
		private val SPEEDS = floatArrayOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)
	}

	private val items = ArrayList<Item>()
	private var index = 0
	private var external = false // opened with a URI
	private val cur: Item? get() = items.getOrNull(index)

	private var mp: MediaPlayer? = null
	private var prepared = false
	private var playWhenReady = true
	private var position = 0 // where to start once prepared
	private var seekTarget = -1 // seek still running
	private var speed = 1f
	private var broken = false
	private var started = false
	private var dragging = false
	private var held = false // long press on the seek bar

	private val ui = Handler(Looper.getMainLooper())
	private lateinit var ops: Ops
	private lateinit var root: FrameLayout
	private lateinit var video: SurfaceView
	private lateinit var message: TextView
	private lateinit var hint: TextView
	private lateinit var controls: LinearLayout
	private lateinit var bar: SeekBar
	private lateinit var now: TextView
	private lateinit var total: TextView
	private lateinit var playButton: ImageView
	private lateinit var more: ImageView
	private var surface: SurfaceHolder? = null
	private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
	private val focus = AudioManager.OnAudioFocusChangeListener { if (it < 0) pause() }
	private val noisy = object : BroadcastReceiver() {
		override fun onReceive(c: Context, i: Intent) = pause()
	}

	private val d get() = resources.displayMetrics.density

	override fun onCreate(state: Bundle?) {
		val theming = PithTheme(Prefs.sp(this))
		setTheme(if (theming.isNight(this)) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar)
		super.onCreate(state)
		ops = Ops(this)
		PlayerIcons.ensure()

		val data = intent.data
		if (data != null) {
			external = true
			items.add(Item(-1, displayName(data), 0, true, data))
		} else {
			items.addAll(Session.items)
			index = state?.getInt("i") ?: intent.getIntExtra(EXTRA_INDEX, 0)
		}
		if (items.isEmpty()) { finish(); return }
		index = index.coerceIn(0, items.size - 1)
		if (state != null) {
			position = state.getInt("pos")
			playWhenReady = state.getBoolean("play")
			speed = state.getFloat("speed", 1f)
		}
		volumeControlStream = AudioManager.STREAM_MUSIC
		buildUi()
		open()
		if (data?.scheme == "file") askFilePermission()
	}

	override fun onSaveInstanceState(out: Bundle) {
		super.onSaveInstanceState(out)
		out.putInt("i", index)
		out.putInt("pos", current())
		out.putBoolean("play", playWhenReady)
		out.putFloat("speed", speed)
	}

	override fun onStart() {
		super.onStart()
		started = true
		registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
	}

	override fun onStop() {
		super.onStop()
		if (!started) return
		started = false
		pause()
		unregisterReceiver(noisy)
	}

	override fun onDestroy() {
		ui.removeCallbacksAndMessages(null)
		release()
		super.onDestroy()
	}

	// UI //

	private fun buildUi() {
		root = FrameLayout(this)
		root.setBackgroundColor(Color.BLACK)
		video = SurfaceView(this)
		video.holder.addCallback(this)
		root.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))

		val touch = View(this)
		val gestures = gestures(touch)
		touch.setOnTouchListener { _, e -> gestures.onTouchEvent(e); true }
		root.addView(touch, FrameLayout.LayoutParams(-1, -1))

		message = text(15f)
		message.setText(R.string.cant_play)
		message.gravity = Gravity.CENTER
		message.visibility = View.GONE
		message.setOnClickListener { openElsewhere() }
		root.addView(message, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))

		hint = text(20f)
		hint.visibility = View.GONE
		root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

		val times = LinearLayout(this)
		times.gravity = Gravity.CENTER_VERTICAL
		now = timeLabel()
		total = timeLabel()
		bar = SeekBar(this)
		setupBar()
		times.addView(now, LinearLayout.LayoutParams(-2, (48 * d).toInt()))
		times.addView(bar, LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f))
		times.addView(total, LinearLayout.LayoutParams(-2, (48 * d).toInt()))

		val row = LinearLayout(this)
		row.gravity = Gravity.CENTER
		val buttons = ArrayList<View>()

		// playback speed
		if (Build.VERSION.SDK_INT >= 23) buttons.add(barButton(this, "speed", R.string.speed) { chooseSpeed() })
		playButton = barButton(this, "play", R.string.play) { toggle() }
		buttons.add(playButton)
		if (!external) buttons.add(barButton(this, "edit", R.string.edit) { edit() })
		more = barButton(this, "more", R.string.cd_more) { showMenu() }
		buttons.add(more)
		for (v in buttons) row.addView(v, LinearLayout.LayoutParams(0, (56 * d).toInt(), 1f))

		controls = LinearLayout(this)
		controls.orientation = LinearLayout.VERTICAL
		controls.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xAA000000.toInt()))
		controls.addView(times, LinearLayout.LayoutParams(-1, -2))
		controls.addView(row, LinearLayout.LayoutParams(-1, -2))
		root.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
		setContentView(root)

		root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
			if (r - l != or - ol || b - t != ob - ot) root.post { fitVideo() }
		}
		root.setOnApplyWindowInsetsListener { _, ins ->
			if (Build.VERSION.SDK_INT >= 30) {
				val i = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
				controls.setPadding(i.left, 0, i.right, i.bottom)
			} else @Suppress("DEPRECATION") controls.setPadding(ins.systemWindowInsetLeft, 0,
				ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
			ins
		}
		@Suppress("DEPRECATION")
		if (Build.VERSION.SDK_INT < 35) {
			window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
			window.statusBarColor = Color.TRANSPARENT
			window.navigationBarColor = Color.TRANSPARENT
		}
	}

	private fun text(size: Float): TextView {
		val t = TextView(this)
		t.textSize = size
		t.setTextColor(Color.WHITE)
		t.setShadowLayer(4 * d, 0f, 0f, Color.BLACK)
		t.setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
		return t
	}

	private fun timeLabel(): TextView {
		val t = text(14f)
		t.gravity = Gravity.CENTER
		t.text = Times.format(0)
		t.setOnClickListener { goToTime() }
		return t
	}

	private fun setupBar() {
		bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
			override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
				if (!fromUser) return
				now.text = Times.format(value)
				if (!dragging) seek(value) // keyboard or accessibility
			}
			override fun onStartTrackingTouch(s: SeekBar) { dragging = true; ui.removeCallbacks(hideControls) }
			override fun onStopTrackingTouch(s: SeekBar) {
				dragging = false
				if (!held) seek(s.progress)
				scheduleHide()
			}
		})

		val slop = ViewConfiguration.get(this).scaledTouchSlop
		var downX = 0f
		var downY = 0f
		val longPress = Runnable {
			held = true
			val t = android.os.SystemClock.uptimeMillis()
			val cancel = MotionEvent.obtain(t, t, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
			bar.onTouchEvent(cancel)
			cancel.recycle()
			bar.progress = current() // the touch must not move the video
			bar.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
			goToTime()
		}
		bar.setOnTouchListener { _, e ->
			when (e.actionMasked) {
				MotionEvent.ACTION_DOWN -> {
					held = false
					downX = e.x
					downY = e.y
					ui.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
				}
				MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) ui.removeCallbacks(longPress)
				MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> ui.removeCallbacks(longPress)
			}
			held // once held, the bar gets nothing else
		}
	}

	private fun gestures(area: View) = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
		override fun onDown(e: MotionEvent) = true

		override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
			if (controls.visibility == View.VISIBLE) controls.visibility = View.GONE else showControls()
			return true
		}

		override fun onDoubleTap(e: MotionEvent): Boolean {
			val seconds = Prefs.sp(this@PlayerActivity).getInt(PlayerPrefs.SKIP, PlayerPrefs.DEFAULT_SKIP)
			skip(if (e.x < area.width / 2f) -seconds else seconds)
			return true
		}

		// sideways: previous / next, up: close
		override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
			val from = e1 ?: return false
			val dx = e2.x - from.x
			val dy = e2.y - from.y
			if (abs(dx) > abs(dy) && abs(dx) > area.width / 5f) go(index + if (dx < 0) 1 else -1)
			else if (dy < -area.height / 5f && abs(dy) > abs(dx)) {
				finish()
				@Suppress("DEPRECATION") overridePendingTransition(0, android.R.anim.fade_out)
			}
			return true
		}
	})

	private val hideControls = Runnable { if (mp != null && playWhenReady && !broken) controls.visibility = View.GONE }

	private fun showControls() {
		controls.visibility = View.VISIBLE
		tick.run()
		scheduleHide()
	}

	private fun scheduleHide() {
		ui.removeCallbacks(hideControls)
		ui.postDelayed(hideControls, HIDE_MS)
	}

	private val hideHint = Runnable { hint.visibility = View.GONE }

	private val tick = object : Runnable {
		override fun run() {
			ui.removeCallbacks(this)
			if (!dragging) {
				val p = current()
				bar.progress = p
				now.text = Times.format(p)
			}
			if (prepared && playWhenReady) ui.postDelayed(this, 250)
		}
	}

	private fun updatePlayButton() {
		playButton.icon(if (playWhenReady) "pause" else "play", Color.WHITE)
		playButton.contentDescription = getString(if (playWhenReady) R.string.pause else R.string.play)
		if (playWhenReady) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
		else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
	}

	// playback //

	private fun open() {
		release()
		val item = cur ?: return
		val uri = item.uri ?: Uri.fromFile(java.io.File(item.path))
		broken = false
		message.visibility = View.GONE
		bar.max = 0
		total.text = Times.format(0)
		val m = MediaPlayer()
		mp = m
		m.setOnPreparedListener {
			prepared = true
			bar.max = maxOf(0, it.duration)
			total.text = Times.format(it.duration)
			if (position > 0) seek(position) else seek(0) // also draws the first frame
			fitVideo()
			if (playWhenReady) play() else tick.run()
		}
		m.setOnVideoSizeChangedListener { _, _, _ -> fitVideo() }
		m.setOnSeekCompleteListener { seekTarget = -1; tick.run() }
		m.setOnCompletionListener {
			playWhenReady = false
			updatePlayButton()
			showControls()
		}
		m.setOnErrorListener { _, _, _ -> fail(); true }
		try {
			m.setDataSource(this, uri)
			surface?.let { m.setDisplay(it) }
			m.prepareAsync()
		} catch (_: Exception) { fail() }
		updatePlayButton()
		showControls()
	}

	private fun fail() {
		release()
		broken = true
		playWhenReady = false
		message.visibility = View.VISIBLE
		controls.visibility = View.VISIBLE
		updatePlayButton()
	}

	private fun release() {
		prepared = false
		seekTarget = -1
		mp?.release()
		mp = null
		@Suppress("DEPRECATION") audio.abandonAudioFocus(focus)
	}

	private fun current(): Int {
		val m = mp
		return when {
			m == null || !prepared -> position
			seekTarget >= 0 -> seekTarget
			else -> m.currentPosition
		}
	}

	private fun play() {
		playWhenReady = true
		val m = mp
		if (m != null && prepared) {
			@Suppress("DEPRECATION") audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
			m.start()
			applySpeed()
			tick.run()
			scheduleHide()
		}
		updatePlayButton()
	}

	private fun pause() {
		playWhenReady = false
		val m = mp
		if (m != null && prepared) {
			if (m.isPlaying) m.pause()
			position = current()
		}
		if (!isDestroyed && items.isNotEmpty()) updatePlayButton()
	}

	private fun toggle() {
		if (broken) return
		if (playWhenReady) pause() else play()
	}

	// setting a speed starts a paused player, so only while playing
	private fun applySpeed() {
		if (Build.VERSION.SDK_INT < 23) return
		val m = mp ?: return
		if (!prepared || !m.isPlaying) return
		try { m.playbackParams = m.playbackParams.setSpeed(speed) }
		catch (_: Exception) { speed = 1f; Toast.makeText(this, R.string.failed, Toast.LENGTH_SHORT).show() }
	}

	private fun seek(ms: Int) {
		val m = mp ?: return
		if (!prepared) return
		val to = ms.coerceIn(0, maxOf(0, m.duration))
		seekTarget = to
		position = to
		if (Build.VERSION.SDK_INT >= 26) m.seekTo(to.toLong(), MediaPlayer.SEEK_CLOSEST) else m.seekTo(to)
		bar.progress = to
		now.text = Times.format(to)
	}

	private fun skip(seconds: Int) {
		if (!prepared) return
		seek((current() + seconds * 1000L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
		hint.text = if (seconds < 0) "« ${-seconds} s" else "$seconds s »"
		hint.visibility = View.VISIBLE
		ui.removeCallbacks(hideHint)
		ui.postDelayed(hideHint, 700)
	}

	private fun go(i: Int) {
		if (i !in items.indices) return
		index = i
		position = 0
		playWhenReady = true
		open()
	}

	private fun fitVideo() {
		val m = mp ?: return
		if (!prepared) return
		val vw = m.videoWidth
		val vh = m.videoHeight
		if (vw <= 0 || vh <= 0 || root.width == 0) return
		val s = minOf(root.width.toFloat() / vw, root.height.toFloat() / vh)
		video.layoutParams = FrameLayout.LayoutParams((vw * s).toInt(), (vh * s).toInt(), Gravity.CENTER)
	}

	override fun surfaceCreated(holder: SurfaceHolder) {
		surface = holder
		val m = mp ?: return
		m.setDisplay(holder)
		if (prepared && !playWhenReady) seek(current()) // redraw the paused frame
	}

	override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {}

	override fun surfaceDestroyed(holder: SurfaceHolder) {
		surface = null
		mp?.setDisplay(null)
	}

	// actions //

	private fun goToTime() {
		val m = mp ?: return
		if (!prepared || m.duration <= 0) return
		PlayerDialogs.goToTime(this, current(), m.duration) { seek(it) }
	}

	private fun chooseSpeed() {
		val labels = SPEEDS.map { if (it == it.toInt().toFloat()) "${it.toInt()}×" else "$it×" }.toTypedArray()
		AlertDialog.Builder(this).setTitle(R.string.speed)
			.setSingleChoiceItems(labels, SPEEDS.indexOfFirst { it == speed }) { dialog, i ->
				speed = SPEEDS[i]
				applySpeed()
				dialog.dismiss()
			}.show()
	}

	private fun edit() {
		val item = cur ?: return
		val i = Apps.editIntent(item) ?: return Apps.unavailable(this)
		start(Intent.createChooser(i, getString(R.string.edit)))
	}

	private fun start(i: Intent) {
		try { startActivity(i) }
		catch (_: Exception) { Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show() }
	}

	// another app may refuse the URI that was given to us
	private fun openElsewhere() {
		val item = cur ?: return
		val v = Apps.viewIntent(item) ?: return Apps.unavailable(this)
		try { Apps.launch(this, PlayerPrefs.APP_FALLBACK, v) }
		catch (_: Exception) { Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show() }
	}

	private fun openWith() {
		val item = cur ?: return
		val v = Apps.viewIntent(item) ?: return Apps.unavailable(this)
		val chooser = Intent.createChooser(v, getString(R.string.open_with))
		if (Build.VERSION.SDK_INT >= 24) {
			chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, PlayerActivity::class.java)))
		}
		start(chooser)
	}

	private fun properties() {
		val item = cur ?: return
		val length = mp?.takeIf { prepared }?.let { Times.format(it.duration) } ?: "?"
		val line = getString(R.string.p_length) + ": " + length
		if (!external) { Dialogs.properties(this, item, line); return }
		// a bare URI has no folder or date
		val text = getString(R.string.p_name) + ": " + item.name + "\n" +
			getString(R.string.p_size) + ": " + Formatter.formatFileSize(this, item.size(this)) + "\n" +
			getString(R.string.p_type) + ": " + (intent.type ?: item.mime) + "\n" + line
		AlertDialog.Builder(this).setTitle(R.string.properties).setMessage(text).setPositiveButton(android.R.string.ok, null).show()
	}

	private fun displayName(u: Uri): String {
		if (u.scheme == "content") {
			try {
				contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
					if (c.moveToFirst()) c.getString(0)?.let { return it }
				}
			} catch (_: Exception) { /* use the URI */ }
		}
		return u.lastPathSegment?.substringAfterLast('/') ?: "video"
	}

	private fun remove(item: Item) {
		val i = items.indexOf(item)
		if (i < 0) return
		items.removeAt(i)
		if (items.isEmpty()) { finish(); return }
		if (i < index) { index--; return }
		if (i == index) {
			index = minOf(index, items.size - 1)
			position = 0
			playWhenReady = false
			open()
		}
	}

	private fun showMenu() {
		ui.removeCallbacks(hideControls)
		val pm = PopupMenu(this, more)
		val entries = if (external) listOf(R.string.properties, R.string.share, R.string.open_with, R.string.settings)
		else listOf(R.string.properties, R.string.rename, R.string.delete, R.string.share, R.string.copy_to,
			R.string.move_to, R.string.open_with, R.string.settings)
		for (r in entries) pm.menu.add(0, r, 0, r)
		pm.setOnMenuItemClickListener { m ->
			val it = cur ?: return@setOnMenuItemClickListener true
			when (m.itemId) {
				R.string.properties -> properties()
				R.string.rename -> Dialogs.input(this, R.string.rename, it.name) { n ->
					ops.rename(it, n) { ok ->
						Toast.makeText(this, if (ok) R.string.renamed else R.string.failed, Toast.LENGTH_SHORT).show()
					}
				}
				R.string.delete -> confirmDeleteOne(this, ops, it) { if (!isFinishing) remove(it) }
				R.string.share -> try { Apps.share(this, listOf(it)) }
				catch (_: Exception) { Toast.makeText(this, R.string.failed, Toast.LENGTH_SHORT).show() }
				R.string.copy_to -> PlayerDialogs.pickVideoFolder(this, false) { d -> ops.transfer(listOf(it), d, false) { } }
				R.string.move_to -> PlayerDialogs.pickVideoFolder(this, true) { d ->
					ops.transfer(listOf(it), d, true) { if (!isFinishing) remove(it) }
				}
				R.string.open_with -> openWith()
				R.string.settings -> startActivity(Intent(this, PlayerSettingsActivity::class.java))
			}
			true
		}
		pm.show()
	}

	// file:// links are read by path, so they need the storage permission
	private fun askFilePermission() {
		if (Build.VERSION.SDK_INT < 23) return
		val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
		if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(p), 2)
	}

	override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, res: IntArray) {
		if (res.firstOrNull() == PackageManager.PERMISSION_GRANTED) { playWhenReady = true; open() }
	}

	@Deprecated("Platform API")
	override fun onActivityResult(req: Int, res: Int, data: Intent?) {
		@Suppress("DEPRECATION") super.onActivityResult(req, res, data)
		ops.onResult(req, res)
	}
}
