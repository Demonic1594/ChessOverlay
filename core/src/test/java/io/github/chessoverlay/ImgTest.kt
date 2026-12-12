package io.github.chessoverlay

import io.github.chessoverlay.vision.Img
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

/**
 * The pictures the locator and the reader are given are made as Pillow
 * makes them (VisionTest holds them against Pillow's own output). This is
 * about the work it takes: the screen (23 MB as the square the locator was
 * taught on, on a phone) is never made, and no picture is turned round.
 */
class ImgTest {
    private fun random(w: Int, h: Int, seed: Long) = Img(w, h).also { img ->
        val rng = Random(seed)
        for (i in img.px.indices) img.px[i] = rng.nextInt() and 0xFFFFFF
    }

    private fun transpose(img: Img): Img = Img(img.h, img.w).also { out ->
        for (y in 0 until img.h) for (x in 0 until img.w) out.px[x * img.h + y] = img.px[y * img.w + x]
    }

    /** `letterbox` against the square it does not make: the same pixels, to the last bit. */
    @Test
    fun theLetterboxIsTheSquareItDoesNotMake() {
        val shapes = listOf(1 to 1, 1 to 7, 7 to 1, 1 to 320, 320 to 1, 3 to 333, 17 to 251, 64 to 65, 100 to 99,
            131 to 97, 240 to 135, 151 to 300, 400 to 1080, 1080 to 400, 331 to 777, 777 to 331)
        for ((w, h) in shapes) {
            val img = random(w, h, w * 31L + h)
            for (size in listOf(1, 64, 97, 256, 320)) {
                val want = img.padSquare(maxOf(w, h)).resize(size, size)
                val got = img.letterbox(size)
                assertEquals(size, got.w)
                assertEquals(size, got.h)
                assertArrayEquals("$w x $h to $size", want.px, got.px)
            }
        }
    }

    /** A resize is a horizontal pass and then a vertical one; the vertical one is the horizontal one on the picture turned round. */
    @Test
    fun theVerticalPassIsTheHorizontalOneTurnedRound() {
        val img = random(50, 70, 5)
        for (rows in listOf(1, 7, 33, 70, 140)) {
            // The turned picture's width is what becomes the height; its height stays, so this is one pass.
            val turned = transpose(img).resize(rows, img.w)
            assertArrayEquals("to $rows rows", transpose(turned).px, img.resize(img.w, rows).px)
        }
    }
}
