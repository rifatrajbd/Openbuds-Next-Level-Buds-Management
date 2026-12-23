package com.openbuds.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.openbuds.app.R

const val SOURCE_PAGE = "https://github.com/rifatrajbd/Openbuds-Next-Level-Buds-Management"
const val TUNED_PAGE = "https://github.com/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince"

/** The person behind the app. */
@Composable
fun AboutScreen(version: String, onLink: (String) -> Unit, onBack: () -> Unit) = Page("About me", onBack) {
    @Composable
    fun Link(title: String, detail: String, icon: ImageVector, url: String) =
        Row(title, Modifier.clickable { onLink(url) }, detail, icon) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Cookie(Modifier.size(184.dp)) {
            Image(painterResource(R.drawable.author), "Photo of Md Rifat Hossan", Modifier.size(148.dp).clip(CircleShape))
        }
        Spacer(Modifier.height(16.dp))
        Text("Md Rifat Hossan", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Student at IUBAT  ·  Dhaka", style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SectionTitle("Find me")
    RowGroup(listOf(
        { Link("GitHub", "rifatrajbd", Icons.Rounded.Code, "https://github.com/rifatrajbd") },
        { Link("Website", "rifatraj.com", Icons.Rounded.Language, "https://rifatraj.com") },
    ))
    SectionTitle("My apps")
    RowGroup(listOf(
        { Link("OpenBuds $version", "Source code, under the MIT license", Icons.Rounded.Headphones, SOURCE_PAGE) },
        { Link("Tuned Music", "A music player that works with OpenBuds", Icons.Rounded.MusicNote, TUNED_PAGE) },
    ))
    Explanation("OpenBuds is an independent app, not made or endorsed by realme. Product names and pictures belong to realme.")
}
