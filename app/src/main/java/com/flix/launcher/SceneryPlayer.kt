package com.flix.launcher

import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View

/**
 * Plays the scenery clips with Android's own MediaPlayer. The decoding and network
 * buffering happen in the system media service rather than in Flix, which keeps
 * the launcher small (no ExoPlayer in the APK) and its memory low. Behaves like the
 * old player from the outside: a shuffled playlist that loops, skips broken clips,
 * reports the first frame and each new clip.
 */
class SceneryPlayer(
    private val view: SurfaceView,
    private val clips: List<AerialSource.Media>,
    var shuffle: Boolean,
    private val onFirstFrame: () -> Unit,
    private val onClip: (title: String?, auto: Boolean) -> Unit,
) : SurfaceHolder.Callback {
    private var mp: MediaPlayer? = null
    private var order: List<Int> = emptyList()
    private var index = -1
    private var wantPlay = false
    private var prepared = false
    private var failuresInARow = 0

    /** Set once released: a skip posted just before must not build a new, orphaned player. */
    private var released = false
    private val skip = Runnable { next(auto = false) }

    init {
        view.holder.addCallback(this)
        if (view.holder.surface?.isValid == true) start()
    }

    /*
     * start(), pause() and release() are calls into Android's media server that wait for it.
     * While a clip streams over https the server can be busy on a slow read for most of a
     * second, and on the main thread that froze the home screen on every move between the apps
     * and the movie rows (the clip pauses behind a backdrop). They run here instead, in order.
     */
    private val control = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun play() {
        wantPlay = true
        val p = mp ?: return
        if (prepared) control.execute { runCatching { if (wantPlay && !released) p.start() } }
    }

    fun pause() {
        wantPlay = false
        val p = mp ?: return
        if (prepared) control.execute { runCatching { if (!wantPlay && !released) p.pause() } }
    }

    fun release() {
        released = true
        view.removeCallbacks(skip)
        view.holder.removeCallback(this)
        val p = mp
        mp = null
        prepared = false
        p?.apply {
            setOnPreparedListener(null); setOnInfoListener(null)
            setOnCompletionListener(null); setOnErrorListener(null)
        }
        control.execute { runCatching { p?.release() } }
        control.shutdown()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (released) return
        if (mp == null) start() else mp?.setDisplay(holder)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = fitCrop()

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        runCatching { mp?.setDisplay(null) }
    }

    private fun start() {
        order = clips.indices.toList().let { if (shuffle) it.shuffled() else it }
        next(auto = false)
    }

    private fun next(auto: Boolean) {
        if (released || clips.isEmpty() || failuresInARow > clips.size) return
        index = (index + 1) % order.size
        if (index == 0 && shuffle && auto) order = order.shuffled()
        val clip = clips[order[index]]
        prepared = false
        val player = mp ?: MediaPlayer().also { mp = it }
        runCatching {
            player.reset()
            player.setDataSource(clip.uri)
            player.setDisplay(view.holder)
            player.setVolume(0f, 0f)
            player.setOnPreparedListener {
                if (released) return@setOnPreparedListener
                prepared = true
                failuresInARow = 0
                fitCrop()
                if (wantPlay) control.execute { runCatching { if (wantPlay && !released) it.start() } }
            }
            player.setOnInfoListener { _, what, _ ->
                if (!released && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) onFirstFrame()
                false
            }
            player.setOnCompletionListener { if (!released) next(auto = true) }
            player.setOnErrorListener { _, _, _ ->
                // Skip a clip that won't load rather than leaving the background frozen.
                failuresInARow++
                if (!released) view.post(skip)
                true
            }
            player.prepareAsync()
            onClip(clip.title, auto)
        }.onFailure {
            failuresInARow++
            if (!released) view.post(skip)
        }
    }

    /** Zooms the video to fill the screen without letterboxing, like the old "zoom" mode. */
    private fun fitCrop() {
        val p = mp ?: return
        val vw = runCatching { p.videoWidth }.getOrDefault(0)
        val vh = runCatching { p.videoHeight }.getOrDefault(0)
        val parent = view.parent as? View ?: return
        if (vw == 0 || vh == 0 || parent.width == 0) return
        val scale = maxOf(parent.width / vw.toFloat(), parent.height / vh.toFloat())
        val w = (vw * scale).toInt()
        val h = (vh * scale).toInt()
        val lp = view.layoutParams as android.widget.FrameLayout.LayoutParams
        if (lp.width == w && lp.height == h) return
        lp.width = w
        lp.height = h
        lp.gravity = android.view.Gravity.CENTER
        view.layoutParams = lp
    }
}
