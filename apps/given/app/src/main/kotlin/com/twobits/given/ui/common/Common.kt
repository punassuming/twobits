package com.twobits.given.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.twobits.design.TwoBitsSpacing
import com.twobits.given.domain.IrsCheck
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "Dec 14" this year, "Dec 14, 2025" otherwise. */
fun dayLabel(epochDay: Long): String {
    val date = LocalDate.ofEpochDay(epochDay)
    val pattern = if (date.year == LocalDate.now().year) "MMM d" else "MMM d, yyyy"
    return date.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
}

/** One IRS check with a tick when it's met and a mark when something's needed. */
@Composable
fun CheckRow(check: IrsCheck) {
    Row(horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item), verticalAlignment = Alignment.Top) {
        Icon(
            if (check.ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
            contentDescription = if (check.ok) "Met" else "Needed",
            tint = if (check.ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(check.text, style = MaterialTheme.typography.bodyMedium)
    }
}
