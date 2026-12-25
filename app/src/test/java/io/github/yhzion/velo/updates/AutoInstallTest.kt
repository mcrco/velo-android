package io.github.yhzion.velo.updates

import android.app.Application
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import io.github.yhzion.velo.ui.ComposerAttachment
import io.github.yhzion.velo.ui.ComposerDraft
import io.github.yhzion.velo.ui.RexLink
import io.github.yhzion.velo.ui.RexLinks
import io.github.yhzion.velo.ui.SettingsLevel
import io.github.yhzion.velo.ui.rexSettingsRoute
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.Duration
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AutoInstallTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val installer = context.packageManager.packageInstaller
    private val savedFeed = AutoInstallJobService.feed
    private val savedAbis = Build.SUPPORTED_ABIS
    private val savedFlags = context.applicationInfo.flags

    @Before fun aReleaseBuildOnAnArm64Phone() {
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", arrayOf("arm64-v8a"))
        context.applicationInfo.flags = savedFlags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        UpdateSettings.select(context, UpdateChannel.Preview)
    }

    @After fun restore() {
        AutoInstallJobService.feed = savedFeed
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", savedAbis)
        context.applicationInfo.flags = savedFlags
        AutoInstall.resetForTests()
    }

    private fun identity(version: String, code: Long) = PackageInfo().apply {
        packageName = context.packageName
        versionName = version
        longVersionCode = code
        applicationInfo = context.applicationInfo
        signingInfo = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(byteArrayOf(1, 2, 3)))) }
    }

    /** 2.6.0 on the channel, its APK downloaded and good, over an installed 2.5.3. */
    private fun anUpdateIsDownloaded(): AppRelease {
        val pm = shadowOf(context.packageManager)
        pm.installPackage(identity("2.5.3", 2_005_003))
        pm.setCanRequestPackageInstalls(true)
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                for (lib in listOf("libvelocore.so", "libtailscale.so")) {
                    zip.putNextEntry(ZipEntry("lib/arm64-v8a/$lib")); zip.write(1); zip.closeEntry()
                }
            }
        }.toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
        val release = AppRelease("v2.6.0", 3_000_100, UpdateChannel.Preview, ReleaseFeed.apkUrl("v2.6.0")!!, digest, "")
        val file = updateTarget(context.cacheDir, release)
        file.parentFile!!.mkdirs()
        file.writeBytes(bytes)
        pm.setPackageArchiveInfo(file.path, identity("2.6.0", release.versionCode))
        AutoInstallJobService.feed = { _, _, _ -> release }
        return release
    }

    private fun runJob() {
        val service = Robolectric.buildService(AutoInstallJobService::class.java).create().get()
        assertTrue(service.onStartJob(ReflectionHelpers.callConstructor(JobParameters::class.java)))
        val deadline = System.nanoTime() + 10_000_000_000
        while (!shadowOf(service).isJobFinished) {
            assertTrue("the job did not finish", System.nanoTime() < deadline)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    @Test fun itWaitsWhileVeloIsUsedOrHoldsWhatAnEndWouldLose() {
        val left = 1_000L
        val later = left + INSTALL_AFTER_AWAY
        assertNull(installWait(onScreen = false, leftAt = left, now = later, unsent = false, busy = false))
        assertNull("a process no activity was in", installWait(onScreen = false, leftAt = null, now = 5, unsent = false, busy = false))
        assertEquals(InstallWait.OnScreen, installWait(onScreen = true, leftAt = left, now = later, unsent = false, busy = false))
        assertEquals(InstallWait.JustLeft, installWait(onScreen = false, leftAt = left, now = later - 1, unsent = false, busy = false))
        assertEquals(InstallWait.Unsent, installWait(onScreen = false, leftAt = left, now = later, unsent = true, busy = false))
        assertEquals(InstallWait.Busy, installWait(onScreen = false, leftAt = left, now = later, unsent = false, busy = true))
    }

    @Test fun aDraftCountsUntilItIsSentOrDropped() {
        val draft = ComposerDraft()
        assertFalse(ComposerDraft.anyUnsent())
        draft.text = " \n"
        assertFalse(ComposerDraft.anyUnsent())
        draft.text = "half a message"
        assertTrue(ComposerDraft.anyUnsent())
        draft.invalidate()
        assertTrue("its pane is gone, its words are not", ComposerDraft.anyUnsent())
        draft.cancel()
        assertFalse(ComposerDraft.anyUnsent())

        val sent = ComposerDraft()
        sent.attach(ComposerAttachment("a.png", byteArrayOf(1)))
        assertTrue(ComposerDraft.anyUnsent())
        assertTrue(sent.beginSend(current = true))
        assertTrue(ComposerDraft.anyUnsent())
        sent.finish(null)
        assertFalse(ComposerDraft.anyUnsent())
    }

    @Test fun theJobsFollowTheSwitchesAndNeedANetworkThatIsNotMetered() {
        AutoInstall.onStart(context)
        val every = jobs.allPendingJobs.single()
        assertTrue(every.isPeriodic && every.isPersisted)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, every.networkType)
        AutoInstall.onStop(context)
        val after = jobs.allPendingJobs.single { it.id != every.id }
        assertEquals(INSTALL_AFTER_AWAY, after.minLatencyMillis)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, after.networkType)

        UpdateSettings.setAutoInstall(context, false)
        AutoInstall.sync(context)
        assertTrue(jobs.allPendingJobs.isEmpty())
        UpdateSettings.setAutoInstall(context, true)
        UpdateSettings.setAutomatic(context, false)
        AutoInstall.onStart(context)
        AutoInstall.onStop(context)
        assertTrue(jobs.allPendingJobs.isEmpty())
    }

    @Test fun aDebugBuildSchedulesNothing() {
        context.applicationInfo.flags = savedFlags or ApplicationInfo.FLAG_DEBUGGABLE
        AutoInstall.onStart(context)
        assertTrue(jobs.allPendingJobs.isEmpty())
    }

    @Test fun itInstallsOnlyOnceVeloHasBeenLeftForTheWait() {
        val release = anUpdateIsDownloaded()
        val older = updateTarget(context.cacheDir, release.copy(tag = "v2.5.9", versionCode = 3_000_090, apkUrl = ReleaseFeed.apkUrl("v2.5.9")!!, sha256 = "a".repeat(64))).apply { writeBytes(byteArrayOf(1)) }
        AutoInstall.onStart(context)
        assertNull(UpdateSettings.autoRun(context))
        runJob()
        assertTrue("on screen", installer.mySessions.isEmpty())
        // The Updates page can say what holds it.
        assertEquals("v2.6.0 is downloaded. It installs once you have been out of Velo for 10 minutes.", UpdateSettings.autoRun(context)?.said)
        AutoInstall.onStop(context)
        runJob()
        assertTrue("just left", installer.mySessions.isEmpty())
        ShadowSystemClock.advanceBy(Duration.ofMillis(INSTALL_AFTER_AWAY))
        runJob()
        assertEquals(context.packageName, installer.mySessions.single().appPackageName)
        assertEquals("It handed v2.6.0 to Android to install.", UpdateSettings.autoRun(context)?.said)
        assertTrue("the APK stays until the new version runs", updateTarget(context.cacheDir, release).exists())
        assertFalse("an older one goes", older.exists())
    }

    @Test fun withoutAndroidsLeaveItInstallsNothing() {
        anUpdateIsDownloaded()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        runJob()
        assertTrue(installer.mySessions.isEmpty())
        assertEquals("Android does not allow Velo to install v2.6.0.", UpdateSettings.autoRun(context)?.said)
    }

    @Test fun aRunSaysWhatItCameToAndWhen() {
        AutoInstallJobService.feed = { _, _, _ -> null }
        val before = UpdateSettings.clock()
        runJob()
        val run = UpdateSettings.autoRun(context)!!
        assertEquals("Velo was up to date.", run.said)
        assertTrue(run.at >= before)
        AutoInstallJobService.feed = { _, _, _ -> throw java.io.IOException("no network") }
        runJob()
        assertEquals("It could not check for an update or download it.", UpdateSettings.autoRun(context)?.said)
        // Another channel's runs say nothing of this one.
        UpdateSettings.select(context, UpdateChannel.Stable)
        assertNull(UpdateSettings.autoRun(context))

        assertEquals("v2.6.0 is downloaded. It waits for a message you wrote and have not sent.", autoWaitSaid("v2.6.0", InstallWait.Unsent))
        assertEquals("v2.6.0 is downloaded. It waits for an upload, an answer or a port forward to finish.", autoWaitSaid("v2.6.0", InstallWait.Busy))
    }

    @Test fun aReleaseAndroidWantsConfirmedIsLeftToThePersonWithANotice() {
        val release = anUpdateIsDownloaded()
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        UpdateResultReceiver().onReceive(context, Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(UpdateResultReceiver.CODE, release.versionCode).putExtra(UpdateResultReceiver.TAG, release.tag))
        val note = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertTrue(shadowOf(note).contentTitle.toString().endsWith("2.6.0 is ready to install"))
        val link = RexLinks.target(shadowOf(note.contentIntent).savedIntent) as RexLink.Settings
        assertEquals(SettingsLevel.Updates, rexSettingsRoute(link).level)
        runJob()
        assertTrue("not asked for again", installer.mySessions.isEmpty())
        assertEquals("v2.6.0 is for you to install: Android did not install it by itself.", UpdateSettings.autoRun(context)?.said)
        // Turned off and on, it tries once more.
        UpdateSettings.setAutoInstall(context, true)
        runJob()
        assertEquals(1, installer.mySessions.size)
    }

    @Test fun theNewVersionTakesTheReconnectOnceAndDropsItsApk() {
        val release = anUpdateIsDownloaded()
        assertTrue(updateTarget(context.cacheDir, release).exists())
        UpdateSettings.reconnectAfterUpdate(context, true)
        UpdatedReceiver().onReceive(context, Intent("another.action"))
        assertTrue(updateTarget(context.cacheDir, release).exists())
        UpdatedReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertFalse(updateTarget(context.cacheDir, release).exists())
        assertFalse(UpdateSettings.takeReconnect(context))
    }
}
