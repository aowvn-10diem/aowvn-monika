package com.swordfish.libretrodroid

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Game chạy sớm trên luồng vẽ: không được khởi động hai lần, và không được chạy tiếp sau khi người chơi đã rời màn. */
class EarlyStartTest {
    private val start = EarlyStart()

    @Test fun runningGameIsNotRestartedByTheInterface() {
        assertTrue(start.begin(resumed = true))
        assertTrue(start.consume())
        assertFalse(start.leftBehind(resumed = true))
        assertFalse(start.consume()) // lần quay lại màn chơi sau đó khởi động như thường
    }

    @Test fun leavingBeforeTheInterfaceCatchesUpStopsTheGame() {
        start.begin(resumed = true)
        assertTrue(start.leftBehind(resumed = false))
        assertFalse(start.consume()) // quay lại thì phải khởi động lại thật
    }

    @Test fun hiddenScreenWaitsForTheInterface() {
        assertFalse(start.begin(resumed = false))
        assertFalse(start.leftBehind(resumed = false))
        assertFalse(start.consume())
    }
}
