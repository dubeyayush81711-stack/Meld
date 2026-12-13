/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.wavy.music

import android.Manifest
import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.coroutineScope
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.SongItem
import com.metrolist.innertube.models.WatchEndpoint
import com.wavy.music.constants.AppBarHeight
import com.wavy.music.constants.AppLanguageKey
import com.wavy.music.constants.CheckForUpdatesKey
import com.wavy.music.constants.DarkModeKey
import com.wavy.music.constants.DefaultOpenTabKey
import com.wavy.music.constants.DismissedKmpUpdateKey
import com.wavy.music.constants.DismissedStandaloneUpdateKey
import com.wavy.music.constants.DensityScaleKey
import com.wavy.music.constants.DisableScreenshotKey
import com.wavy.music.constants.DynamicThemeKey
import com.wavy.music.constants.EnableHighRefreshRateKey
import com.wavy.music.constants.EnableLandscapeScalingKey
import com.wavy.music.constants.ExperimentalLyricsKey
import com.wavy.music.constants.LastSeenVersionKey
import com.wavy.music.constants.ListenTogetherInTopBarKey
import com.wavy.music.constants.ListenTogetherUsernameKey
import com.wavy.music.constants.LyricsProviderOrderKey
import com.wavy.music.constants.SpotifyAccessTokenKey
import com.wavy.music.constants.MiniPlayerBottomSpacing
import com.wavy.music.constants.MiniPlayerHeight
import com.wavy.music.constants.NavigationBarAnimationSpec
import com.wavy.music.constants.NavigationBarHeight
import com.wavy.music.constants.PauseListenHistoryKey
import com.wavy.music.constants.PauseSearchHistoryKey
import com.wavy.music.constants.PreferredLyricsProvider
import com.wavy.music.constants.PreferredLyricsProviderKey
import com.wavy.music.constants.PureBlackKey
import com.wavy.music.constants.SYSTEM_DEFAULT
import com.wavy.music.constants.SelectedThemeColorKey
import com.wavy.music.constants.SimpMusicMigrationDoneKey
import com.wavy.music.constants.SlimNavBarHeight
import com.wavy.music.constants.SlimNavBarKey
import com.wavy.music.constants.StopMusicOnTaskClearKey
import com.wavy.music.constants.UpdateNotificationsEnabledKey
import com.wavy.music.constants.UseNewMiniPlayerDesignKey
import com.wavy.music.constants.VideoThumbnailMigrationDoneKey
import com.wavy.music.db.MusicDatabase
import com.wavy.music.db.entities.SearchHistory
import com.wavy.music.extensions.toEnum
import com.wavy.music.lyrics.LyricsProviderRegistry
import com.wavy.music.models.toMediaMetadata
import com.wavy.music.playback.DownloadUtil
import com.wavy.music.playback.MusicService
import com.wavy.music.playback.MusicService.MusicBinder
import com.wavy.music.playback.PlayerConnection
import com.wavy.music.playback.queues.YouTubeQueue
import com.wavy.music.ui.component.AccountSettingsDialog
import com.wavy.music.ui.component.AppNavigationBar
import com.wavy.music.ui.component.AppNavigationRail
import com.wavy.music.ui.component.BottomSheetMenu
import com.wavy.music.ui.component.BottomSheetPage
import com.wavy.music.ui.component.LocalBottomSheetPageState
import com.wavy.music.ui.component.LocalMenuState
import com.wavy.music.ui.component.rememberBottomSheetState
import com.wavy.music.ui.component.shimmer.ShimmerTheme
import com.wavy.music.ui.menu.YouTubeSongMenu
import com.wavy.music.ui.player.BottomSheetPlayer
import com.wavy.music.ui.screens.Screens
import com.wavy.music.ui.screens.navigationBuilder
import com.wavy.music.ui.screens.settings.ChangelogScreen
import com.wavy.music.ui.screens.settings.DarkMode
import com.wavy.music.ui.screens.settings.NavigationTab
import com.wavy.music.ui.theme.ColorSaver
import com.wavy.music.ui.theme.DefaultThemeColor
import com.wavy.music.ui.theme.MetrolistTheme
import com.wavy.music.ui.theme.extractThemeColor
import com.wavy.music.ui.utils.appBarScrollBehavior
import com.wavy.music.ui.utils.resetHeightOffset
import com.wavy.music.utils.ReleaseInfo
import com.wavy.music.utils.SearchRoutes
import com.wavy.music.utils.SyncUtils
import com.wavy.music.utils.ArtistNameAliases
import com.wavy.music.utils.Updater
import com.wavy.music.utils.dataStore
import com.wavy.music.utils.safeDataStoreEdit
import com.wavy.music.utils.get
import com.wavy.music.utils.rememberEnumPreference
import com.wavy.music.utils.rememberPreference
import com.wavy.music.utils.reportException
import com.metrolist.spotify.Spotify

import com.wavy.music.utils.setAppLocale
import com.wavy.music.viewmodels.HomeViewModel
import com.wavy.music.widget.PlaylistWidgetReceiver
import com.valentinilk.shimmer.LocalShimmerTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject

private data class AvailableUpdate(
    val release: ReleaseInfo,
    val downloadUrl: String,
    val isKmp: Boolean,
) {
    val dismissalKey = if (isKmp) DismissedKmpUpdateKey else DismissedStandaloneUpdateKey
}

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    /** Meld's old UI is gone. Every old entry point lands here and is forwarded to Wavy. */
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val i = Intent(intent).setClass(this, com.wavy.music.wavy.WavyActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(i)
        finish()
    }

    companion object {
        private const val ACTION_SEARCH = "com.wavy.music.action.SEARCH"
        private const val ACTION_LIBRARY = "com.wavy.music.action.LIBRARY"
        const val ACTION_RECOGNITION = "com.wavy.music.action.RECOGNITION"
        const val ACTION_OPEN_WIDGET_TARGET = "com.wavy.music.action.OPEN_WIDGET_TARGET"
        const val EXTRA_AUTO_START_RECOGNITION = "auto_start_recognition"
        const val EXTRA_WIDGET_TARGET_TYPE = "widget_target_type"
        const val EXTRA_WIDGET_TARGET_ID = "widget_target_id"
    }
}

val LocalDatabase = staticCompositionLocalOf<MusicDatabase> { error("No database provided") }
val LocalNavController = staticCompositionLocalOf<NavController> { error("No NavController provided") }
val LocalPlayerConnection = staticCompositionLocalOf<PlayerConnection?> { error("No PlayerConnection provided") }
val LocalPlayerAwareWindowInsets = compositionLocalOf<WindowInsets> { error("No WindowInsets provided") }
val LocalDownloadUtil = staticCompositionLocalOf<DownloadUtil> { error("No DownloadUtil provided") }
val LocalSyncUtils = staticCompositionLocalOf<SyncUtils> { error("No SyncUtils provided") }
val LocalListenTogetherManager = staticCompositionLocalOf<com.wavy.music.listentogether.ListenTogetherManager?> { null }
val LocalChangelogState = staticCompositionLocalOf<MutableState<Boolean>> { error("No LocalChangelogState provided") }
val LocalArtistNameAliases = staticCompositionLocalOf<Map<String, String>> { emptyMap() }
val LocalIsPlayerExpanded = compositionLocalOf { false }
