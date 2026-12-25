package io.github.yhzion.velo.updates

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import io.github.yhzion.velo.BackgroundConnectionService
import io.github.yhzion.velo.MainActivity
import io.github.yhzion.velo.PaneReplyService
import io.github.yhzion.velo.VeloApplication
import io.github.yhzion.velo.ui.ComposerDraft
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** How long Velo is off the screen before an update is installed: long enough to copy something in another app and come back. */
internal val INSTALL_AFTER_AWAY = TimeUnit.MINUTES.toMillis(10)

/** Why an update that is ready waits: installing it ends the process, and what the process alone holds with it. */
internal enum class InstallWait { OnScreen, JustLeft, Unsent, Busy }

/**
 * Whether an update may be installed [now], or what it waits for. [leftAt] is when the last activity left the screen,
 * on the same clock, null in a process that showed none. An [unsent] draft is kept nowhere but here, and an upload, an
 * answer given in a notification or a port forward is at work ([busy]).
 */
internal fun installWait(onScreen: Boolean, leftAt: Long?, now: Long, unsent: Boolean, busy: Boolean): InstallWait? = when {
    onScreen -> InstallWait.OnScreen
    leftAt != null && now - leftAt < INSTALL_AFTER_AWAY -> InstallWait.JustLeft
    unsent -> InstallWait.Unsent
    busy -> InstallWait.Busy
    else -> null
}

/** What the Updates page says of an update of [tag] that is downloaded and waits for [wait]. */
internal fun autoWaitSaid(tag: String, wait: InstallWait): String = "$tag is downloaded. " + when (wait) {
    InstallWait.OnScreen, InstallWait.JustLeft -> "It installs once you have been out of Velo for 10 minutes."
    InstallWait.Unsent -> "It waits for a message you wrote and have not sent."
    InstallWait.Busy -> "It waits for an upload, an answer or a port forward to finish."
}

/**
 * "Install updates automatically": [AutoInstallJobService] brings the selected channel's newer release to the phone
 * over a network that is not metered, and has Android install it once nobody uses Velo ([installWait]). Android
 * installs an app's update of itself without asking from version 12 on; where it asks all the same, a notification says
 * so and that release is left to the Updates page. Main thread only.
 */
internal object AutoInstall {
    private const val EVERY = 0x525856
    private const val AFTER_LEAVING = 0x525857
    private val interval = TimeUnit.HOURS.toMillis(6)

    private var started = 0
    private var leftAt: Long? = null

    /** A debug build has no release to update to, and release APKs are arm64 only. */
    private fun possible(context: Context) =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 && "arm64-v8a" in Build.SUPPORTED_ABIS

    fun wanted(context: Context) = possible(context) && UpdateSettings.automatic(context) && UpdateSettings.autoInstall(context)

    /** An activity comes on screen. */
    fun onStart(context: Context) {
        started++
        sync(context)
    }

    /** An activity left the screen; with the last one, the wait begins. */
    fun onStop(context: Context) {
        started = (started - 1).coerceAtLeast(0)
        if (started > 0) return
        leftAt = SystemClock.elapsedRealtime()
        if (wanted(context)) schedule(context, AFTER_LEAVING) { setMinimumLatency(INSTALL_AFTER_AWAY) }
    }

    /** Has the periodic job scheduled while this is wanted, and neither job otherwise. */
    fun sync(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (!wanted(context)) {
            scheduler.cancel(EVERY)
            scheduler.cancel(AFTER_LEAVING)
        } else if (scheduler.getPendingJob(EVERY) == null) schedule(context, EVERY) { setPeriodic(interval).setPersisted(true) }
    }

    private fun schedule(context: Context, id: Int, whenTo: JobInfo.Builder.() -> JobInfo.Builder) {
        try {
            context.getSystemService(JobScheduler::class.java)?.schedule(
                JobInfo.Builder(id, ComponentName(context, AutoInstallJobService::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).whenTo().build())
        } catch (e: RuntimeException) { Log.w(TAG, "no schedule for the automatic update", e) }
    }

    fun wait(context: Context): InstallWait? = installWait(started > 0, leftAt, SystemClock.elapsedRealtime(),
        unsent = ComposerDraft.anyUnsent(), busy = PaneReplyService.answering ||
            (context.applicationContext as? VeloApplication)?.controller?.current?.working == true)

    /** Tests only: the object outlives a test. */
    internal fun resetForTests() { started = 0; leftAt = null }

    internal const val TAG = "UpdateInstall"
}

/** Checks, downloads and installs, as far as each may go now; what is left is for the next run. */
class AutoInstallJobService : JobService() {
    private val scope = MainScope()
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        // One run at a time: what another would do, this one does.
        if (!AutoInstall.wanted(this) || work?.isActive == true) return false
        work = scope.launch {
            try { run() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: RateLimitedException) {
                Log.w(AutoInstall.TAG, "the check waits for GitHub's limit to reset")
                UpdateSettings.autoRan(applicationContext, "GitHub is limiting checks from this network for now.")
            } catch (failure: Exception) {
                Log.w(AutoInstall.TAG, "automatic update failed", failure)
                UpdateSettings.autoRan(applicationContext, "It could not check for an update or download it.")
            }
            finally { if (isActive) jobFinished(params, false) }
        }
        return true
    }

    private suspend fun run() {
        val app = applicationContext
        val channel = UpdateSettings.channel(app)
        val startedAt = UpdateSettings.clock()
        val release = runInterruptible(Dispatchers.IO) {
            feed(app, channel, startedAt)
        }
        UpdateSettings.record(app, channel, startedAt, release)
        if (release == null) return UpdateSettings.autoRan(app, "Velo was up to date.")
        if (release.versionCode <= UpdateSettings.leftToPerson(app)) return UpdateSettings.autoRan(app, "${release.tag} is for you to install: Android did not install it by itself.")
        if (!packageManager.canRequestPackageInstalls()) return UpdateSettings.autoRan(app, "Android does not allow Velo to install ${release.tag}.")
        val file = withContext(Dispatchers.IO) { UpdateInstaller.verifiedUpdate(app, release) } ?: UpdateInstaller.download(app, release)
        fun mayInstall() = AutoInstall.wanted(app) && UpdateSettings.channel(app) == channel && AutoInstall.wait(app) == null
        if (!mayInstall()) {
            // Turned off, or another channel picked, while the APK came: there is nothing to say of this run.
            val wait = AutoInstall.wait(app) ?: return
            return UpdateSettings.autoRan(app, autoWaitSaid(release.tag, wait))
        }
        UpdateSettings.autoRan(app, "It handed ${release.tag} to Android to install.")
        withContext(Dispatchers.IO) { UpdateInstaller.keepOnly(app, file) }
        val result = PendingIntent.getBroadcast(app, 0,
            Intent(app, UpdateResultReceiver::class.java).putExtra(UpdateResultReceiver.CODE, release.versionCode).putExtra(UpdateResultReceiver.TAG, release.tag),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        UpdateInstaller.install(app, file, release, result.intentSender) {
            // Asked again at the last moment: the person may have come back while the APK was handed over.
            withContext(Dispatchers.Main) {
                mayInstall().also {
                    if (it) UpdateSettings.reconnectAfterUpdate(app, BackgroundConnectionService.wanted)
                    else AutoInstall.wait(app)?.let { wait -> UpdateSettings.autoRan(app, autoWaitSaid(release.tag, wait)) }
                }
            }
        }
    }

    companion object {
        /** The selected channel's newer release. Replaced in tests. */
        internal var feed: (Context, UpdateChannel, Long) -> AppRelease? = ::latest

        private fun latest(context: Context, channel: UpdateChannel, startedAt: Long): AppRelease? =
            ReleaseFeed.update(channel, installedVersionCode(context), UpdateSettings.apiBlockedUntil(context), UpdateSettings.apiLimit(context, startedAt), startedAt)
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        work = null
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/** What Android says of an install that [AutoInstallJobService] asked for. A success ends the process that asked. */
class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_SUCCESS) return
        Log.w(AutoInstall.TAG, "automatic update not installed: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
        UpdateSettings.reconnectAfterUpdate(context, false)
        // Not again by itself: Android would refuse, or ask, every time.
        UpdateSettings.leaveToPerson(context, intent.getLongExtra(CODE, 0L))
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            if (id >= 0) try { context.packageManager.packageInstaller.abandonSession(id) } catch (_: SecurityException) { /* Already finalized. */ }
        }
        UpdateNotice.ready(context, intent.getStringExtra(TAG).orEmpty())
    }

    companion object {
        const val CODE = "code"
        const val TAG = "tag"
    }
}

/**
 * This is the new version's first run. The APK it came from goes; and if Velo was connected in the background as the old
 * one ended, it connects again, or no notification of a pane would come until Velo is opened.
 */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        UpdateInstaller.keepOnly(app, null)
        UpdateNotice.cancel(app)
        AutoInstall.sync(app)
        if (UpdateSettings.takeReconnect(app)) (app as? VeloApplication)?.connectInBackground()
    }
}
