package dev.huecoder.md3agent.feature.settings

import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.Key
import dev.huecoder.md3agent.R
import dev.huecoder.md3agent.data.settings.ChatGptAuth

@Composable
internal fun ChatGptSignInCard(
    auth: ChatGptAuth?,
    state: SignInState,
    onSignIn: () -> Unit,
    onBrowser: ((String) -> Unit) -> Unit,
    saved: Boolean,
    onCancel: () -> Unit,
    onSignOut: () -> Unit,
    shape: Shape,
) {
    val uriHandler = LocalUriHandler.current
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val service = android.content.Intent(app, dev.huecoder.md3agent.LoginWait::class.java)
    androidx.compose.runtime.DisposableEffect(state) {
        onDispose { if (state is SignInState.Browser) app.stopService(service) }
    }
    when {
        auth != null -> SettingCard(
            icon = MaterialSymbols.Rounded.Key,
            title = stringResource(R.string.chatgpt_signed_in),
            summary = if (saved) "Профиль сохранён" else "Нажмите «Сохранить»",
            shape = shape,
            trailing = { TextButton(onClick = onSignOut) { Text(stringResource(R.string.chatgpt_sign_out)) } },
        )
        state is SignInState.Browser -> SettingCard(
            icon = MaterialSymbols.Rounded.Key,
            title = "Ожидаю подтверждения в браузере",
            summary = "После входа вернитесь в MD3 Agent",
            shape = shape,
            trailing = { TextButton(onClick = onCancel) { Text(stringResource(R.string.chatgpt_cancel)) } },
        )
        state is SignInState.Waiting -> SettingCard(
            icon = MaterialSymbols.Rounded.Key,
            title = state.code.userCode,
            summary = stringResource(R.string.chatgpt_code_hint),
            shape = shape,
            trailing = { TextButton(onClick = onCancel) { Text(stringResource(R.string.chatgpt_cancel)) } },
            below = {
                FilledTonalButton(onClick = { uriHandler.openUri(state.code.verificationUrl) }) {
                    Text(stringResource(R.string.chatgpt_open_page))
                }
            },
        )
        state is SignInState.Requesting -> SettingCard(
            icon = MaterialSymbols.Rounded.Key,
            title = stringResource(R.string.chatgpt_sign_in_title),
            shape = shape,
            trailing = { LoadingIndicator() },
        )
        else -> SettingCard(
            icon = MaterialSymbols.Rounded.Key,
            title = stringResource(R.string.chatgpt_sign_in_title),
            summary = (state as? SignInState.Failed)?.reason
                ?: stringResource(R.string.chatgpt_sign_in_summary),
            summaryColor = if (state is SignInState.Failed) MaterialTheme.colorScheme.error else null,
            shape = shape,
            below = {
                androidx.compose.foundation.layout.Column {
                    FilledTonalButton(onClick = { onBrowser { url -> runCatching { app.startForegroundService(service) }; uriHandler.openUri(url) } }) {
                        Text("Войти через браузер без кода")
                    }
                    TextButton(onClick = onSignIn) { Text("Войти по коду") }
                }
            },
        )
    }
}
