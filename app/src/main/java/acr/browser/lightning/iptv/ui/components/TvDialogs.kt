package acr.browser.lightning.iptv.ui.components

import acr.browser.lightning.iptv.data.SavedPlaylistSource
import acr.browser.lightning.iptv.data.TvChannel
import acr.browser.lightning.iptv.ui.theme.BrassAccentText
import acr.browser.lightning.iptv.ui.theme.BrassDark
import acr.browser.lightning.iptv.ui.theme.BrassLight
import acr.browser.lightning.iptv.ui.theme.BrassMid
import acr.browser.lightning.iptv.ui.theme.BrassTextOnGold
import acr.browser.lightning.iptv.ui.theme.CairoFamily
import acr.browser.lightning.iptv.ui.theme.CrtPhosphorBright
import acr.browser.lightning.iptv.ui.theme.CrtPhosphorGreen
import acr.browser.lightning.iptv.ui.theme.ShareTechMonoFamily
import acr.browser.lightning.iptv.ui.theme.StatusErrorRed
import acr.browser.lightning.iptv.ui.theme.TextDimLabel
import acr.browser.lightning.iptv.ui.theme.TextEngraved
import acr.browser.lightning.iptv.ui.theme.TextSilver
import acr.browser.lightning.iptv.ui.theme.TvChassisDark
import acr.browser.lightning.iptv.ui.theme.TvChassisPanel
import acr.browser.lightning.iptv.ui.theme.TvChassisSurface
import acr.browser.lightning.iptv.ui.theme.TvGrooveBorder
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

@Composable
fun PlaylistUrlDialog(
    initialUrl: String,
    savedSources: List<SavedPlaylistSource>,
    isLoading: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSubmitUrl: (String) -> Unit
) {
    var urlInput by remember(initialUrl) { mutableStateOf(initialUrl) }
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        containerColor = TvChassisSurface,
        titleContentColor = BrassLight,
        textContentColor = TextSilver,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = BrassLight
                )
                Text(
                    text = "تحميل قائمة IPTV من رابط",
                    fontFamily = CairoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "أدخل رابط قائمة M3U / M3U8 أو رابط بث مباشر:",
                    fontFamily = CairoFamily,
                    fontSize = 13.sp,
                    color = TextEngraved
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = {
                        Text(
                            text = "https://example.com/playlist.m3u8",
                            fontFamily = ShareTechMonoFamily,
                            fontSize = 12.sp,
                            color = TextDimLabel
                        )
                    },
                    singleLine = true,
                    enabled = !isLoading,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text?.trim()
                                if (!pasted.isNullOrEmpty()) {
                                    urlInput = pasted
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = "لصق",
                                tint = BrassAccentText
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BrassLight,
                        unfocusedBorderColor = TvGrooveBorder,
                        focusedTextColor = TextSilver,
                        unfocusedTextColor = TextSilver,
                        cursorColor = BrassLight
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("playlist_url_input")
                )

                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        color = StatusErrorRed,
                        fontFamily = CairoFamily,
                        fontSize = 12.sp
                    )
                }

                val recentUrls = savedSources.filter { it.isUrl }
                if (recentUrls.isNotEmpty()) {
                    Text(
                        text = "الروابط السابقة:",
                        fontFamily = CairoFamily,
                        fontSize = 12.sp,
                        color = BrassAccentText
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        recentUrls.take(3).forEach { saved ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isLoading) {
                                        urlInput = saved.source
                                        onSubmitUrl(saved.source)
                                    },
                                color = TvChassisDark,
                                border = BorderStroke(1.dp, TvGrooveBorder),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Link,
                                        contentDescription = null,
                                        tint = BrassMid,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = saved.title,
                                            color = TextSilver,
                                            fontFamily = CairoFamily,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${saved.channelCount} قناة",
                                            color = TextDimLabel,
                                            fontFamily = CairoFamily,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmitUrl(urlInput) },
                enabled = !isLoading && urlInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrassMid,
                    contentColor = BrassTextOnGold
                ),
                modifier = Modifier.testTag("confirm_url_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = BrassTextOnGold,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = if (isLoading) "جاري التحميل..." else "تشغيل القائمة",
                    fontFamily = CairoFamily,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isLoading
            ) {
                Text(
                    text = "إلغاء",
                    color = TextEngraved,
                    fontFamily = CairoFamily
                )
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelsBottomSheet(
    channels: List<TvChannel>,
    currentChannelIndex: Int,
    onSelectChannel: (Int) -> Unit,
    onPickM3uFile: () -> Unit,
    onOpenUrlDialog: () -> Unit,
    onClearPlaylist: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf("الكل") }

    val groups = remember(channels) {
        listOf("الكل") + channels.map { it.groupTitle }.distinct()
    }

    val filtered = remember(channels, searchQuery, selectedGroup) {
        channels.mapIndexed { idx, ch -> idx to ch }.filter { (_, ch) ->
            val matchesGroup = selectedGroup == "الكل" || ch.groupTitle == selectedGroup
            val matchesQuery = searchQuery.isBlank() ||
                ch.name.contains(searchQuery, ignoreCase = true) ||
                ch.groupTitle.contains(searchQuery, ignoreCase = true) ||
                ch.number.toString().contains(searchQuery)
            matchesGroup && matchesQuery
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = TvChassisSurface,
        contentColor = TextSilver
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 320.dp, max = 580.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tv,
                        contentDescription = null,
                        tint = BrassLight
                    )
                    Text(
                        text = "قائمة القنوات (${channels.size})",
                        fontFamily = CairoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = BrassLight
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (channels.isNotEmpty()) {
                        IconButton(
                            onClick = onClearPlaylist,
                            modifier = Modifier.testTag("clear_playlist_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "مسح القائمة",
                                tint = StatusErrorRed
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "إغلاق",
                            tint = TextEngraved
                        )
                    }
                }
            }

            if (channels.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LiveTv,
                        contentDescription = null,
                        tint = CrtPhosphorGreen,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "لا توجد قنوات محملة حالياً",
                        fontFamily = CairoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = TextSilver
                    )
                    Text(
                        text = "قم باستيراد ملف M3U من جهازك أو أضف رابط قائمة IPTV لبدء المشاهدة.",
                        fontFamily = CairoFamily,
                        fontSize = 13.sp,
                        color = TextEngraved,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Button(
                            onClick = {
                                onDismiss()
                                onPickM3uFile()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrassMid,
                                contentColor = BrassTextOnGold
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "ملف M3U",
                                fontFamily = CairoFamily,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onOpenUrlDialog()
                            },
                            border = BorderStroke(1.dp, BrassDark),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = BrassLight)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "رابط قائمة",
                                fontFamily = CairoFamily,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            text = "ابحث بالاسم أو رقم القناة...",
                            fontFamily = CairoFamily,
                            fontSize = 13.sp,
                            color = TextDimLabel
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = BrassAccentText
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BrassLight,
                        unfocusedBorderColor = TvGrooveBorder,
                        focusedTextColor = TextSilver,
                        unfocusedTextColor = TextSilver,
                        cursorColor = BrassLight
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("channel_search_input")
                )

                if (groups.size > 2) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        items(groups) { group ->
                            val isSelected = selectedGroup == group
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedGroup = group },
                                label = {
                                    Text(
                                        text = group,
                                        fontFamily = CairoFamily,
                                        fontSize = 12.sp
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = TvChassisDark,
                                    labelColor = TextEngraved,
                                    selectedContainerColor = BrassMid,
                                    selectedLabelColor = BrassTextOnGold
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = TvGrooveBorder,
                                    selectedBorderColor = BrassLight
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(
                        items = filtered,
                        key = { _, item -> item.second.id }
                    ) { _, (originalIndex, channel) ->
                        val isPlaying = originalIndex == currentChannelIndex
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .testTag("channel_item_${channel.number}")
                                .clickable {
                                    onSelectChannel(originalIndex)
                                    onDismiss()
                                },
                            color = if (isPlaying) Color(0xFF1A291F) else TvChassisPanel,
                            border = BorderStroke(
                                1.dp,
                                if (isPlaying) CrtPhosphorGreen else TvGrooveBorder
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(
                                            if (isPlaying) CrtPhosphorGreen else TvChassisDark,
                                            CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = channel.number.toString().padStart(2, '0'),
                                        color = if (isPlaying) BrassTextOnGold else BrassLight,
                                        fontFamily = ShareTechMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }

                                if (!channel.logoUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = channel.logoUrl,
                                        contentDescription = channel.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black.copy(alpha = 0.35f))
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = channel.name,
                                        color = if (isPlaying) CrtPhosphorBright else TextSilver,
                                        fontFamily = CairoFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = channel.groupTitle,
                                        color = TextDimLabel,
                                        fontFamily = CairoFamily,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (isPlaying) {
                                    Text(
                                        text = "LIVE",
                                        color = CrtPhosphorBright,
                                        fontFamily = ShareTechMonoFamily,
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .border(
                                                1.dp,
                                                CrtPhosphorGreen,
                                                RoundedCornerShape(4.dp)
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "تشغيل",
                                        tint = BrassAccentText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}