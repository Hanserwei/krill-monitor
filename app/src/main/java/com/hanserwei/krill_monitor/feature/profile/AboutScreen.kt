package com.hanserwei.krill_monitor.feature.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.BuildConfig
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillListItem
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.ui.ErrorState
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.TextSkeleton
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
enum class License(val file: String, val title: Int) {
    Mit("MIT-LICENSE.txt", R.string.mit),
    Apache("Apache-2.0.txt", R.string.apache),
    Notices("ThirdPartyNotices.md", R.string.notices),
}

@Composable
fun AboutScreen(onCopy: (String) -> Unit, onProject: () -> Unit, onLicense: (License) -> Unit) {
    PageColumn {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(painterResource(R.drawable.krill_logo), contentDescription = null, modifier = Modifier.size(72.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.about_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onCopy(BuildConfig.VERSION_NAME) }) {
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME))
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(R.string.copy_version),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        KrillListItem(
            title = stringResource(R.string.project),
            icon = Icons.Rounded.Code,
            trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
            onClick = onProject,
        )
        KrillSection(stringResource(R.string.licenses)) {
            License.entries.forEachIndexed { index, license ->
                KrillListItem(
                    title = stringResource(license.title),
                    icon = Icons.Rounded.Description,
                    onClick = { onLicense(license) },
                    index = index, count = License.entries.size,
                )
            }
        }
    }
}

@Composable
fun LicenseScreen(license: License) {
    val assets = LocalContext.current.assets
    var attempt by remember { mutableIntStateOf(0) }
    val result by produceState<Result<String>?>(null, license, attempt) {
        value = null
        value = withContext(Dispatchers.IO) {
            try {
                Result.success(assets.open("licenses/${license.file}").bufferedReader().use { it.readText() })
            } catch (error: IOException) {
                Result.failure(error)
            }
        }
    }
    val document = result
    when {
        document == null -> TextSkeleton()
        document.isFailure -> ErrorState(stringResource(R.string.license_error)) { attempt++ }
        else -> PageColumn {
            val text = remember(document, license) {
                val source = document.getOrThrow()
                if (license == License.Notices) {
                    formatNotices(source)
                } else {
                    // Allow the phone to wrap paragraphs without changing the packaged license.
                    AnnotatedString(source.trim().split("\n\n").joinToString("\n\n") { paragraph ->
                        paragraph.lineSequence().joinToString(" ") { it.trim() }
                    })
                }
            }
            SelectionContainer(Modifier.pointerHoverIcon(PointerIcon.Text)) { Text(text, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

// The bundled notice uses only headings, list items and inline links.
private fun formatNotices(source: String) = buildAnnotatedString {
    val link = Regex("""\[([^]]+)]\(([^)]+)\)""")
    val style = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))
    for (line in source.lineSequence().drop(1)) {
        if (line.isBlank()) continue
        if (length > 0) append("\n\n")
        if (line.startsWith("## ")) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line.removePrefix("## ")) }
            continue
        }
        val text = line.removePrefix("- ")
        var start = 0
        for (match in link.findAll(text)) {
            append(text.substring(start, match.range.first))
            val (label, url) = match.destructured
            if (url.startsWith("https://")) {
                withLink(LinkAnnotation.Url(url, style)) { append(label) }
            } else {
                append(label)
            }
            start = match.range.last + 1
        }
        append(text.substring(start))
    }
}
