package com.aurral.tv.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.R
import com.aurral.tv.core.ApiException
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.withProxyHeaders
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.aurral.tv.core.Bootstrap
import com.aurral.tv.core.LoginResponse
import com.aurral.tv.core.Session
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.TextInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Step { Address, Headers, Password, Code }

/**
 * Finds the server, then signs in. Typing with a remote is slow, so the
 * address is all that's needed for a server without sign-in, and a pairing
 * code is offered for accounts that only sign in with SSO.
 */
@Composable
fun ConnectScreen() {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val signedOutReason by app.signedOutReason.collectAsState()

    val addingServer by app.addingServer.collectAsState()

    var address by rememberSaveable { mutableStateOf(if (app.addingServer.value) "" else app.store.lastAddress) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var step by rememberSaveable { mutableStateOf(Step.Address) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var server by remember { mutableStateOf<Pair<String, Bootstrap>?>(null) }
    // Headers for a proxy in front of the server, such as Cloudflare Access.
    var headers by remember { mutableStateOf(emptyMap<String, String>()) }

    val addressFocus = remember { FocusRequester() }
    val userFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val codeFocus = remember { FocusRequester() }

    fun finish(serverUrl: String, boot: Bootstrap, login: LoginResponse?) {
        app.signIn(
            Session(
                serverUrl = serverUrl,
                token = login?.token,
                user = login?.user ?: boot.user,
                features = boot.api?.features.orEmpty(),
                serverVersion = boot.appVersion,
                headers = headers,
            ),
        )
    }

    fun connect() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val probe = AurralApi.probe(app.http, address, headers)
                server = probe.serverUrl to probe.bootstrap
                if (!probe.bootstrap.authRequired) {
                    finish(probe.serverUrl, probe.bootstrap, null)
                } else {
                    step = if (probe.bootstrap.oidcOnly && probe.bootstrap.hasFeature("pairing")) Step.Code else Step.Password
                }
            } catch (e: ApiException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    fun signIn() {
        val (serverUrl, boot) = server ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val host = setOfNotNull(serverUrl.toHttpUrlOrNull()?.host)
                val api = AurralApi(app.http.withProxyHeaders(host, headers), serverUrl)
                val login = if (step == Step.Code) api.pair(code.trim()) else api.login(username.trim(), password)
                finish(serverUrl, boot, login)
            } catch (e: ApiException) {
                error = when {
                    e.status == 401 && step == Step.Code -> "That code is wrong or has expired. Make a new one."
                    e.status == 401 -> "Wrong username or password."
                    e.code == "password_sign_in_disabled" -> "This server only signs in with SSO. Use a pairing code."
                    else -> e.message
                }
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(step) {
        delay(80)
        runCatching {
            when (step) {
                Step.Address -> addressFocus.requestFocus()
                Step.Headers -> Unit
                Step.Password -> (if (username.isBlank()) userFocus else passwordFocus).requestFocus()
                Step.Code -> codeFocus.requestFocus()
            }
        }
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 96.dp, vertical = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(140.dp))
            Text("Aurral TV", style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(12.dp))
            Text(
                "Your music, from your own server, on the big screen.",
                style = MaterialTheme.typography.titleMedium,
                color = AurralColors.Subtle,
            )
            Spacer(Modifier.height(28.dp))
            Text(
                "Tip: type with your phone. In the Google TV app, open the remote and tap the keyboard.",
                style = MaterialTheme.typography.bodyMedium,
                color = AurralColors.Tertiary,
            )
        }
        Spacer(Modifier.width(64.dp))
        // Under the fields and above the buttons, where it's seen however much
        // is below. The column scrolls if a long message still doesn't fit.
        val problem: @Composable () -> Unit = {
            val message = error ?: signedOutReason
            if (message != null) {
                Text(message, style = MaterialTheme.typography.bodyLarge, color = if (error != null) AurralColors.Error else AurralColors.Warning)
            }
        }
        // The padding gives a focused button at the edge room to grow.
        Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (step) {
                Step.Address -> {
                    Text(if (addingServer) "Add another server" else "Connect to your server", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (addingServer) {
                            "The address of your second Aurral server, like 192.168.1.20:3002. Change between servers later with Switch user."
                        } else {
                            "The address you open Aurral at, like 192.168.1.20:3001 or music.example.com."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = AurralColors.Subtle,
                    )
                    TextInput(
                        address,
                        { address = it },
                        "Server address",
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                        onSubmit = ::connect,
                        focusRequester = addressFocus,
                    )
                    problem()
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ActionButton(if (busy) "Connecting…" else "Connect", null, ::connect, emphasized = true, enabled = !busy)
                        ActionButton(
                            if (headers.isEmpty()) "Proxy headers" else "Proxy headers (${headers.size})",
                            null,
                            { step = Step.Headers; error = null },
                        )
                    }
                    // Users already signed in on this TV, so adding one can be undone.
                    val accounts by app.store.accounts.collectAsState()
                    if (accounts.isNotEmpty()) {
                        Text("Or continue as", style = MaterialTheme.typography.titleMedium, color = AurralColors.Subtle, modifier = Modifier.padding(top = 12.dp))
                        val severalServers = accounts.distinctBy { it.serverUrl }.size > 1
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            accounts.forEach { account ->
                                val label = if (severalServers && account.user != null) "${account.displayName} · ${account.address}" else account.displayName
                                ActionButton(label, Icons.Person, { app.switchTo(account) })
                            }
                        }
                    }
                }
                Step.Headers -> {
                    Text("Proxy headers", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Only needed when a proxy in front of Aurral asks for its own headers, such as Cloudflare Access service tokens.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AurralColors.Subtle,
                    )
                    HeaderEditor(headers) { headers = it }
                    ActionButton("Done", Icons.Check, { step = Step.Address }, emphasized = true)
                }
                Step.Password, Step.Code -> {
                    val boot = server?.second
                    Text("Sign in", style = MaterialTheme.typography.headlineSmall)
                    Text(server?.first.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = AurralColors.Subtle)
                    if (step == Step.Password) {
                        TextInput(username, { username = it }, "Username", imeAction = ImeAction.Next, onSubmit = { runCatching { passwordFocus.requestFocus() } }, focusRequester = userFocus)
                        TextInput(password, { password = it }, "Password", password = true, imeAction = ImeAction.Done, onSubmit = ::signIn, focusRequester = passwordFocus)
                    } else {
                        Text(
                            "Make a pairing code on a device that's signed in, then enter it here. Codes last 10 minutes.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = AurralColors.Subtle,
                        )
                        TextInput(code, { code = it.uppercase() }, "Pairing code", keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done, onSubmit = ::signIn, focusRequester = codeFocus)
                    }
                    problem()
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ActionButton(if (busy) "Signing in…" else "Sign in", null, ::signIn, emphasized = true, enabled = !busy)
                        if (boot?.hasFeature("pairing") == true && boot.oidcOnly.not()) {
                            ActionButton(
                                if (step == Step.Password) "Use a pairing code" else "Use a password",
                                null,
                                { step = if (step == Step.Password) Step.Code else Step.Password; error = null },
                            )
                        }
                        ActionButton("Change server", null, { step = Step.Address; error = null })
                    }
                }
            }
        }
    }
}
