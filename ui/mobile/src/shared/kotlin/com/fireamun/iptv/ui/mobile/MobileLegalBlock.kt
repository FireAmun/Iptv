package com.fireamun.iptv.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fireamun.iptv.core.designsystem.LegalBlock
import com.fireamun.iptv.core.designsystem.cinemaPalette

/** One block of a legal document, on the phone and on Windows. */
@Composable
internal fun MobileLegalBlock(block: LegalBlock) {
    val p = cinemaPalette()
    when (block) {
        is LegalBlock.Title -> Text(block.text, fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        is LegalBlock.Heading -> Text(block.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() })
        is LegalBlock.Paragraph -> Text(block.text, style = MaterialTheme.typography.bodyMedium)
        is LegalBlock.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("•", style = MaterialTheme.typography.bodyMedium, color = p.focus)
            Text(block.text, style = MaterialTheme.typography.bodyMedium)
        }
        is LegalBlock.License -> Text(block.text, style = MaterialTheme.typography.bodySmall, color = p.muted)
    }
}
