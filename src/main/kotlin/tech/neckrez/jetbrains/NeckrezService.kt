package tech.neckrez.jetbrains

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Holds the server list and balance for the whole IDE; tool windows and the status bar listen to it. */
@Service(Service.Level.APP)
class NeckrezService : Disposable {
    sealed interface ServersState {
        data object NoKey : ServersState
        data object Loading : ServersState
        data class Loaded(val servers: List<Server>) : ServersState
        data class Failed(val message: String, val unauthorized: Boolean) : ServersState
    }

    @Volatile var state: ServersState = ServersState.Loading
        private set
    @Volatile var balance: Double? = null
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var poll: ScheduledFuture<*>? = null

    fun addListener(parent: Disposable, listener: () -> Unit) {
        listeners += listener
        com.intellij.openapi.util.Disposer.register(parent) { listeners -= listener }
    }

    private fun fire() {
        ApplicationManager.getApplication().invokeLater({ listeners.forEach { it() } }, ModalityState.nonModal())
    }

    /** Reloads servers and balance in the background. */
    fun refresh() {
        background {
            val api = NeckrezSettings.getInstance().api()
            if (!api.hasKey) {
                state = ServersState.NoKey
                balance = null
                fire()
                return@background
            }
            state = try {
                ServersState.Loaded(api.servers())
            } catch (e: NeckrezException) {
                ServersState.Failed(e.message ?: "error", e.status == 401)
            }
            balance = try {
                api.balance()
            } catch (_: NeckrezException) {
                null
            }
            fire()
            schedulePoll()
        }
    }

    /** While a server is installing or rebooting, refresh every 5 seconds. */
    private fun schedulePoll() {
        val busy = (state as? ServersState.Loaded)?.servers?.any { it.busy } == true
        synchronized(this) {
            poll?.cancel(false)
            poll = if (busy) AppExecutorUtil.getAppScheduledExecutorService().schedule({ refresh() }, 5, TimeUnit.SECONDS) else null
        }
    }

    /** Runs [block] with the API off the EDT, reports errors as a notification, then refreshes. */
    fun run(project: Project?, title: String, block: (NeckrezApi) -> Unit) {
        background {
            try {
                block(NeckrezSettings.getInstance().api())
            } catch (e: NeckrezException) {
                notify(project, "$title failed: ${e.message}", NotificationType.ERROR)
            }
            refresh()
        }
    }

    fun background(block: () -> Unit) {
        ApplicationManager.getApplication().executeOnPooledThread(block)
    }

    override fun dispose() {
        poll?.cancel(false)
        listeners.clear()
    }

    companion object {
        fun getInstance(): NeckrezService = ApplicationManager.getApplication().getService(NeckrezService::class.java)

        fun notify(project: Project?, text: String, type: NotificationType = NotificationType.INFORMATION) {
            NotificationGroupManager.getInstance().getNotificationGroup("Neckrez").createNotification(text, type).notify(project)
        }
    }
}
