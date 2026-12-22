package com.aurral.tv.ui.screens

import androidx.compose.runtime.Composable
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.MenuItem

/** Opens the choice of users on this TV, on any server, for the side menu and Settings. */
@Composable
fun switchUserMenu(): () -> Unit {
    val app = LocalApp.current
    val player = LocalPlayer.current
    val menu = LocalMenu.current
    val session = LocalSession.current
    return {
        val accounts = app.store.accounts.value
        val severalServers = accounts.any { it.serverUrl != session.serverUrl }
        menu.show(
            "Switch from ${session.displayName}",
            buildList {
                accounts.forEach { account ->
                    val label = if (severalServers && account.user != null) "${account.displayName} · ${account.address}" else account.displayName
                    add(MenuItem(label, Icons.Person) {
                        player.stop()
                        app.switchTo(account)
                    })
                }
                // A server without sign-in has no other users to add.
                if (session.user != null) {
                    add(MenuItem("Add another user", Icons.Add) {
                        player.stop()
                        app.addUser()
                    })
                }
                add(MenuItem("Add user on another server", Icons.Add) {
                    player.stop()
                    app.addUser(otherServer = true)
                })
                add(MenuItem("Cancel", null) {})
            },
        )
    }
}
