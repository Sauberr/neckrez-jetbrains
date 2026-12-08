package tech.neckrez.jetbrains

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.credentialStore.Credentials
import com.intellij.credentialStore.generateServiceName
import com.intellij.ide.passwordSafe.PasswordSafe
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

/** Base URL lives in neckrez.xml; the API key never touches it and is kept in the IDE password safe. */
@Service(Service.Level.APP)
@State(name = "NeckrezSettings", storages = [Storage("neckrez.xml")])
class NeckrezSettings : PersistentStateComponent<NeckrezSettings.State> {
    class State {
        var baseUrl: String = NeckrezApi.DEFAULT_URL
    }

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }

    var baseUrl: String
        get() = state.baseUrl.ifBlank { NeckrezApi.DEFAULT_URL }
        set(value) {
            state.baseUrl = value.trim().ifBlank { NeckrezApi.DEFAULT_URL }
        }

    /** Reads the password safe; call off the EDT. */
    var apiKey: String?
        get() = PasswordSafe.instance.getPassword(ATTRIBUTES)?.takeIf { it.isNotBlank() }
        set(value) {
            PasswordSafe.instance.set(ATTRIBUTES, value?.trim()?.takeIf { it.isNotEmpty() }?.let { Credentials("api-key", it) })
        }

    fun api(): NeckrezApi = NeckrezApi(baseUrl, apiKey, USER_AGENT)

    companion object {
        private val ATTRIBUTES = CredentialAttributes(generateServiceName("Neckrez", "API key"))
        const val USER_AGENT = "neckrez-jetbrains/0.1.1"

        fun getInstance(): NeckrezSettings = ApplicationManager.getApplication().getService(NeckrezSettings::class.java)
    }
}
