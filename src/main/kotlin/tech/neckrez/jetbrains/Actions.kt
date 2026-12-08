package tech.neckrez.jetbrains

import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.InputValidator
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.WindowManager
import java.awt.datatransfer.StringSelection
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

private fun site(path: String) = NeckrezSettings.getInstance().baseUrl.trimEnd('/') + path

fun copyToClipboard(project: Project?, text: String, what: String) {
    if (text.isBlank()) return
    CopyPasteManager.getInstance().setContents(StringSelection(text))
    project?.let { WindowManager.getInstance().getStatusBar(it)?.info = "Copied $what: $text" }
}

fun setApiKey(project: Project?) {
    val key = Messages.showPasswordDialog(
        project,
        "Paste a Neckrez API key (nek_…). Create one at neckrez.tech/dashboard/api-keys.\n" +
            "Give it the scopes you need: read to list, deploy to create, destroy to delete.",
        "Neckrez API Key",
        null,
    )?.trim()
    if (key.isNullOrEmpty()) return
    val service = NeckrezService.getInstance()
    service.background {
        val settings = NeckrezSettings.getInstance()
        try {
            NeckrezApi(settings.baseUrl, key, NeckrezSettings.USER_AGENT).servers()
            settings.apiKey = key
            NeckrezService.notify(project, "Neckrez: API key saved.")
        } catch (e: NeckrezException) {
            NeckrezService.notify(project, "Neckrez: the key did not work, nothing was saved. ${e.message}", NotificationType.ERROR)
        }
        service.refresh()
    }
}

fun createServer(project: Project?) {
    val settings = NeckrezSettings.getInstance()
    val api = try {
        ProgressManager.getInstance().runProcessWithProgressSynchronously<NeckrezApi, Exception>(
            { settings.api() }, "Reading the API key…", false, project,
        )
    } catch (e: Exception) {
        return
    }
    if (!api.hasKey) {
        setApiKey(project)
        return
    }
    val catalog = try {
        ProgressManager.getInstance().runProcessWithProgressSynchronously<Catalog, NeckrezException>(
            { api.catalog() }, "Loading the Neckrez catalogue…", true, project,
        )
    } catch (e: NeckrezException) {
        NeckrezService.notify(project, "Neckrez: ${e.message}", NotificationType.ERROR)
        return
    } catch (e: com.intellij.openapi.progress.ProcessCanceledException) {
        return
    }
    val dialog = CreateServerDialog(project, catalog)
    if (!dialog.showAndGet()) return
    val body = dialog.body()
    val name = body["name"] as String
    NeckrezService.getInstance().run(project, "Creating $name") { a ->
        a.create(body)
        NeckrezService.notify(project, "Neckrez: $name is being created. It usually runs within a minute.")
    }
}

// ── toolbar ─────────────────────────────────────────────────────────────────

class RefreshAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) = NeckrezService.getInstance().refresh()
}

class CreateServerAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) = createServer(e.project)
}

class SetApiKeyAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) = setApiKey(e.project)
}

class RemoveApiKeyAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) {
        if (Messages.showYesNoDialog(e.project, "Remove the saved Neckrez API key from this IDE?", "Neckrez", null) != Messages.YES) return
        val service = NeckrezService.getInstance()
        service.background {
            NeckrezSettings.getInstance().apiKey = null
            service.refresh()
        }
    }
}

class OpenDashboardAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) = BrowserUtil.browse(site("/dashboard/servers"))
}

class TopUpAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) = BrowserUtil.browse(site("/dashboard/billing"))
}

class OpenDocsAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) = BrowserUtil.browse(site("/docs/sdk"))
}

// ── server context menu ─────────────────────────────────────────────────────

abstract class ServerAction : AnAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val s = e.getData(SELECTED_SERVER)
        e.presentation.isEnabledAndVisible = s != null && enabled(s)
    }

    open fun enabled(s: Server) = true

    override fun actionPerformed(e: AnActionEvent) {
        e.getData(SELECTED_SERVER)?.let { perform(e.project, it) }
    }

    abstract fun perform(project: Project?, s: Server)
}

class CopyIpAction : ServerAction() {
    override fun enabled(s: Server) = s.ip.isNotBlank()
    override fun perform(project: Project?, s: Server) = copyToClipboard(project, s.ip, "IP address")
}

class CopySshAction : ServerAction() {
    override fun enabled(s: Server) = s.ip.isNotBlank()
    override fun perform(project: Project?, s: Server) = copyToClipboard(project, "ssh ${s.sshUser}@${s.ip}", "SSH command")
}

class StartAction : ServerAction() {
    override fun enabled(s: Server) = s.status == "stopped"
    override fun perform(project: Project?, s: Server) =
        NeckrezService.getInstance().run(project, "Starting ${s.name}") { it.action(s.id, "start") }
}

class StopAction : ServerAction() {
    override fun enabled(s: Server) = s.status == "running"
    override fun perform(project: Project?, s: Server) {
        val ok = Messages.showOkCancelDialog(
            project, "Stop ${s.name}? A stopped server is still billed while it exists.", "Neckrez", "Stop", "Cancel", null,
        )
        if (ok == Messages.OK) NeckrezService.getInstance().run(project, "Stopping ${s.name}") { it.action(s.id, "stop") }
    }
}

class RebootAction : ServerAction() {
    override fun enabled(s: Server) = s.status == "running"
    override fun perform(project: Project?, s: Server) =
        NeckrezService.getInstance().run(project, "Rebooting ${s.name}") { it.action(s.id, "reboot") }
}

class RenameAction : ServerAction() {
    override fun perform(project: Project?, s: Server) {
        val name = Messages.showInputDialog(
            project, "New name (Latin letters, digits, dot, hyphen, underscore; up to 63):", "Rename ${s.name}", null, s.name,
            object : InputValidator {
                override fun checkInput(input: String?) = input != null && NeckrezApi.NAME_RE.matches(input)
                override fun canClose(input: String?) = checkInput(input)
            },
        ) ?: return
        if (name == s.name) return
        NeckrezService.getInstance().run(project, "Renaming ${s.name}") { it.rename(s.id, name) }
    }
}

class DeleteAction : ServerAction() {
    override fun perform(project: Project?, s: Server) {
        val typed = Messages.showInputDialog(
            project,
            "This destroys ${s.name} and its disk. Billing stops. Type the server name to confirm.",
            "Delete ${s.name}",
            Messages.getWarningIcon(),
        ) ?: return
        if (typed != s.name) {
            NeckrezService.notify(project, "Neckrez: the name did not match, nothing was deleted.")
            return
        }
        NeckrezService.getInstance().run(project, "Deleting ${s.name}") {
            it.delete(s.id)
            NeckrezService.notify(project, "Neckrez: ${s.name} deleted.")
        }
    }
}

class OpenInDashboardAction : ServerAction() {
    override fun perform(project: Project?, s: Server) =
        BrowserUtil.browse(site("/dashboard/servers/" + URLEncoder.encode(s.id, StandardCharsets.UTF_8)))
}
