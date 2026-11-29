package com.scrobblestats.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.scrobblestats.app.R
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.ui.theme.LocalAccent

@Composable
fun AlbumGrid(albums: List<RankedItem>, columns: Int = 3, max: Int = 15, onOpen: ((RankedItem) -> Unit)? = null) {
    val accent = LocalAccent.current
    val items = albums.take(max)
    if (items.isEmpty()) { EmptyHint(stringResource(R.string.empty_albums)); return }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEachIndexed { row, chunk ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chunk.forEachIndexed { col, album ->
                    val rank = row * columns + col + 1
                    val description = stringResource(R.string.a11y_album_tile, rank, album.name, album.subtitle.orEmpty(), album.plays.fmt())
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                            .clearAndSetSemantics { contentDescription = description }
                            .then(if (onOpen != null) Modifier.clickable { onOpen(album) } else Modifier)
                    ) {
                        Artwork(album.imageUrl, album.name, Modifier.fillMaxSize(), lookup = album.artKey())
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f))
                            )
                        )
                        Surface(
                            color = Color.Black.copy(alpha = 0.72f), shape = RoundedCornerShape(50),
                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                        ) {
                            Text(
                                album.plays.fmt(), color = accent, style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                        Text(
                            "$rank", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                        )
                        Column(Modifier.align(Alignment.BottomStart).padding(7.dp)) {
                            Text(album.name, color = Color.White, style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            album.subtitle?.let {
                                Text(it, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
