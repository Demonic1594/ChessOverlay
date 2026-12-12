package io.github.chessoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class DebugLogTest {
    @Test fun aMessageThatKeepsComingIsWrittenOnceAndCounted() {
        val dir = createTempDirectory("log").toFile()
        try {
            DebugLog.init(dir)
            DebugLog.i("T", "board changed")
            repeat(40) { DebugLog.e("Overlay", "auto failed: boom") }
            DebugLog.i("T", "read")
            val dump = DebugLog.dump()
            assertEquals(1, Regex("boom").findAll(dump).count())
            assertTrue(dump, "(again, 39 times)" in dump)
            // The file holds the same lines.
            assertEquals(dump, File(dir, "debug.log").readText())
            // A message still being repeated is counted when the log is read.
            repeat(2) { DebugLog.w("T", "once more") }
            assertTrue(DebugLog.dump().endsWith("W/T: once more\n  (again, 1 times)\n"))
            DebugLog.clear()
            assertEquals("", DebugLog.dump())
            assertFalse(File(dir, "debug.log").exists())
            // Different messages are not held back.
            DebugLog.i("T", "a"); DebugLog.i("T", "b"); DebugLog.i("T", "a")
            assertEquals(listOf("I/T: a", "I/T: b", "I/T: a"),
                DebugLog.dump().lines().filter { it.isNotBlank() }.map { it.split(" ").drop(2).joinToString(" ") })
        } finally {
            dir.deleteRecursively()
        }
    }

    /** An overlay left on for hours writes more than one file's worth: the log is turned over meanwhile, and both halves are still copied. */
    @Test fun theFileIsTurnedOverWhileTheOverlayRuns() {
        val dir = createTempDirectory("log2").toFile()
        try {
            DebugLog.init(dir)
            DebugLog.clear()
            var i = 0
            // Well past the half megabyte a file may hold, in messages that differ (so none is held back as a repeat).
            while (File(dir, "debug.log.1").exists().not() && i < 40_000) DebugLog.i("T", "line ${i++} ${"x".repeat(120)}")
            assertTrue("turned over after $i lines", File(dir, "debug.log.1").exists())
            val old = File(dir, "debug.log.1").length()
            val now = File(dir, "debug.log").length()
            // The size is looked at only every so many lines, so the file may be that much past its size when it is turned over.
            assertTrue("the previous file is the larger part: $old and $now", old > 400_000 && old <= 512 * 1024 + 45_000 && now < 45_000)
            val dump = DebugLog.dump()
            assertTrue("the dump keeps the last lines", "line ${i - 1} " in dump)
            assertTrue("and no more than its ${200_000} characters", dump.length <= 200_000)
            assertTrue("the previous file starts where the log did", File(dir, "debug.log.1").readLines().first().endsWith("I/T: line 0 " + "x".repeat(120)))
        } finally {
            DebugLog.clear()
            dir.deleteRecursively()
        }
    }
}
