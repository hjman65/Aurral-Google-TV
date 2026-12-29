package com.aurral.tv.ui.screens

import android.os.Build
import android.text.format.DateUtils
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.aurral.tv.BuildConfig
import com.aurral.tv.data.Problem
import com.aurral.tv.data.ProblemLog
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalSession

/** What went wrong lately, for the listener to put right or to show in a bug report. */
@Composable
internal fun ProblemsPage() {
    val app = LocalApp.current
    val session = LocalSession.current
    val context = LocalContext.current
    val all by app.problems.all.collectAsState()
    val owner = ProblemLog.ownerOf(session)
    val problems = all.filter { it.user == owner }

    SettingsList {
        item("title") {
            // What a bug report asks for, so one photo has it all.
            val about = listOfNotNull(
                "Aurral TV ${BuildConfig.VERSION_NAME}",
                session.serverVersion?.let { "Aurral $it" },
                "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
            )
            PageTitle("Recent problems", about.joinToString(" · "))
        }
        // One row for both, so the focus stays here when the list is cleared.
        item("clear") {
            val none = problems.isEmpty()
            SettingRow(
                if (none) "No problems" else "Clear the list",
                "problems:clear",
                onClick = if (none) null else ({ app.problems.clear(owner) }),
                icon = if (none) null else Icons.Close,
                body = if (none) "Songs that won't play and lost connections are listed here." else null,
                primary = none,
            )
        }
        if (problems.isEmpty()) return@SettingsList
        itemsIndexed(problems) { index, problem ->
            SettingRow(
                problem.song ?: "Playback",
                "problems:$index",
                onClick = null,
                value = whenOf(problem, context),
                body = problem.text,
                // Not "Clear the list": a second press of OK would wipe it.
                primary = index == 0,
            )
        }
        item("note") { SettingsNote("The last problems, kept on this TV only. For a bug report on GitHub, add a photo of this page.") }
    }
}

private fun whenOf(problem: Problem, context: android.content.Context): String {
    val today = DateUtils.isToday(problem.at)
    val flags = DateUtils.FORMAT_SHOW_TIME or if (today) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
    val time = DateUtils.formatDateTime(context, problem.at, flags)
    return listOfNotNull("${problem.times} times".takeIf { problem.times > 1 }, if (today) "Today $time" else time).joinToString(" · ")
}
