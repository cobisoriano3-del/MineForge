package com.example.ui.screens

import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.R
import com.example.model.MCForgeUiState
import com.example.model.PrivateDnsState
import com.example.model.SiteSource
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusAmberContainer
import com.example.ui.theme.StatusEmerald

@Composable
fun BrowserChromeScreen(
    state: MCForgeUiState,
    webViewContainer: FrameLayout,
    onSelectSite: (SiteSource) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenMerger: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefreshOrStop: () -> Unit,
    onRegrantFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabState = state.activeTabState
    val animatedProgress by animateFloatAsState(
        targetValue = (tabState.progress.coerceIn(0, 100)) / 100f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "page_progress",
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Split top bar: brand + top actions + segmented site switcher
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val showDownloadsLabel = maxWidth >= 380.dp
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val iconPreview = if (LocalInspectionMode.current) {
                                painterResource(R.drawable.img_mcforge_icon)
                            } else {
                                null
                            }
                            AsyncImage(
                                model = R.drawable.img_mcforge_icon,
                                contentDescription = "MCForge logo",
                                placeholder = iconPreview,
                                error = iconPreview,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp)),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            if (state.adBlockerEnabled || state.privateDnsInfo.state == PrivateDnsState.ACTIVE_ADGUARD) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = "Ad protection active",
                                    tint = if (state.privateDnsInfo.state == PrivateDnsState.ACTIVE_ADGUARD) {
                                        StatusEmerald
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        // Top Downloads action button with active/saved badge
                        Box(contentAlignment = Alignment.Center) {
                            Surface(
                                onClick = onOpenDownloads,
                                shape = RoundedCornerShape(14.dp),
                                color = if (state.runningDownloadsCount > 0) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("top_downloads_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = if (showDownloadsLabel) 10.dp else 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = stringResource(R.string.action_downloads),
                                        tint = if (state.runningDownloadsCount > 0) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.size(20.dp),
                                    )
                                    if (state.runningDownloadsCount > 0 || showDownloadsLabel) {
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = if (state.runningDownloadsCount > 0) {
                                                "${state.runningDownloadsCount}"
                                            } else {
                                                stringResource(R.string.action_downloads)
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (state.runningDownloadsCount > 0) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }

                        IconButton(
                            onClick = onOpenMerger,
                            modifier = Modifier.testTag("top_merger_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = stringResource(R.string.action_merge),
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        IconButton(
                            onClick = onRefreshOrStop,
                            modifier = Modifier.testTag("top_refresh_button"),
                        ) {
                            Icon(
                                imageVector = if (tabState.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                contentDescription = if (tabState.isLoading) {
                                    stringResource(R.string.action_stop)
                                } else {
                                    stringResource(R.string.action_refresh)
                                },
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("top_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = stringResource(R.string.action_settings),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                SiteTabSwitcher(
                    activeSite = state.activeSite,
                    onSelectSite = onSelectSite,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Hairline loading progress bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(MaterialTheme.colorScheme.outlineVariant),
        ) {
            if (tabState.isLoading) {
                LinearProgressIndicator(
                    progress = { animatedProgress.coerceAtLeast(0.06f) },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.Transparent,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Warning banner if persisted folder access was revoked externally
        val folder = state.folderInfo
        AnimatedVisibility(visible = folder != null && !folder.isAccessible) {
            Surface(
                color = StatusAmberContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOff,
                        contentDescription = null,
                        tint = StatusAmber,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Download folder permission lost.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusAmber,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRegrantFolder,
                        modifier = Modifier.testTag("regrant_folder_button"),
                    ) {
                        Text("Fix", color = StatusAmber, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Full-bleed live WebView host
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .navigationBarsPadding(),
        ) {
            AndroidView(
                factory = { webViewContainer },
                modifier = Modifier.fillMaxSize(),
            )

            // Main-frame load error overlay (non-destructive, retry in one tap)
            androidx.compose.animation.AnimatedVisibility(
                visible = tabState.errorMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Could not load ${state.activeSite.label}",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = tabState.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Button(
                            onClick = onRefreshOrStop,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("webview_retry_button"),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SiteTabSwitcher(
    activeSite: SiteSource,
    onSelectSite: (SiteSource) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .height(56.dp)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(14.dp),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SiteSource.entries.forEach { site ->
                val selected = site == activeSite
                val bgColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "tab_bg_${site.name}",
                )
                val textColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "tab_text_${site.name}",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(bgColor)
                        .then(
                            if (selected) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(10.dp),
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(color = MaterialTheme.colorScheme.primary),
                        ) { onSelectSite(site) }
                        .testTag("site_tab_${site.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                        }
                        Text(
                            text = if (site == SiteSource.CURSEFORGE) "CurseForge" else "MCPEDL",
                            style = MaterialTheme.typography.titleSmall,
                            color = textColor,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
