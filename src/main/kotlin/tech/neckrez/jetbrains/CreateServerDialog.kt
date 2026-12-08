package tech.neckrez.jetbrains

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import java.io.File
import javax.swing.DefaultComboBoxModel
import javax.swing.JComponent
import javax.swing.ListCellRenderer

data class OsChoice(val osId: String, val version: String, val label: String)
data class SshChoice(val file: File?, val label: String)

/** Pick provider, location, plan, OS, name and SSH key; the lists come from the live catalogue. */
class CreateServerDialog(project: Project?, private val catalog: Catalog) : DialogWrapper(project) {
    private val providerBox = ComboBox<Provider>()
    private val locationBox = ComboBox<Location>()
    private val planBox = ComboBox<Plan>()
    private val osBox = ComboBox<OsChoice>()
    private val sshBox = ComboBox<SshChoice>()
    private val nameField = JBTextField()
    private val priceLabel = JBLabel()

    init {
        title = "New Neckrez Server"
        setOKButtonText("Create")
        // Creating a server costs money: Enter must not press Create, only a click does.
        okAction.putValue(DEFAULT_ACTION, null)

        providerBox.renderer = listRenderer { it.name }
        locationBox.renderer = listRenderer { "${it.city} (${it.code}${it.country?.let { c -> ", $c" } ?: ""})" }
        planBox.renderer = listRenderer {
            "${it.id} — ${fmt(it.vcpu)} vCPU, ${fmt(it.ramGb)} GB RAM, ${fmt(it.diskGb)} GB disk — $${it.priceHour}/h"
        }
        osBox.renderer = listRenderer { it.label }
        sshBox.renderer = listRenderer { it.label }

        providerBox.model = DefaultComboBoxModel(catalog.providers.filter { it.available && it.live }.toTypedArray())
        providerBox.addActionListener { onProvider() }
        locationBox.addActionListener { onLocation() }
        planBox.addActionListener { onPlan() }

        val keys = File(System.getProperty("user.home"), ".ssh").listFiles { f -> f.name.endsWith(".pub") }?.sortedBy { it.name }.orEmpty()
        sshBox.model = DefaultComboBoxModel(
            (keys.map { SshChoice(it, "~/.ssh/${it.name}") } + SshChoice(null, "No SSH key (a root password is set; see the dashboard)")).toTypedArray(),
        )

        onProvider()
        init()
    }

    private val provider: Provider? get() = providerBox.selectedItem as? Provider

    private fun onProvider() {
        val p = provider ?: return
        val plans = catalog.plans.filter { it.provider == p.id && it.available }
        val codes = plans.flatMap { it.locations }.toSet()
        locationBox.model = DefaultComboBoxModel(
            catalog.locations.filter { it.provider == p.id && it.code in codes }.sortedBy { it.city }.toTypedArray(),
        )
        osBox.model = DefaultComboBoxModel(
            catalog.osImages.filter { it.provider == p.id }.flatMap { o ->
                o.versions.map { v -> OsChoice(o.id, v, if (v.lowercase().contains(o.name.lowercase())) v else "${o.name} $v") }
            }.toTypedArray(),
        )
        onLocation()
    }

    private fun onLocation() {
        val p = provider ?: return
        val loc = locationBox.selectedItem as? Location
        planBox.model = DefaultComboBoxModel(
            catalog.plans.filter { it.provider == p.id && it.available && (loc == null || loc.code in it.locations) }
                .sortedBy { it.priceMonth }.toTypedArray(),
        )
        onPlan()
    }

    private fun onPlan() {
        val plan = planBox.selectedItem as? Plan
        val loc = locationBox.selectedItem as? Location
        priceLabel.text = if (plan == null) "" else "$${plan.priceHour}/hour, about $${fmt(plan.priceMonth)}/month. The first hour is charged now."
        if (plan != null && loc != null && (nameField.text.isBlank() || nameField.getClientProperty(AUTO) == nameField.text)) {
            val auto = "${plan.id}-${loc.code.lowercase()}-${(1000..9999).random()}".take(63)
            nameField.text = auto
            nameField.putClientProperty(AUTO, auto)
        }
    }

    override fun createCenterPanel(): JComponent = panel {
        row("Provider:") { cell(providerBox).align(AlignX.FILL) }
        row("Location:") { cell(locationBox).align(AlignX.FILL) }
        row("Plan:") { cell(planBox).align(AlignX.FILL) }
        row("") { cell(priceLabel) }
        row("OS:") { cell(osBox).align(AlignX.FILL) }
        row("Name:") { cell(nameField).align(AlignX.FILL) }
        row("SSH key:") { cell(sshBox).align(AlignX.FILL) }
    }

    override fun getPreferredFocusedComponent(): JComponent = nameField

    override fun doValidate(): ValidationInfo? = when {
        provider == null -> ValidationInfo("Choose a provider", providerBox)
        locationBox.selectedItem == null -> ValidationInfo("Choose a location", locationBox)
        planBox.selectedItem == null -> ValidationInfo("No plan is available here", planBox)
        osBox.selectedItem == null -> ValidationInfo("Choose an operating system", osBox)
        !NeckrezApi.NAME_RE.matches(nameField.text) ->
            ValidationInfo("Up to 63 Latin letters, digits, dot, hyphen and underscore", nameField)
        else -> null
    }

    /** Request body for POST /api/v1/servers. */
    fun body(): Map<String, Any?> {
        val os = osBox.selectedItem as OsChoice
        val key = (sshBox.selectedItem as? SshChoice)?.file?.readText()?.trim()
        return linkedMapOf(
            "name" to nameField.text,
            "plan_id" to (planBox.selectedItem as Plan).id,
            "location_code" to (locationBox.selectedItem as Location).code,
            "provider" to provider!!.id,
            "os_id" to os.osId,
            "os_version" to os.version,
            "ssh_key" to key,
        )
    }

    private fun <T> listRenderer(text: (T) -> String): ListCellRenderer<T?> =
        textListCellRenderer { if (it == null) "" else text(it) }

    companion object {
        private const val AUTO = "neckrez.autoName"
    }
}
