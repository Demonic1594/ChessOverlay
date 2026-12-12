package io.github.chessoverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.services.storage.TestStorage
import io.github.chessoverlay.chess.Board
import io.github.chessoverlay.engine.AnalysisUpdate
import io.github.chessoverlay.engine.EngineHost
import io.github.chessoverlay.engine.EngineRegistry
import io.github.chessoverlay.engine.PvLine
import io.github.chessoverlay.overlay.Analyst
import io.github.chessoverlay.overlay.BoardStyle
import io.github.chessoverlay.overlay.CardButton
import io.github.chessoverlay.overlay.CardControls
import io.github.chessoverlay.overlay.CardStyle
import io.github.chessoverlay.overlay.CardView
import io.github.chessoverlay.overlay.DrawView
import io.github.chessoverlay.overlay.MoveMark
import io.github.chessoverlay.overlay.OverlayService
import io.github.chessoverlay.overlay.OverlayState
import io.github.chessoverlay.vision.Img
import io.github.chessoverlay.vision.Recognizer
import io.github.chessoverlay.vision.Tuner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * Runs on a device or emulator (CI: an x86_64 emulator with an x86_64 build
 * of Smotherfish bundled). Recognition tests need the models pushed to
 * /data/local/tmp/models (the workflow does that).
 */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val models = File("/data/local/tmp/models")
    /** The test APK's own context: its assets hold the test images. */
    private val testCtx: Context = InstrumentationRegistry.getInstrumentation().context
    private val storage = TestStorage()

    private fun image(name: String): Img {
        val names = testCtx.assets.list("vision")?.toList() ?: emptyList()
        val bytes = when {
            "$name.rgb.gz" in names -> GZIPInputStream(testCtx.assets.open("vision/$name.rgb.gz")).readBytes()
            "$name.rgb" in names -> testCtx.assets.open("vision/$name.rgb").readBytes()
            else -> throw java.io.FileNotFoundException("vision/$name.rgb(.gz) not in assets: $names")
        }
        val nl = bytes.indexOf('\n'.code.toByte())
        val (w, h) = String(bytes, 0, nl).split(' ').map { it.toInt() }
        val img = Img(w, h)
        for (i in 0 until w * h) {
            val o = nl + 1 + 3 * i
            img.px[i] = ((bytes[o].toInt() and 0xff) shl 16) or ((bytes[o + 1].toInt() and 0xff) shl 8) or (bytes[o + 2].toInt() and 0xff)
        }
        return img
    }

    @Test fun mainScreenStarts() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.onActivity { a -> assertTrue("main screen finished at once", !a.isFinishing) }
            Thread.sleep(1500)   // engines listed in the background
            s.onActivity { a -> saveWholePage(a.findViewById(R.id.content), a.window.decorView.width, "main.png") }
        }
    }

    /** The Positions card with a position and two kept ones. The overlay needs a screen to capture, so the position is put where it leaves its last one. */
    @Test fun positionsCard() {
        val p = Analyst.Position("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3", true, 3, "+0.4", 24,
            "3. Bb5 a6 4. Ba4 Nf6", game = "[Event \"ChessOverlay\"]\n[Site \"Read from the screen\"]\n[Date \"2026.11.24\"]\n" +
                "[Round \"-\"]\n[White \"?\"]\n[Black \"?\"]\n[Result \"*\"]\n\n1. e4 e5 2. Nf3 Nc6 *\n",
            gameMoves = "1. e4 e5 2. Nf3 Nc6", accuracy = "White 93% · Black 97% (2 and 2 moves graded)")
        OverlayService.lastPosition = p
        KeptPositions.clear(ctx)
        KeptPositions.add(ctx, p)
        KeptPositions.add(ctx, Analyst.Position("8/8/6R1/3P4/1kP1N3/pP5P/P2B2P1/5K2 b - - 0 1", false, null, "M3", 30, "1... Kb4 2. Bd2#"))
        try {
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                Thread.sleep(1200)
                s.onActivity { a -> saveWholePage(a.findViewById(R.id.content), a.window.decorView.width, "positions.png") }
            }
        } finally {
            KeptPositions.clear(ctx)
            OverlayService.lastPosition = null
        }
    }

    @Test fun engineOptionsScreen() {
        val engine = EngineRegistry(ctx).bundled().firstOrNull()
        assumeTrue("no bundled engine for this ABI", engine != null)
        val intent = android.content.Intent(ctx, EngineOptionsActivity::class.java).putExtra("engine", engine!!.id)
        ActivityScenario.launch<EngineOptionsActivity>(intent).use { s ->
            val t0 = System.currentTimeMillis()
            var ready = false
            while (!ready && System.currentTimeMillis() - t0 < 30_000) {
                Thread.sleep(300)
                s.onActivity { a -> ready = a.findViewById<android.view.ViewGroup>(R.id.groups).childCount > 0 }
            }
            assertTrue("engine options did not load", ready)
            s.onActivity { a -> saveWholePage(a.findViewById(R.id.content), a.window.decorView.width, "engine_options.png") }
        }
    }

    /** The whole scrolling page, not only what fits on the screen, as a PNG for review. */
    private fun saveWholePage(content: View, width: Int, name: String) {
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)
        val bmp = Bitmap.createBitmap(content.measuredWidth, content.measuredHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(0x0F, 0x11, 0x13))
        content.draw(c)
        storage.openOutputFile(name).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * The app icon as a launcher shows it (in a round mask, on a light and on a
     * dark wallpaper), its foreground on its own, the monochrome layer as themed
     * icons use it, and the status bar's icon: PNGs for review. The shapes are
     * made by tools/icon.py; this shows what Android makes of them.
     */
    @Test fun appIconRenders() {
        val icon = ctx.getDrawable(R.mipmap.ic_launcher)
        assertTrue("the launcher icon is not an adaptive icon", icon is android.graphics.drawable.AdaptiveIconDrawable)
        val adaptive = icon as android.graphics.drawable.AdaptiveIconDrawable
        icon.setBounds(0, 0, 432, 432)
        // The system's own mask is applied by the drawable; for the monochrome layer, drawn by hand below, a circle of the size a launcher's mask has stands in.
        val circle = android.graphics.Path().apply { addCircle(216f, 216f, 216f, android.graphics.Path.Direction.CW) }
        fun png(name: String, size: Int, wallpaper: Int, draw: (Canvas) -> Unit) {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(wallpaper)
            draw(c)
            storage.openOutputFile(name).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        for ((name, paper) in listOf("icon.png" to Color.rgb(0xE9, 0xEC, 0xEF), "icon_dark.png" to Color.rgb(0x17, 0x1A, 0x1F))) {
            png(name, 432, paper) { icon.draw(it) }
        }
        // The foreground alone: the whole 108 x 108 it is drawn on.
        png("icon_layer.png", 540, Color.rgb(0x1B, 0x24, 0x33)) { c ->
            c.translate(54f, 54f)
            adaptive.foreground.draw(c)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val mono = adaptive.monochrome
            assertTrue("no monochrome layer (themed icons)", mono != null)
            mono!!.setTint(0xFF2A3340.toInt())
            mono.setTintMode(android.graphics.PorterDuff.Mode.SRC_IN)
            png("icon_themed.png", 432, Color.rgb(0xE3, 0xE7, 0xED)) { c ->
                c.save()
                c.clipPath(circle)
                mono.draw(c)
                c.restore()
            }
        }
        png("notification_icon.png", 384, Color.rgb(0x1A, 0x1D, 0x23)) { c ->
            val small = ctx.getDrawable(R.drawable.ic_stat_overlay)!!
            small.setBounds(48, 48, 336, 336)
            small.draw(c)
        }
    }

    @Test fun bundledEngineAnalysesOnAndroid() {
        val reg = EngineRegistry(ctx)
        val engine = reg.bundled().firstOrNull()
        assumeTrue("no bundled engine for this ABI", engine != null)
        val done = CountDownLatch(1)
        var last: AnalysisUpdate? = null
        val statuses = mutableListOf<String>()
        EngineHost(engine!!.file, reg.workDir, emptyMap(), onUpdate = { u ->
            last = u
            if (u.finished) done.countDown()
        }, onStatus = { statuses.add(it) }).use { host ->
            host.analyse("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", 3, 2000)
            assertTrue("no result; statuses $statuses; log:\n${DebugLog.dump().takeLast(2000)}", done.await(30, TimeUnit.SECONDS))
        }
        val lines = last!!.lines
        assertEquals(3, lines.size)
        assertTrue(lines.all { it.depth > 5 && it.pv.isNotEmpty() })
    }

    @Test fun recognitionAndAnalysisOnAndroid() {
        assumeTrue("models not pushed to $models", File(models, "board.onnx").exists())
        val reg = EngineRegistry(ctx)
        val engine = reg.bundled().firstOrNull()
        assumeTrue("no bundled engine for this ABI", engine != null)
        Recognizer(File(models, "board.onnx"), File(models, "locator.onnx")).use { rec ->
            val t0 = System.currentTimeMillis()
            val r = rec.recognise(image("screen1"))
            val ms = System.currentTimeMillis() - t0
            DebugLog.i("DeviceTest", "recognition took $ms ms")
            assertEquals("8/8/8/4p1K1/2k1P3/8/8/8", r.placement)

            // The whole pipeline: screen image -> Analyst -> engine lines.
            val got = CountDownLatch(1)
            var state: OverlayState? = null
            lateinit var a: Analyst
            EngineHost(engine!!.file, reg.workDir, emptyMap(), onUpdate = { a.onEngine(it) }, onStatus = {}).use { host ->
                a = Analyst(rec, host) { s ->
                    state = s
                    if (s.lines.isNotEmpty() && s.lines[0].depth >= 10) got.countDown()
                }.apply { thinkMs = 3000 }
                assertEquals(io.github.chessoverlay.overlay.Look.NEW, a.look(image("screen1"), auto = false, forceLocate = true))
                assertTrue("no engine lines; state $state", got.await(30, TimeUnit.SECONDS))
            }
            storage.openOutputFile("timing.txt").use { it.write("recognition $ms ms\n".toByteArray()) }
        }
    }

    /**
     * The tuner on Android's ONNX Runtime, which has XNNPACK and NNAPI: every
     * way that runs reads the sample as the default does, and the way it keeps
     * reads it right. The table is written out (tuning.txt).
     */
    @Test fun recognizerIsMeasuredOnAndroid() {
        assumeTrue("models not pushed to $models", File(models, "board.onnx").exists())
        val result = Tuner.tune(File(models, "board.onnx"), File(models, "locator.onnx"), image("screen1"),
            Tuner.candidates(all = true), warmUps = 2, runs = 5)
        // The ways the overlay measures by itself all run.
        Tuner.tune(File(models, "board.onnx"), File(models, "locator.onnx"), image("screen1"), warmUps = 1, runs = 2).let {
            assertTrue(it.report(), it.timings.all { t -> t.usable })
        }
        DebugLog.i("DeviceTest", "recognition measured:\n${result.report()}")
        storage.openOutputFile("tuning.txt").use { it.write(result.report().toByteArray()) }
        assertEquals("8/8/8/4p1K1/2k1P3/8/8/8", result.reading.placement)
        for (t in result.timings) assertTrue("$t.mode: it ran but read differently", t.error != null || t.agreed == true)
        assertTrue("the default did not run", result.timings.any { it.mode == io.github.chessoverlay.vision.RecognizerMode.DEFAULT && it.usable })
        Recognizer(File(models, "board.onnx"), File(models, "locator.onnx"), result.chosen).use { rec ->
            assertEquals("8/8/8/4p1K1/2k1P3/8/8/8", rec.recognise(image("screen1")).placement)
        }
    }

    /** Renders the overlay for a known position into a PNG (pulled by CI for review). */
    @Test fun overlayRenders() {
        val b = Board.fromPlacement("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R")
        val size = 800
        val corners = listOf(floatArrayOf(40f, 300f), floatArrayOf(40f + size, 300f),
            floatArrayOf(40f + size, 300f + size), floatArrayOf(40f, 300f + size))
        val lines = listOf(
            PvLine(1, 22, 35, null, listOf("f1b5", "a7a6", "b5a4", "g8f6", "e1g1", "f8e7")),
            PvLine(2, 22, 28, null, listOf("d2d4", "e5d4", "f3d4", "g8f6")),
            PvLine(3, 22, 20, null, listOf("f1c4", "f8c5", "c2c3", "g8f6")),
        )
        val state = OverlayState(status = "Depth 22", corners = corners, board = b, whiteToMove = true,
            lines = lines, playedMove = "b8c6", lastMove = MoveMark(Board.squareOf("c6"), "✓", 0xFF2E9E44.toInt()))
        val bmp = Bitmap.createBitmap(880, 1800, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        // A plain board underneath so the drawing can be judged.
        val sq = size / 8f
        val paint = android.graphics.Paint()
        for (r in 0 until 8) for (f in 0 until 8) {
            paint.color = if ((r + f) % 2 == 0) Color.rgb(238, 216, 181) else Color.rgb(181, 136, 99)
            c.drawRect(40 + f * sq, 300 + r * sq, 40 + (f + 1) * sq, 300 + (r + 1) * sq, paint)
            val p = b[(7 - r) * 8 + f]
            if (p != '.') {
                paint.color = if (p.isUpperCase()) Color.WHITE else Color.BLACK
                paint.textSize = sq * 0.6f
                c.drawText(p.toString(), 40 + f * sq + sq * 0.3f, 300 + r * sq + sq * 0.7f, paint)
            }
        }
        val dp = ctx.resources.displayMetrics.density
        val v = DrawView(ctx) { BoardStyle(arrows = 2, pathPlies = 3, dp = dp) }
        v.state = state
        v.measure(View.MeasureSpec.makeMeasureSpec(880, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 880, 1800)
        v.draw(c)
        // The floating card above the board, drawn by the real view.
        val card = CardView(ctx, { CardStyle(dp = dp, lines = 3, arrows = 2) }, object : CardView.Listener {
            override fun onButton(b: CardButton) {}
            override fun onDrag(dx: Int, dy: Int, done: Boolean) {}
            override fun onFold(collapsed: Boolean) {}
            override fun onLongPress() {}
        })
        card.state = state
        card.controls = CardControls(auto = true)
        card.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        card.layout(0, 0, 800, card.measuredHeight)
        assertTrue("card has no height", card.measuredHeight > 0)
        c.save()
        c.translate(40f, 300f - card.measuredHeight - 8f)
        card.draw(c)
        c.restore()
        storage.openOutputFile("overlay.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
