package tech.neckrez.jetbrains

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.DataKey
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBList
import com.intellij.ui.content.ContentFactory
import java.awt.BorderLayout
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.DefaultListModel
import javax.swing.JList
import javax.swing.JPanel

val SELECTED_SERVER: DataKey<Server> = DataKey.create("neckrez.selectedServer")

class ServersToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = ServersPanel(project)
        val content = ContentFactory.getInstance().createContent(panel, null, false)
        Disposer.register(content, panel)
        toolWindow.contentManager.addContent(content)
    }
}

class ServersPanel(private val project: Project) : JPanel(BorderLayout()), UiDataProvider, com.intellij.openapi.Disposable {
    private val model = DefaultListModel<Server>()
    private val list = JBList(model)
    private val service = NeckrezService.getInstance()

    init {
        list.cellRenderer = ServerRenderer()
        list.selectionMode = javax.swing.ListSelectionModel.SINGLE_SELECTION

        val am = ActionManager.getInstance()
        val toolbarGroup = am.getAction("Neckrez.Toolbar") as DefaultActionGroup
        val toolbar: ActionToolbar = am.createActionToolbar(ActionPlaces.TOOLWINDOW_TOOLBAR_BAR, toolbarGroup, true)
        toolbar.targetComponent = this
        add(toolbar.component, BorderLayout.NORTH)
        add(ScrollPaneFactory.createScrollPane(list, true), BorderLayout.CENTER)

        PopupHandler.installPopupMenu(list, "Neckrez.ServerPopup", ActionPlaces.TOOLWINDOW_POPUP)
        list.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) list.selectedValue?.let { copyToClipboard(project, it.ip, "IP address") }
            }
        })

        service.addListener(this) { render() }
        render()
        service.refresh()
    }

    private fun render() {
        val selectedId = list.selectedValue?.id
        model.clear()
        val text = list.emptyText
        text.clear()
        when (val s = service.state) {
            NeckrezService.ServersState.Loading -> text.text = "Loading servers…"
            NeckrezService.ServersState.NoKey -> {
                text.text = "Connect your Neckrez account"
                text.appendSecondaryText("Set API key", SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) { setApiKey(project) }
                text.appendLine("Create a key at neckrez.tech/dashboard/api-keys", SimpleTextAttributes.GRAYED_ATTRIBUTES, null)
            }
            is NeckrezService.ServersState.Failed -> {
                text.text = s.message
                if (s.unauthorized) {
                    text.appendSecondaryText("Set API key", SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) { setApiKey(project) }
                } else {
                    text.appendSecondaryText("Retry", SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) { service.refresh() }
                }
            }
            is NeckrezService.ServersState.Loaded -> {
                s.servers.forEach { model.addElement(it) }
                if (s.servers.isEmpty()) {
                    text.text = "No servers yet"
                    text.appendSecondaryText("Create a server", SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) { createServer(project) }
                }
                val index = s.servers.indexOfFirst { it.id == selectedId }
                if (index >= 0) list.selectedIndex = index
            }
        }
        list.repaint()
    }

    override fun uiDataSnapshot(sink: DataSink) {
        sink[SELECTED_SERVER] = list.selectedValue
    }

    override fun dispose() {}
}

private class ServerRenderer : ColoredListCellRenderer<Server>() {
    override fun customizeCellRenderer(list: JList<out Server>, value: Server, index: Int, selected: Boolean, hasFocus: Boolean) {
        icon = when (value.status) {
            "running" -> AllIcons.RunConfigurations.TestPassed
            "stopped" -> AllIcons.Actions.Suspend
            "suspended" -> AllIcons.General.Warning
            "installing", "rebooting", "archiving" -> AllIcons.Process.Step_1
            else -> AllIcons.Nodes.Deploy
        }
        append(value.name, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
        val details = listOfNotNull(
            value.ip.ifBlank { value.status },
            value.location?.code,
            value.plan?.priceHour?.let { "$${it}/h" },
        )
        append("  " + details.joinToString(" · "), SimpleTextAttributes.GRAYED_ATTRIBUTES)
        val p = value.plan
        toolTipText = buildString {
            append("<html><b>${value.name}</b> — ${value.status}<br>")
            if (value.ip.isNotBlank()) append("IPv4: ${value.ip}<br>")
            if (!value.ipv6.isNullOrBlank()) append("IPv6: ${value.ipv6}<br>")
            if (p != null) {
                append("Plan: ${p.id}")
                p.vcpu?.let { append(" · ${fmt(it)} vCPU") }
                p.ramGb?.let { append(" · ${fmt(it)} GB RAM") }
                p.diskGb?.let { append(" · ${fmt(it)} GB disk") }
                append("<br>")
                p.priceHour?.let { append("Price: $$it/hour") }
                p.priceMonth?.let { append(" ($$it/month)") }
                append("<br>")
            }
            value.location?.let { append("Location: ${it.city ?: ""} (${it.code}) on ${value.provider}<br>") }
            value.os?.name?.let { append("OS: $it ${value.os.version ?: ""}") }
            append("</html>")
        }
    }
}

fun fmt(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else d.toString()
