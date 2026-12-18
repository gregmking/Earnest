package com.gregmking.earnest.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.regex.Pattern

/**
 * Records the code Earnest runs on its common paths (start-up, the tabs, adding and following a
 * show, playing an episode, Now Playing and Settings) as its baseline and startup profiles.
 *
 * Run with ./gradlew :app:generateReleaseBaselineProfile; the profiles land in
 * app/src/release/generated/baselineProfiles. The show comes from a public feed, so the device
 * needs the internet; search itself isn't used, as CI builds have no Podcast Index key.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    /** Opening the app into the New tab: the startup profile, and part of the baseline profile. */
    @Test
    fun startup() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        openApp()
    }

    /** Everyday use after start-up: the baseline profile only. */
    @Test
    fun journeys() = rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
        openApp()
        followAndPlay()
        browseTabs()
        nowPlaying()
        openSettings()
    }

    /** Starts the app and makes sure it ends up on the tabs, passing the welcome once. */
    private fun MacrobenchmarkScope.openApp() {
        device.executeShellCommand("pm grant $PACKAGE android.permission.POST_NOTIFICATIONS")
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.text(Pattern.compile("Find a show|Shows"))), 10_000)
        if (tap(By.text("Find a show"), timeout = 0)) {
            // The welcome opens search; leave it for the tabs.
            device.wait(Until.findObject(By.focused(true)), 5_000)
            device.pressBack() // the keyboard
            device.pressBack() // search
        }
        // Opening while an episode plays can show Now Playing over the tabs: close it first.
        if (!device.wait(Until.hasObject(By.text("Shows")), 5_000)) device.pressBack()
        expect(device.wait(Until.hasObject(By.text("Shows")), 10_000)) { "The tabs didn't open" }
    }

    /** Adds a show by its feed address, follows it, and plays its newest episode. */
    private fun MacrobenchmarkScope.followAndPlay() {
        if (!tap(By.text("Search podcasts"))) return
        device.wait(Until.findObject(By.focused(true)), 5_000)?.text = FEED
        if (!tap(By.text("Add this feed"), timeout = 10_000)) {
            device.pressBack()
            device.pressBack()
            return
        }
        // The show's page, once its feed is read.
        device.wait(Until.hasObject(By.text(Pattern.compile("Follow|Following"))), 30_000)
        tap(By.text("Follow"), timeout = 0)
        device.waitForIdle()
        flingList()
        tap(By.descStartsWith("Play"))
        device.wait(Until.hasObject(By.desc("Pause")), 15_000)
        device.pressBack() // the show
        device.waitForIdle()
        if (!device.hasObject(By.text("Shows"))) device.pressBack() // search
        device.wait(Until.hasObject(By.text("Shows")), 5_000)
    }

    private fun MacrobenchmarkScope.browseTabs() {
        for (tab in listOf("Shows", "History", "New")) {
            tap(By.text(tab))
            device.waitForIdle()
            flingList()
        }
    }

    /** Opens Now Playing from the mini player, and its speed sheet. */
    private fun MacrobenchmarkScope.nowPlaying() {
        // The mini player's pause button; tapping beside it opens Now Playing.
        val pause = device.wait(Until.findObject(By.desc(Pattern.compile("Pause|Resume"))), 5_000) ?: return
        try {
            pause.parent?.click() ?: return
        } catch (_: StaleObjectException) {
            return
        }
        if (!device.wait(Until.hasObject(By.desc("Close player")), 5_000)) return
        Thread.sleep(1_500) // a few seek bar and time updates
        if (tap(By.textEndsWith("×"))) {
            device.waitForIdle()
            device.pressBack() // the speed sheet
            device.waitForIdle()
        }
        device.pressBack() // Now Playing
        device.wait(Until.hasObject(By.text("Shows")), 5_000)
    }

    private fun MacrobenchmarkScope.openSettings() {
        if (!tap(By.desc("Settings"))) return
        device.wait(Until.hasObject(By.text("Appearance")), 5_000)
        flingList()
        device.pressBack()
        device.waitForIdle()
    }

    /** Fails the run with what's on screen, so a stuck step shows in the test report. */
    private fun MacrobenchmarkScope.expect(ok: Boolean, what: () -> String) {
        if (!ok) {
            val screen = ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
            throw AssertionError("${what()}. On screen:\n${screen.take(20_000)}")
        }
    }

    private fun MacrobenchmarkScope.flingList() {
        for (direction in listOf(Direction.DOWN, Direction.UP)) {
            try {
                val list = device.findObject(By.scrollable(true)) ?: return
                list.setGestureMargin(device.displayWidth / 5)
                list.fling(direction)
            } catch (_: StaleObjectException) {
                // The list was redrawn while being found; carry on with the next fling.
            }
            device.waitForIdle()
        }
    }

    /**
     * Taps what [selector] finds within [timeout] ms. The screen keeps redrawing while an episode
     * plays (the progress bar), which can replace a found element before it's tapped: find it again.
     */
    private fun MacrobenchmarkScope.tap(selector: BySelector, timeout: Long = 5_000): Boolean {
        repeat(3) {
            val found = device.wait(Until.findObject(selector), timeout) ?: return false
            try {
                found.click()
                return true
            } catch (_: StaleObjectException) {
                // Redrawn between finding and tapping: try again.
            }
        }
        return false
    }

    private companion object {
        const val PACKAGE = "com.gregmking.earnest"

        /** A long-running public show with short episodes. */
        const val FEED = "https://feeds.npr.org/510289/podcast.xml"
    }
}
