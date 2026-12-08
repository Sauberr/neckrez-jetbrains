package tech.neckrez.jetbrains

import com.intellij.ide.BrowserUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.util.Consumer
import java.awt.Component
import java.awt.event.MouseEvent

private const val WIDGET_ID = "NeckrezBalance"

class BalanceWidgetFactory : StatusBarWidgetFactory {
    override fun getId() = WIDGET_ID
    override fun getDisplayName() = "Neckrez Balance"
    override fun isAvailable(project: Project) = true
    override fun createWidget(project: Project): StatusBarWidget = BalanceWidget()
}

/** "Neckrez $12.34" in the status bar; click opens billing. Hidden text when no key is set. */
class BalanceWidget : StatusBarWidget, StatusBarWidget.TextPresentation {
    private var statusBar: StatusBar? = null

    override fun ID() = WIDGET_ID

    override fun install(statusBar: StatusBar) {
        this.statusBar = statusBar
        NeckrezService.getInstance().addListener(this) { statusBar.updateWidget(WIDGET_ID) }
    }

    override fun getPresentation(): StatusBarWidget.WidgetPresentation = this

    override fun getText(): String {
        val b = NeckrezService.getInstance().balance ?: return ""
        return "Neckrez $" + String.format(java.util.Locale.US, "%.2f", b)
    }

    override fun getTooltipText() = "Neckrez balance. Click to top up with crypto."

    override fun getAlignment() = Component.CENTER_ALIGNMENT

    override fun getClickConsumer(): Consumer<MouseEvent> = Consumer {
        BrowserUtil.browse(NeckrezSettings.getInstance().baseUrl.trimEnd('/') + "/dashboard/billing")
    }

    override fun dispose() {
        statusBar = null
    }
}
