package app.declutter.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.declutter.domain.model.BeforeAfter
import app.declutter.ui.theme.StatusColors
import app.declutter.util.Format

/** Free space before and after a clean-up, as two bars. */
@Composable
fun BeforeAfterCard(change: BeforeAfter, trashBytes: Long) {
    SectionCard {
        Text("Free space", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            if (change.gained > 0) "${Format.bytes(change.gained)} more free than before cleaning" else "Free space didn't change",
            style = MaterialTheme.typography.bodySmall,
            color = if (change.gained > 0) StatusColors.Good else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        FreeBar("Before", change.freeBefore, change.totalBytes, MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        FreeBar("After", change.freeAfter, change.totalBytes, StatusColors.Good)
        if (trashBytes > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                "${Format.bytes(trashBytes)} in Declutter's trash still uses space until you empty it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FreeBar(label: String, free: Long, total: Long, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(52.dp))
        Column(Modifier.weight(1f)) {
            UsageBar(if (total > 0) free.toFloat() / total else 0f, color = color, height = 10.dp)
        }
        Spacer(Modifier.width(10.dp))
        Text(Format.bytes(free), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(64.dp))
    }
}
