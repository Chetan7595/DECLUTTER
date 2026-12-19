package app.declutter.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.declutter.domain.model.FileCategory
import app.declutter.domain.model.ScannedFile
import app.declutter.ui.theme.color
import app.declutter.util.Format

/** A selectable file with its size, age and folder. Photos and videos show a thumbnail; tap it or the open icon to view the file. */
@Composable
fun FileRow(
    file: ScannedFile,
    selected: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    showFolder: Boolean = true,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.surfaceContainerLowest,
            )
            .clickable(onClick = onToggle)
            .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        val preview = file.category == FileCategory.PICTURES || file.category == FileCategory.VIDEOS
        if (preview) {
            Thumbnail(
                file.path,
                Modifier
                    .size(44.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClickLabel = "Open ${file.name}", onClick = onOpen),
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(file.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The thumbnail already shows what it is; keep the room for the date.
                if (!preview) {
                    Pill(file.category.label, file.category.color())
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    "Changed ${Format.ago(file.lastModified)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (showFolder) {
                Text(
                    file.folder.substringAfter("/emulated/0", file.folder).ifEmpty { "/" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(Format.bytes(file.size), fontWeight = FontWeight.SemiBold)
        IconButton(onClick = onOpen) {
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open ${file.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
