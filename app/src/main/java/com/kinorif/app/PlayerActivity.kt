package com.kinorif.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.kinorif.app.data.Movie
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.kinorif.app.data.AuthManager
import com.kinorif.app.data.Episode
import com.kinorif.app.data.WatchHistoryItem
import com.kinorif.app.data.WatchHistoryManager
import com.kinorif.app.ui.theme.KinoColors
import com.kinorif.app.ui.theme.KinoRifTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File

class PlayerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_ID = "extra_id"
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_POSTER = "extra_poster"
        private const val EXTRA_PAGE_URL = "extra_page_url"
        private const val EXTRA_IS_LOCAL = "extra_is_local"
        private const val EXTRA_IS_SERIES = "extra_is_series"
        private const val EXTRA_SEASONS_COUNT = "extra_seasons_count"
        private const val EXTRA_EPISODES_COUNT = "extra_episodes_count"
        private const val EXTRA_EPISODES_JSON = "extra_episodes_json"
        private const val EXTRA_SEASON = "extra_season"
        private const val EXTRA_EPISODE = "extra_episode"
        private const val EXTRA_POSITION = "extra_position"

        fun launch(
            context: Context,
            id: String,
            urlOrPath: String,
            title: String,
            posterUrl: String = "",
            pageUrl: String = "",
            isLocal: Boolean = false,
            isSeries: Boolean = false,
            seasonsCount: Int = 1,
            episodesCount: Int = 1,
            episodesJson: String = "[]",
            season: Int = 1,
            episode: Int = 1,
            startPositionMs: Long = 0L
        ) {
            val intent = Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_URL, urlOrPath)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_POSTER, posterUrl)
                putExtra(EXTRA_PAGE_URL, pageUrl)
                putExtra(EXTRA_IS_LOCAL, isLocal)
                putExtra(EXTRA_IS_SERIES, isSeries)
                putExtra(EXTRA_SEASONS_COUNT, seasonsCount.coerceAtLeast(1))
                putExtra(EXTRA_EPISODES_COUNT, episodesCount.coerceAtLeast(1))
                putExtra(EXTRA_EPISODES_JSON, episodesJson)
                putExtra(EXTRA_SEASON, season)
                putExtra(EXTRA_EPISODE, episode)
                putExtra(EXTRA_POSITION, startPositionMs)
            }
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WatchHistoryManager.init(applicationContext)
        enableImmersiveFullscreen()

        val id = intent.getStringExtra(EXTRA_ID) ?: System.currentTimeMillis().toString()
        val urlOrPath = intent.getStringExtra(EXTRA_URL) ?: ""
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "RiffPoisk Плеер"
        val posterUrl = intent.getStringExtra(EXTRA_POSTER) ?: ""
        val pageUrl = intent.getStringExtra(EXTRA_PAGE_URL) ?: ""
        val isLocal = intent.getBooleanExtra(EXTRA_IS_LOCAL, false)
        val isSeries = intent.getBooleanExtra(EXTRA_IS_SERIES, false)
        val seasonsCount = intent.getIntExtra(EXTRA_SEASONS_COUNT, 1).coerceAtLeast(1)
        val episodesCount = intent.getIntExtra(EXTRA_EPISODES_COUNT, 1).coerceAtLeast(1)
        val episodesJson = intent.getStringExtra(EXTRA_EPISODES_JSON) ?: "[]"
        val episodes = parseEpisodesJson(episodesJson)
        val initSeason = intent.getIntExtra(EXTRA_SEASON, 1)
        val initEpisode = intent.getIntExtra(EXTRA_EPISODE, 1)
        val savedPos = WatchHistoryManager.getProgress(id)?.positionMs ?: 0L
        val startPos = intent.getLongExtra(EXTRA_POSITION, 0L).let { if (it > 0L) it else savedPos }

        setContent {
            KinoRifTheme {
                FullscreenPlayerScreen(
                    id = id,
                    urlOrPath = urlOrPath,
                    title = title,
                    posterUrl = posterUrl,
                    pageUrl = pageUrl,
                    isLocal = isLocal,
                    isSeries = isSeries,
                    seasonsCount = seasonsCount,
                    episodesCount = episodesCount,
                    episodesJson = episodesJson,
                    episodes = episodes,
                    initSeason = initSeason,
                    initEpisode = initEpisode,
                    startPositionMs = startPos,
                    onBack = { finish() }
                )
            }
        }
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    private fun parseEpisodesJson(raw: String): List<Episode> {
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<Episode>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    Episode(
                        season = o.optInt("season", 1),
                        number = o.optInt("number", 1),
                        title = o.optString("title", "Серия"),
                        streamUrl = o.optString("streamUrl", ""),
                        sourceData = o.optString("sourceData", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FullscreenPlayerScreen(
    id: String,
    urlOrPath: String,
    title: String,
    posterUrl: String,
    pageUrl: String,
    isLocal: Boolean,
    isSeries: Boolean,
    seasonsCount: Int,
    episodesCount: Int,
    episodesJson: String,
    episodes: List<Episode>,
    initSeason: Int,
    initEpisode: Int,
    startPositionMs: Long,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { com.kinorif.app.data.MovieRepository(context.assets) }
    val initialQuality by WatchHistoryManager.preferredQuality.collectAsState()

    val availableSeasons = remember(episodes, seasonsCount) {
        if (episodes.isNotEmpty()) episodes.map { it.season }.distinct().sorted()
        else (1..seasonsCount).toList()
    }
    var currentSeason by remember {
        mutableIntStateOf(if (initSeason in availableSeasons) initSeason else availableSeasons.first())
    }
    val availableEpisodes = remember(episodes, currentSeason, episodesCount) {
        val eps = episodes.filter { it.season == currentSeason }.map { it.number }.distinct().sorted()
        if (eps.isNotEmpty()) eps else (1..episodesCount).toList()
    }
    var currentEpisode by remember {
        mutableIntStateOf(if (initEpisode in availableEpisodes) initEpisode else availableEpisodes.first())
    }
    var currentUrl by remember {
        mutableStateOf(
            episodes.firstOrNull { it.season == currentSeason && it.number == currentEpisode }?.streamUrl
                ?.takeIf { it.isNotBlank() } ?: urlOrPath
        )
    }
    var loadingEpisode by remember { mutableStateOf(false) }
    var playbackFailed by remember { mutableStateOf(false) }
    var switchingEpisode by remember { mutableStateOf(false) }
    var selectedQuality by remember { mutableStateOf(initialQuality) }

    var showSeasonMenu by remember { mutableStateOf(false) }
    var showEpisodeMenu by remember { mutableStateOf(false) }
    var showQualityMenu by remember { mutableStateOf(false) }

    val player = remember {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .setUserAgent("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
            .setDefaultRequestProperties(mapOf("Referer" to if (Uri.parse(currentUrl).host?.endsWith(".cinemap.cc") == true) "https://cinemar.cc/" else "https://kinogo-10.biz/"))
        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(if (isLocal) DefaultDataSource.Factory(context) else httpFactory)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                val uri = if (isLocal) Uri.fromFile(File(currentUrl)) else Uri.parse(currentUrl)
                setMediaItem(MediaItem.fromUri(uri))
                prepare()
                if (startPositionMs > 2000L) {
                    seekTo(startPositionMs)
                }
                playWhenReady = true
            }
    }

    LaunchedEffect(Unit) {
        val auth = AuthManager(context)
        while (true) {
            val st = auth.checkSubscription(force = true)
            if (!st.active) {
                player.pause()
                player.stop()
                onBack()
                return@LaunchedEffect
            }
            delay(180_000L)
        }
    }

    val activity = context as ComponentActivity
    var stopped by remember { mutableStateOf(false) }
    var resumePlayback by remember { mutableStateOf(false) }
    var retryUsed by remember { mutableStateOf(false) }
    var retryJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun playWhenVisible() {
        if (stopped) resumePlayback = true else player.play()
    }

    fun switchEpisode(newSeason: Int, newEpisode: Int, automatic: Boolean = false) {
        retryJob?.cancel()
        retryUsed = false
        switchingEpisode = true
        currentSeason = newSeason
        currentEpisode = newEpisode
        val selectedEpisode = episodes.firstOrNull { it.season == newSeason && it.number == newEpisode }
        val epStream = selectedEpisode?.streamUrl
        if (!epStream.isNullOrBlank() && (automatic || epStream != currentUrl)) {
            currentUrl = epStream
            val uri = if (isLocal) Uri.fromFile(File(epStream)) else Uri.parse(epStream)
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.seekTo(0L)
            playWhenVisible()
        } else if (selectedEpisode?.sourceData?.isNotBlank() == true && epStream.isNullOrBlank()) {
            player.pause()
            loadingEpisode = true
            scope.launch {
                val resolved = runCatching { repository.resolveEpisodeStream(selectedEpisode.sourceData, pageUrl) }
                    .getOrDefault("")
                loadingEpisode = false
                if (resolved.isNotBlank()) {
                    currentUrl = resolved
                    player.setMediaItem(MediaItem.fromUri(resolved))
                    player.prepare()
                    player.seekTo(0L)
                    playWhenVisible()
                } else {
                    playbackFailed = true
                }
            }
        } else {
            switchingEpisode = false
            if (automatic) {
                playbackFailed = true
                return
            }
            player.seekTo(0L)
            playWhenVisible()
        }
    }

    fun applyQuality(q: String) {
        selectedQuality = q
        WatchHistoryManager.setPreferredQuality(q)
        val builder = player.trackSelectionParameters.buildUpon()
        when (q) {
            "1080p" -> builder.setMaxVideoSize(1920, 1080)
            "720p" -> builder.setMaxVideoSize(1280, 720)
            "480p" -> builder.setMaxVideoSize(854, 480)
            else -> builder.clearVideoSizeConstraints()
        }
        player.trackSelectionParameters = builder.build()
    }

    LaunchedEffect(initialQuality) {
        applyQuality(initialQuality)
    }

    var isPlaying by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var currentPos by remember { mutableLongStateOf(startPositionMs) }
    var duration by remember { mutableLongStateOf(0L) }
    var fillScreen by remember { mutableStateOf(true) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableLongStateOf(startPositionMs) }
    var seekFeedbackDirection by remember { mutableIntStateOf(0) }
    var seekFeedbackCount by remember { mutableIntStateOf(0) }

    var lastSaved by remember(player) { mutableStateOf("") }
    fun saveWatchState() {
        if (switchingEpisode || loadingEpisode || player.playerError != null || player.duration <= 0L) return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)
        val ended = player.playbackState == Player.STATE_ENDED
        val key = "$currentSeason/$currentEpisode/$pos/$ended"
        if (lastSaved == key) return
        lastSaved = key
        if (ended && !isLocal) {
            val next = episodes.filter { it.season > currentSeason || (it.season == currentSeason && it.number > currentEpisode) }
                .sortedWith(compareBy({ it.season }, { it.number })).firstOrNull()
            when {
                next != null -> WatchHistoryManager.saveProgress(WatchHistoryItem(id,title,posterUrl,"",pageUrl,0L,0L,true,
                    next.season,next.number,episodesJson,false,System.currentTimeMillis()))
                isSeries -> WatchHistoryManager.saveProgress(WatchHistoryItem(
                    id, title, posterUrl, "", pageUrl, (dur - 5_000L).coerceAtLeast(0L), dur, true,
                    currentSeason, currentEpisode, episodesJson, false, System.currentTimeMillis()
                ))
                else -> WatchHistoryManager.removeItem(id)
            }
            return
        }
        WatchHistoryManager.saveProgress(
            WatchHistoryItem(
                id = id,
                title = title,
                posterUrl = posterUrl,
                streamUrl = currentUrl,
                pageUrl = pageUrl,
                positionMs = pos,
                durationMs = dur,
                isSeries = isSeries,
                season = currentSeason,
                episode = currentEpisode,
                episodesJson = episodesJson,
                isLocal = isLocal,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    fun recoverStream(manual: Boolean = false) {
        if (stopped || retryJob?.isActive == true) return
        if (!manual && (retryUsed || isLocal)) {
            playbackFailed = true
            return
        }
        retryUsed = true
        playbackFailed = false
        val season = currentSeason
        val number = currentEpisode
        val position = if (switchingEpisode) 0L else player.currentPosition.coerceAtLeast(0L)
        val shouldPlay = manual || resumePlayback || player.playWhenReady || switchingEpisode
        retryJob = scope.launch {
            if (!manual) delay(800)
            val fresh = if (!isLocal && pageUrl.isNotBlank()) runCatching {
                val movie = Movie(id, title, "", "", "", "", posterUrl, pageUrl, isSeries = isSeries)
                val result = repository.resolveStreamUrl(movie, season, number)
                if (isSeries) result.episodes.firstOrNull {
                    it.season == season && it.number == number
                }?.streamUrl else result.streamUrl
            }.getOrNull() else null
            if (!isActive) return@launch
            if (!fresh.isNullOrBlank()) {
                currentUrl = fresh
                player.setMediaItem(MediaItem.fromUri(fresh), position)
            } else if (switchingEpisode && player.playerError == null) {
                playbackFailed = true
                return@launch
            } else {
                player.seekTo(position)
            }
            player.prepare()
            if (shouldPlay) playWhenVisible()
        }
    }

    if (loadingEpisode) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
    }
    if (playbackFailed) {
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text("Не удалось запустить видео") },
            text = { Text("Проверь подключение или попробуй ещё раз.") },
            confirmButton = { TextButton(onClick = {
                recoverStream(manual = true)
            }) { Text("Повторить") } },
            dismissButton = {
                Row {
                    TextButton(onClick = onBack) { Text("Назад") }
                    if (!isLocal && isMoviePage(pageUrl)) TextButton(onClick = {
                        openMoviePage(context, pageUrl)
                    }) { Text("В браузере") }
                }
            }
        )
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) switchingEpisode = false
                if (playbackState == Player.STATE_ENDED && !switchingEpisode) {
                    val next = if (isSeries && !isLocal) episodes
                        .filter { it.season > currentSeason || (it.season == currentSeason && it.number > currentEpisode) }
                        .minWithOrNull(compareBy<Episode>({ it.season }, { it.number }))
                    else null
                    saveWatchState()
                    if (next != null) switchEpisode(next.season, next.number, automatic = true)
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                loadingEpisode = false
                recoverStream()
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) switchingEpisode = false
                else if (!switchingEpisode) saveWatchState()
            }
        }
        player.addListener(listener)
        val observer = object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                stopped = true
                resumePlayback = player.playWhenReady || switchingEpisode
                player.pause()
                saveWatchState()
            }
            override fun onResume(owner: LifecycleOwner) {
                stopped = false
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (!playbackFailed && !loadingEpisode && retryJob?.isActive != true) {
                    if (player.playerError != null) recoverStream()
                    else if (resumePlayback) player.play()
                }
                resumePlayback = false
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            retryJob?.cancel()
            saveWatchState()
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(isPlaying, retryUsed, currentUrl) {
        if (isPlaying && retryUsed) {
            delay(15_000)
            if (player.isPlaying) retryUsed = false
        }
    }

    LaunchedEffect(player) {
        var lastProgressSavedAt = 0L
        while (true) {
            currentPos = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            val now = System.currentTimeMillis()
            if (currentPos > 3000L && now - lastProgressSavedAt >= 5000L) {
                saveWatchState()
                lastProgressSavedAt = now
            }
            delay(500)
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, showSeasonMenu, showEpisodeMenu, showQualityMenu) {
        if (controlsVisible && isPlaying && !showSeasonMenu && !showEpisodeMenu && !showQualityMenu) {
            delay(4000)
            controlsVisible = false
        }
    }

    LaunchedEffect(seekFeedbackCount) {
        if (seekFeedbackCount > 0) {
            delay(750)
            seekFeedbackDirection = 0
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    keepScreenOn = true
                    this.player = player
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
            },
            update = { view ->
                view.resizeMode = if (fillScreen) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // A single tap toggles the controls; a double tap seeks on the tapped side.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(player) {
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = { tap ->
                            val forward = tap.x >= size.width / 2f
                            val current = player.currentPosition.coerceAtLeast(0L)
                            val limit = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                            val target = if (forward) {
                                (current + 10_000L).coerceAtMost(limit)
                            } else {
                                (current - 10_000L).coerceAtLeast(0L)
                            }
                            player.seekTo(target)
                            currentPos = target
                            controlsVisible = false
                            seekFeedbackDirection = if (forward) 1 else -1
                            seekFeedbackCount++
                        }
                    )
                }
        )

        AnimatedVisibility(
            visible = seekFeedbackDirection != 0,
            modifier = Modifier
                .align(if (seekFeedbackDirection < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 56.dp),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xCC111318))
                    .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (seekFeedbackDirection < 0) {
                    Icon(Icons.Rounded.Replay10, null, tint = Color.White)
                    Text("−10 сек", color = Color.White, fontWeight = FontWeight.SemiBold)
                } else {
                    Text("+10 сек", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.Rounded.Forward10, null, tint = Color.White)
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xCC07080D),
                                Color(0x22000000),
                                Color(0xDD07080D)
                            )
                        )
                    )
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            ) {
                // Top bar: Back + Title + Series Season/Episode + Quality + Fullscreen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = {
                                saveWatchState()
                                onBack()
                            },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0x33FFFFFF))
                                .border(1.dp, Color(0x44FFFFFF), CircleShape)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад", tint = Color.White)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                            Text(
                                text = if (isLocal) "Офлайн • На устройстве"
                                else if (isSeries) "Сезон $currentSeason • Серия $currentEpisode • $selectedQuality"
                                else "RiffPoisk HD • $selectedQuality",
                                color = KinoColors.AccentSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Season & Episode selectors for series
                        if (isSeries) {
                            Box {
                                TopPillButton(
                                    text = "Сезон $currentSeason ▾",
                                    onClick = { showSeasonMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showSeasonMenu,
                                    onDismissRequest = { showSeasonMenu = false },
                                    modifier = Modifier.background(KinoColors.Surface)
                                ) {
                                    availableSeasons.forEach { s ->
                                        DropdownMenuItem(
                                            text = { Text("Сезон $s", color = KinoColors.TextPrimary) },
                                            onClick = {
                                                val firstEp = episodes.filter { it.season == s }.minOfOrNull { it.number } ?: 1
                                                showSeasonMenu = false
                                                switchEpisode(s, firstEp)
                                                saveWatchState()
                                            }
                                        )
                                    }
                                }
                            }

                            Box {
                                TopPillButton(
                                    text = "Серия $currentEpisode ▾",
                                    onClick = { showEpisodeMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showEpisodeMenu,
                                    onDismissRequest = { showEpisodeMenu = false },
                                    modifier = Modifier
                                        .heightIn(max = 300.dp)
                                        .background(KinoColors.Surface)
                                ) {
                                    availableEpisodes.forEach { ep ->
                                        DropdownMenuItem(
                                            text = { Text("Серия $ep", color = KinoColors.TextPrimary) },
                                            onClick = {
                                                showEpisodeMenu = false
                                                switchEpisode(currentSeason, ep)
                                                saveWatchState()
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Quality selector
                        Box {
                            TopPillButton(
                                text = selectedQuality,
                                icon = Icons.Rounded.Settings,
                                onClick = { showQualityMenu = true }
                            )
                            DropdownMenu(
                                expanded = showQualityMenu,
                                onDismissRequest = { showQualityMenu = false },
                                modifier = Modifier.background(KinoColors.Surface)
                            ) {
                                listOf("Авто", "1080p", "720p", "480p").forEach { q ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (q == selectedQuality) "✓ $q" else q,
                                                color = if (q == selectedQuality) KinoColors.Accent else KinoColors.TextPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        },
                                        onClick = {
                                            applyQuality(q)
                                            showQualityMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { fillScreen = !fillScreen },
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x33FFFFFF))
                                .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(12.dp))
                        ) {
                            Icon(
                                if (fillScreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                "Масштаб",
                                tint = Color.White
                            )
                        }
                    }
                }

                // Keep only the main playback action in the center; seeking uses double taps.
                IconButton(
                    onClick = { if (player.isPlaying) player.pause() else player.play() },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(KinoColors.Accent, KinoColors.AccentSecondary)))
                        .border(1.dp, Color(0x55FFFFFF), CircleShape)
                ) {
                    Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Воспроизведение",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }

                // Bottom seekbar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                ) {
                    val safeDuration = duration.coerceAtLeast(1L)
                    val displayedPosition = if (isScrubbing) scrubPosition else currentPos
                    Slider(
                        enabled = duration > 0L,
                        value = (displayedPosition.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f),
                        onValueChange = { frac ->
                            isScrubbing = true
                            scrubPosition = (frac * safeDuration).toLong()
                        },
                        onValueChangeFinished = {
                            player.seekTo(scrubPosition.coerceIn(0L, safeDuration))
                            currentPos = scrubPosition.coerceIn(0L, safeDuration)
                            isScrubbing = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = KinoColors.Accent,
                            activeTrackColor = KinoColors.Accent,
                            inactiveTrackColor = Color(0x55FFFFFF)
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatTime(displayedPosition), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(formatTime(duration), color = KinoColors.TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TopPillButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x44FFFFFF))
            .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%02d:%02d".format(min, sec)
}

internal fun isMoviePage(url: String) = Regex("""https://kinogo-10\.biz/\d+-[^/?#]+\.html""").matches(url)

internal fun openMoviePage(context: Context, url: String) {
    if (!isMoviePage(url)) return
    try {
        val options = Bundle().apply {
            putBinder("android.support.customtabs.extra.SESSION", null)
            putInt("android.support.customtabs.extra.TOOLBAR_COLOR", 0xff101014.toInt())
        }
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtras(options))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "Браузер не найден", android.widget.Toast.LENGTH_LONG).show()
    }
}

