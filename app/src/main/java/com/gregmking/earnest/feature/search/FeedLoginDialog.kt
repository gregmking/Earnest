package com.gregmking.earnest.feature.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import com.gregmking.earnest.R
import com.gregmking.earnest.data.network.FeedLogin
import com.gregmking.earnest.data.network.LoginRequired

@Composable
internal fun FeedLoginDialog(request: LoginRequired, dismiss: () -> Unit, submit: (FeedLogin) -> Unit) {
    var user by remember(request) { mutableStateOf("") }
    var password by remember(request) { mutableStateOf("") }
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
                OutlinedTextField(user, { user = it }, singleLine = true, label = { Text(stringResource(R.string.username)) })
                OutlinedTextField(password, { password = it }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    label = { Text(stringResource(R.string.password)) })
            }
        },
        confirmButton = {
            TextButton({ submit(FeedLogin(request.space, user, password)) }, enabled = user.isNotBlank() && ':' !in user) {
                Text(stringResource(R.string.sign_in))
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
