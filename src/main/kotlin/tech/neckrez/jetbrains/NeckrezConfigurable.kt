package tech.neckrez.jetbrains

import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel

/** Settings | Tools | Neckrez. The key itself is set through a dialog and kept in the password safe. */
class NeckrezConfigurable : BoundConfigurable("Neckrez") {
    private val settings = NeckrezSettings.getInstance()

    override fun createPanel(): DialogPanel = panel {
        row("API URL:") {
            textField().bindText(settings::baseUrl).align(AlignX.FILL)
                .comment("Leave https://neckrez.tech unless you were given a staging address.")
        }
        row("API key:") {
            button("Set API Key…") { setApiKey(null) }
            button("Remove API Key") {
                val service = NeckrezService.getInstance()
                service.background {
                    settings.apiKey = null
                    service.refresh()
                }
            }
        }
        row {
            comment(
                "Create a key at <a href=\"https://neckrez.tech/dashboard/api-keys\">neckrez.tech/dashboard/api-keys</a>. " +
                    "It is stored in the IDE password safe, never in project files.",
            )
        }
    }

    override fun apply() {
        super.apply()
        NeckrezService.getInstance().refresh()
    }
}
