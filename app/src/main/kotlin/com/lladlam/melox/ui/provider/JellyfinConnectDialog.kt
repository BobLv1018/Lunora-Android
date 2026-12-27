package com.lladlam.melox.ui.provider

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.R
import com.lladlam.melox.core.provider.jellyfin.JellyfinApiClient
import com.lladlam.melox.core.provider.jellyfin.JellyfinSessionStore
import com.lladlam.melox.core.provider.jellyfin.jellyfinCertificateLabel
import com.lladlam.melox.core.provider.jellyfin.readJellyfinCertificate
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.glass.MeloXGlassButtonStyle
import com.lladlam.melox.ui.glass.MeloXGlassDialog
import com.lladlam.melox.ui.glass.MeloXGlassTextField
import com.lladlam.melox.ui.glass.MeloXGlassToggle
import com.lladlam.melox.ui.onUiFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** All entry points use one short-lived form. Do not save passwords as UI state across re-creation. */
@Composable
internal fun JellyfinConnectDialog(
    onDismiss: () -> Unit,
    onChanged: (signedIn: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    val scope = rememberCoroutineScope()
    var connection by remember { mutableStateOf<Job?>(null) }
    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var allowHttp by remember { mutableStateOf(false) }
    var certificateText by remember { mutableStateOf<String?>(null) }
    var loadedSnapshot by remember { mutableStateOf<String?>(null) }
    var connected by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        ready = false
        password = ""
        val (snapshot, session) = withContext(Dispatchers.IO) {
            val data = JellyfinSessionStore.snapshot(context)
            data to JellyfinSessionStore.decode(data)
        }
        connected = session.isLoggedIn
        loadedSnapshot = snapshot
        serverUrl = session.serverUrl
        username = session.userName
        allowHttp = session.trustUserServer && session.serverUrl.startsWith("http://", true)
        certificateText = session.certificate
        ready = true
    }
    fun close() {
        connection?.cancel()
        password = ""
        onDismiss()
    }

    val editable = ready && !busy
    val certificateFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null || !editable) return@rememberLauncherForActivityResult
        val server = serverUrl
        val pickerError = uiResources.getString(R.string.provider_jellyfin_cert_error)
        scope.launch {
            ready = false
            try {
                val certificate = withContext(Dispatchers.IO) {
                    val source = requireNotNull(context.contentResolver.openInputStream(uri))
                    readJellyfinCertificate(source)
                }
                if (server == serverUrl) {
                    certificateText = certificate
                    errorText = null
                }
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                errorText = pickerError
            } finally {
                ready = true
            }
        }
    }
    MeloXGlassDialog(visible = true, scrollBody = true, onDismiss = ::close) {
        Text(stringResource(R.string.provider_connect_jellyfin), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.provider_jellyfin_hint), modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f), fontSize = 13.sp, lineHeight = 19.sp)
        MeloXGlassTextField(serverUrl, {
            serverUrl = it
            allowHttp = false
            certificateText = null
            errorText = null
            password = ""
        }, Modifier.fillMaxWidth().padding(top = 12.dp), placeholder = { Text("https://music.example.com") }, enabled = editable)
        MeloXGlassTextField(username, { username = it; errorText = null }, Modifier.fillMaxWidth().padding(top = 10.dp), placeholder = { Text(stringResource(R.string.provider_username)) }, enabled = editable)
        MeloXGlassTextField(
            password, { password = it; errorText = null }, Modifier.fillMaxWidth().padding(top = 10.dp),
            placeholder = { Text(stringResource(R.string.provider_password)) },
            enabled = editable,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
        )
        if (serverUrl.trim().startsWith("http://", ignoreCase = true)) {
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp).clickable(enabled = editable) { allowHttp = !allowHttp },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MeloXGlassToggle(checked = allowHttp, enabled = editable, onCheckedChange = { allowHttp = it })
                Text(
                    stringResource(R.string.provider_jellyfin_insecure),
                    modifier = Modifier.padding(start = 10.dp).weight(1f),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .78f),
                    fontSize = 13.sp, lineHeight = 18.sp,
                )
            }
        } else if (serverUrl.trim().startsWith("https://", ignoreCase = true)) {
            val certificate = certificateText
            val label = remember(certificate) {
                certificate?.let { runCatching { jellyfinCertificateLabel(it) }.getOrNull() }
            }
            MeloXGlassButton(
                enabled = editable, modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                style = MeloXGlassButtonStyle.Plain,
                onClick = {
                    if (certificate != null) { certificateText = null; errorText = null }
                    else runCatching { certificateFile.launch("*/*") }.onFailure {
                        errorText = uiResources.getString(R.string.provider_jellyfin_cert_error)
                    }
                },
            ) {
                Text(if (label == null) stringResource(R.string.provider_jellyfin_cert_add)
                    else stringResource(R.string.provider_jellyfin_cert_remove, label), fontSize = 13.sp)
            }
        }
        errorText?.let { Text(it, Modifier.padding(top = 7.dp), color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MeloXGlassButton(onClick = {
                if (connected && !busy) {
                    if (JellyfinSessionStore.clearIfCurrent(context, loadedSnapshot)) onChanged(false)
                }
                close()
            }, enabled = ready, modifier = Modifier.weight(1f), style = MeloXGlassButtonStyle.Plain) {
                Text(stringResource(if (connected && !busy) R.string.provider_logout else R.string.action_cancel))
            }
            MeloXGlassButton(
                onClick = {
                    // Freeze the inputs for this request and reject a late response after account changes.
                    if (!ready || busy) return@MeloXGlassButton
                    busy = true
                    errorText = null
                    val expectedSnapshot = loadedSnapshot
                    val requestUrl = serverUrl.trim()
                    val requestUser = username.trim()
                    val requestPassword = password
                    val requestTrust = allowHttp
                    val requestCertificate = certificateText
                    connection = scope.launch {
                        runCatching {
                            require(requestUrl.startsWith("http://", true) || requestUrl.startsWith("https://", true)) { uiResources.getString(R.string.provider_invalid_server) }
                            require(!requestUrl.startsWith("http://", true) || requestTrust) { uiResources.getString(R.string.provider_jellyfin_insecure) }
                            require(requestUser.isNotBlank()) { uiResources.getString(R.string.provider_username_required) }
                            withContext(Dispatchers.IO) {
                                JellyfinApiClient(
                                    com.lladlam.melox.core.network.MeloXHttpClient.shared,
                                    trustUserServer = requestTrust,
                                    certificate = requestCertificate,
                                ).authenticate(requestUrl, requestUser, requestPassword)
                                    .also {
                                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                        JellyfinSessionStore.write(context, it, expectedSnapshot)
                                    }
                            }
                        }.onSuccess {
                            password = ""
                            onChanged(true)
                            onDismiss()
                        }.onUiFailure { error ->
                            busy = false
                            errorText = when (error) {
                                is javax.net.ssl.SSLException, is java.security.cert.CertificateException ->
                                    uiResources.getString(R.string.provider_jellyfin_cert_error)
                                is java.io.IOException, is IllegalArgumentException, is IllegalStateException ->
                                    error.message ?: uiResources.getString(R.string.provider_jellyfin_failed)
                                else -> uiResources.getString(R.string.provider_jellyfin_failed)
                            }
                        }
                    }
                },
                enabled = editable, modifier = Modifier.weight(1f), style = MeloXGlassButtonStyle.BorderedProminent,
            ) { Text(if (busy) stringResource(R.string.provider_connecting) else stringResource(R.string.provider_connect)) }
        }
    }
}
