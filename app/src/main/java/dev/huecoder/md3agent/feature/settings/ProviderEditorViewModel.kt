package dev.huecoder.md3agent.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.huecoder.md3agent.R
import dev.huecoder.md3agent.data.settings.ApiFormat
import dev.huecoder.md3agent.data.settings.ChatGptAuth
import dev.huecoder.md3agent.llm.ProviderException
import dev.huecoder.md3agent.llm.auth.ChatGptAuthClient
import dev.huecoder.md3agent.llm.auth.DeviceCode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import dev.huecoder.md3agent.data.settings.HeaderEntry
import dev.huecoder.md3agent.data.settings.ProviderProfile
import dev.huecoder.md3agent.data.settings.SettingsRepository
import dev.huecoder.md3agent.data.models.ModelCatalog
import dev.huecoder.md3agent.ui.text.UiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class ProviderForm(
    val id: String,
    val isNew: Boolean,
    val name: String = "",
    val baseUrl: String = "",
    val apiKey: String = "",
    val headers: List<HeaderEntry> = emptyList(),
    val format: ApiFormat = ApiFormat.OPENAI,
    val chatGptAuth: ChatGptAuth? = null,
    val authChanged: Boolean = false,
    val subscription: Boolean = false,
) {
    fun withFormat(next: ApiFormat): ProviderForm {
        val switched = copy(format = next, subscription = false, baseUrl = next.adoptBaseUrl(baseUrl.takeUnless { subscription }.orEmpty()))
        return if (chatGptAuth != null) switched.signedOut() else switched
    }

    fun withSubscription() = copy(
        format = ApiFormat.OPENAI_RESPONSES,
        subscription = true,
        baseUrl = ChatGptAuth.BASE_URL,
        name = name.ifBlank { CHATGPT_NAME },
        apiKey = "",
    )

    fun signedIn(auth: ChatGptAuth) = withSubscription().copy(chatGptAuth = auth, authChanged = true)

    fun signedOut() = copy(chatGptAuth = null, authChanged = true, baseUrl = if (subscription) ChatGptAuth.BASE_URL else format.defaultBaseUrl)

    val baseUrlError: UiText?
        get() = if (baseUrl.isBlank() || baseUrl.trim().toHttpUrlOrNull() != null) null else UiText.Resource(R.string.provider_base_url_invalid)

    val canSave: Boolean
        get() = name.isNotBlank() && baseUrl.isNotBlank() && baseUrlError == null && (!subscription || chatGptAuth != null)

    fun toProfile(storedAuth: ChatGptAuth?) = ProviderProfile(
        id = id,
        name = name.trim(),
        baseUrl = baseUrl.trim(),
        apiKey = apiKey.trim(),
        extraHeaders = headers.filter { it.name.isNotBlank() },
        format = format,
        chatGptAuth = if (authChanged) chatGptAuth else storedAuth,
    )

    private companion object {
        const val CHATGPT_NAME = "ChatGPT"
    }
}

sealed interface SignInState {
    data object Idle : SignInState
    data object Browser : SignInState
    data object Requesting : SignInState
    data class Waiting(val code: DeviceCode) : SignInState
    data class Failed(val reason: String) : SignInState
}

class ProviderEditorViewModel(
    private val providerId: String?,
    private val settings: SettingsRepository,
    private val catalog: ModelCatalog,
    private val appScope: CoroutineScope,
    private val chatGptAuth: ChatGptAuthClient,
) : ViewModel() {
    private val _signIn = MutableStateFlow<SignInState>(SignInState.Idle)
    val signIn: StateFlow<SignInState> = _signIn.asStateFlow()
    private var signInJob: Job? = null

    private val draft = FormDraft<ProviderForm>(viewModelScope)
    val form: StateFlow<ProviderForm?> = draft.value

    val isDirty: StateFlow<Boolean> = draft.isDirty

    init {
        viewModelScope.launch {
            val existing = settings.current().provider(providerId)
            draft.load(if (existing == null) {
                ProviderForm(id = settings.newProviderId(), isNew = true)
            } else {
                ProviderForm(
                    id = existing.id,
                    isNew = false,
                    name = existing.name,
                    baseUrl = existing.baseUrl,
                    apiKey = existing.apiKey,
                    headers = existing.extraHeaders,
                    format = existing.format,
                    chatGptAuth = existing.chatGptAuth,
                    subscription = existing.chatGptAuth != null,
                )
            })
        }
    }

    fun edit(transform: (ProviderForm) -> ProviderForm) = draft.edit(transform)

    fun startSignIn() = signIn(null)
    fun startBrowser(open: (String) -> Unit) = signIn(open)

    private fun signIn(open: ((String) -> Unit)?) {
        if (signInJob?.isActive == true) return
        val initial = draft.current ?: return
        signInJob = viewModelScope.launch {
            _signIn.value = SignInState.Requesting
            try {
                val auth = if (open != null) {
                    _signIn.value = SignInState.Browser
                    chatGptAuth.signInWithBrowser(open)
                } else {
                    val code = chatGptAuth.requestDeviceCode()
                    _signIn.value = SignInState.Waiting(code)
                    chatGptAuth.awaitSignIn(code)
                }
                val current = draft.current ?: return@launch
                if (!current.subscription || current.id != initial.id) {
                    _signIn.value = SignInState.Idle
                    return@launch
                }
                val signed = current.signedIn(auth)
                if (initial.isNew) {
                    val profile = signed.toProfile(null)
                    settings.upsertProvider(profile)
                    draft.load(signed.copy(isNew = false, authChanged = false))
                    appScope.launch { catalog.refreshQuietly(profile) }
                } else draft.edit { it.signedIn(auth) }
                _signIn.value = SignInState.Idle
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _signIn.value = SignInState.Failed(when(e) {
                    is java.net.BindException -> "Вход уже открыт. Закройте предыдущую попытку."
                    is java.net.SocketTimeoutException -> "Время ожидания истекло."
                    is ProviderException.Network -> "Нет связи с сервисом входа."
                    is ProviderException.Http -> "Сервис входа отклонил запрос."
                    is ProviderException.MalformedResponse -> "Не удалось подтвердить профиль."
                    is java.io.IOException -> "Ошибка соединения или сохранения."
                    else -> "Не удалось завершить вход."
                })
            }
        }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        _signIn.value = SignInState.Idle
    }

    fun signOut() = draft.edit { it.signedOut() }

    fun save(onSaved: () -> Unit) {
        val current = draft.current?.takeIf { it.canSave } ?: return
        viewModelScope.launch {
            val profile = current.toProfile(settings.current().provider(current.id)?.chatGptAuth)
            settings.upsertProvider(profile)
            draft.markSaved()
            appScope.launch { catalog.refreshQuietly(profile) }
            onSaved()
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val id = draft.current?.id ?: return onDeleted()
        viewModelScope.launch {
            settings.deleteProvider(id)
            catalog.forget(id)
            onDeleted()
        }
    }
}
