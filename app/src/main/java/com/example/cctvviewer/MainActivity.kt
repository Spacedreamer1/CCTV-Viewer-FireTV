package com.example.cctvviewer

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.abs

class MainActivity : AppCompatActivity() {
    private lateinit var libVlc: LibVLC
    private val mediaPlayers = mutableListOf<MediaPlayer>()
    private val videoLayouts = mutableListOf<VLCVideoLayout>()
    private val containers = mutableListOf<FrameLayout>()
    private val statusLabels = mutableListOf<TextView>()
    private val motionBadges = mutableListOf<TextView>()
    private val prevFrames = arrayOfNulls<IntArray>(4)
    private val motionActive = BooleanArray(4)
    private var focusedIndex: Int? = null

    private val dvrIp = "192.168.1.100"
    private val user = "YOUR_USER"
    private val pass = "YOUR_PASSWORD"

    private val handler = Handler(Looper.getMainLooper())
    private val sampleWidth = 64
    private val sampleHeight = 36

    private val motionChecker = object : Runnable {
        override fun run() {
            for (i in 0 until 4) {
                if (focusedIndex != null && focusedIndex != i) continue
                if (mediaPlayers[i].isPlaying) {
                    checkChannelMotion(i)
                }
            }
            handler.postDelayed(this, 600)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        libVlc = LibVLC(this, arrayListOf(
            "--rtsp-tcp",
            "--network-caching=350",
            "--no-audio"
        ))

        val grid = GridLayout(this).apply {
            rowCount = 2
            columnCount = 2
            setBackgroundColor(0xFF0B0D10.toInt())
        }

        for (i in 0 until 4) {
            val channel = i + 1
            val statusLabel = TextView(this).apply {
                text = "CAM 0$channel: Connecting..."
                setTextColor(Color.WHITE)
                setBackgroundColor(0xAA000000.toInt())
                setPadding(12, 6, 12, 6)
                textSize = 13f
            }
            statusLabels.add(statusLabel)

            val motionBadge = TextView(this).apply {
                text = "? MOTION"
                setTextColor(Color.WHITE)
                setBackgroundColor(0xDDDC2626.toInt())
                setPadding(14, 6, 14, 6)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                visibility = View.GONE
            }
            motionBadges.add(motionBadge)

            val videoLayout = VLCVideoLayout(this)
            videoLayouts.add(videoLayout)

            val player = MediaPlayer(libVlc).apply {
                attachViews(videoLayout, null, false, false)
                videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                setEventListener { event ->
                    runOnUiThread {
                        when (event.type) {
                            MediaPlayer.Event.Playing -> {
                                videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                                statusLabel.visibility = View.GONE
                            }
                            MediaPlayer.Event.EncounteredError -> {
                                statusLabel.visibility = View.VISIBLE
                                statusLabel.text = "CAM 0$channel: Reconnecting..."
                                statusLabel.setTextColor(0xFFFF6B6B.toInt())
                            }
                        }
                    }
                }
            }
            mediaPlayers.add(player)

            val container = FrameLayout(this).apply {
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(4, 4, 4, 4)
                addView(videoLayout, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ))
                addView(statusLabel, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START
                ))
                addView(motionBadge, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ))
                setOnFocusChangeListener { v, _ -> updateBorder(i, v) }
                setOnClickListener { toggleFullscreen(i) }
            }

            val params = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply { width = 0; height = 0 }

            containers.add(container)
            grid.addView(container, params)
            playStream(i, "sub")
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (focusedIndex != null) {
                    exitFullscreen()
                } else {
                    finish()
                }
            }
        })

        setContentView(grid)
        containers.firstOrNull()?.requestFocus()
        handler.postDelayed(motionChecker, 2500)
    }

    private fun findSurfaceView(group: ViewGroup): SurfaceView? {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is SurfaceView && child.holder.surface.isValid) return child
            if (child is ViewGroup) {
                val found = findSurfaceView(child)
                if (found != null) return found
            }
        }
        return null
    }

    private fun checkChannelMotion(index: Int) {
        val surfaceView = findSurfaceView(videoLayouts[index]) ?: return
        if (surfaceView.width <= 0 || surfaceView.height <= 0) return

        val bitmap = Bitmap.createBitmap(sampleWidth, sampleHeight, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(surfaceView, bitmap, { result ->
                if (result == PixelCopy.SUCCESS) {
                    val pixels = IntArray(sampleWidth * sampleHeight)
                    bitmap.getPixels(pixels, 0, sampleWidth, 0, 0, sampleWidth, sampleHeight)

                    val luma = IntArray(pixels.size) { p ->
                        val c = pixels[p]
                        (((c shr 16) and 0xFF) * 3 + ((c shr 8) and 0xFF) * 6 + (c and 0xFF)) / 10
                    }

                    val prev = prevFrames[index]
                    if (prev != null) {
                        var changedPixels = 0
                        // Ignore top 15% and bottom 15% so DVR timestamp/camera text doesn't trigger false motion
                        val startRow = (sampleHeight * 0.16).toInt()
                        val endRow = (sampleHeight * 0.84).toInt()
                        for (y in startRow until endRow) {
                            for (x in 0 until sampleWidth) {
                                val idx = y * sampleWidth + x
                                if (abs(luma[idx] - prev[idx]) > 28) {
                                    changedPixels++
                                }
                            }
                        }
                        val totalChecked = (endRow - startRow) * sampleWidth
                        val ratio = changedPixels.toFloat() / totalChecked
                        val detected = ratio > 0.035f

                        if (detected != motionActive[index]) {
                            motionActive[index] = detected
                            motionBadges[index].visibility = if (detected) View.VISIBLE else View.GONE
                            updateBorder(index, containers[index])
                        }
                    }
                    prevFrames[index] = luma
                }
                bitmap.recycle()
            }, handler)
        } catch (_: Exception) {
            bitmap.recycle()
        }
    }

    private fun updateBorder(index: Int, view: View) {
        val color = when {
            motionActive[index] -> 0xFFEF4444.toInt()
            view.hasFocus() && focusedIndex == null -> 0xFF3B82F6.toInt()
            else -> 0xFF1F242D.toInt()
        }
        view.setBackgroundColor(color)
    }

    private fun playStream(index: Int, streamType: String) {
        val channel = index + 1
        prevFrames[index] = null
        motionActive[index] = false
        motionBadges[index].visibility = View.GONE

        val player = mediaPlayers[index]
        val label = statusLabels[index]
        label.visibility = View.VISIBLE
        label.setTextColor(Color.WHITE)
        label.text = if (streamType == "main") "CAM 0$channel • Loading HD..." else "CAM 0$channel: Connecting..."

        player.stop()
        val rtspUrl = "rtsp://$user:$pass@$dvrIp:554/chID=$channel&streamType=$streamType"
        val media = Media(libVlc, Uri.parse(rtspUrl)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":rtsp-tcp")
            addOption(":network-caching=350")
        }
        player.media = media
        media.release()
        player.play()
    }

    private fun toggleFullscreen(index: Int) {
        if (focusedIndex == index) {
            exitFullscreen()
        } else {
            focusedIndex = index
            containers.forEachIndexed { i, view ->
                if (i == index) {
                    view.visibility = View.VISIBLE
                    view.requestFocus()
                    updateBorder(i, view)
                } else {
                    mediaPlayers[i].stop()
                    view.visibility = View.GONE
                }
            }
            playStream(index, "main")
        }
    }

    private fun exitFullscreen() {
        val prevIndex = focusedIndex ?: return
        focusedIndex = null
        containers.forEachIndexed { i, view ->
            view.visibility = View.VISIBLE
            playStream(i, "sub")
        }
        containers[prevIndex].requestFocus()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(motionChecker)
        mediaPlayers.forEach {
            it.stop()
            it.detachViews()
            it.release()
        }
        libVlc.release()
    }
}

