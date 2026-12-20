package com.gregmking.earnest.feature.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import com.gregmking.earnest.R
import com.gregmking.earnest.data.network.FeedLogin
import com.gregmking.earnest.data.network.LoginRequired

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedLoginDialog(request: LoginRequired, dismiss: () -> Unit, submit: (FeedLogin) -> Unit) {
    var user by remember(request) { mutableStateOf("") }
    val password = remember(request) { TextFieldState() }
    val passwordFocus = remember { FocusRequester() }
    val valid = user.isNotBlank() && ':' !in user
    fun signIn() {
        if (valid) submit(FeedLogin(request.space, user, password.text.toString()))
    }
    AlertDialog(
        onDismissRequest = dismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn,
        ),
        title = { Text(stringResource(R.string.private_feed)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(request.space.origin)
                if (request.rejected) Text(stringResource(R.string.login_failed), color = MaterialTheme.colorScheme.error)
                OutlinedTextField(user, { user = it }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { passwordFocus.requestFocus() }),
                    isError = ':' in user,
                    supportingText = if (':' in user) ({ Text(stringResource(R.string.invalid_user)) }) else null,
                    label = { Text(stringResource(R.string.username)) })
                OutlinedSecureTextField(state = password, modifier = Modifier.focusRequester(passwordFocus),
                    onKeyboardAction = { signIn() },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    label = { Text(stringResource(R.string.password)) })
            }
        },
        confirmButton = {
            TextButton(::signIn, enabled = valid) {
                Text(stringResource(R.string.sign_in))
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
