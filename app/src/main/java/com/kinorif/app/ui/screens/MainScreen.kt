package com.kinorif.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kinorif.app.PlayerActivity
import com.kinorif.app.data.AppUpdateInfo
import com.kinorif.app.data.AuthManager
import com.kinorif.app.data.DownloadManager
import com.kinorif.app.data.DownloadedItem
import com.kinorif.app.data.Movie
import com.kinorif.app.isMoviePage
import com.kinorif.app.openMoviePage
import com.kinorif.app.data.MovieRepository
import com.kinorif.app.data.UpdateManager
import com.kinorif.app.data.WatchHistoryItem
import com.kinorif.app.data.WatchHistoryManager
import com.kinorif.app.ui.theme.KinoColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    authManager: AuthManager,
    downloadManager: DownloadManager,
    repository: MovieRepository,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Лента, 1=Поиск, 2=Моё, 3=Аккаунт
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("/" to "Всё") }
    var movies by remember { mutableStateOf<List<Movie>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var resolvingId by remember { mutableStateOf<String?>(null) }
    var detailMovie by remember { mutableStateOf<Movie?>(null) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var updateProgress by remember { mutableStateOf<Int?>(null) }
    var updateStatusMsg by remember { mutableStateOf<String?>(null) }

    val categories = listOf(
        "/" to "Всё",
        "/serialy/" to "Сериалы",
        "/filmy/" to "Фильмы",
        "/boevik/" to "Боевики",
        "/fantastika/" to "Фантастика"
    )

    val downloads by downloadManager.downloads.collectAsState()
    val progressMap by downloadManager.progress.collectAsState()
    val watchHistory by WatchHistoryManager.history.collectAsState()
    val preferredQuality by WatchHistoryManager.preferredQuality.collectAsState()

    var unavailable by remember { mutableStateOf<Movie?>(null) }
    LaunchedEffect(searchQuery, selectedCategory) {
        if (searchQuery.isNotBlank()) kotlinx.coroutines.delay(300)
        isLoading = true
        movies = repository.fetchCatalog(selectedCategory.first, searchQuery)
        isLoading = false
    }

    suspend fun resolve(movie: Movie, season: Int = 1, episode: Int = 1, showUnavailable: Boolean = true): Movie? {
        if (resolvingId != null) return null
        resolvingId = movie.id
        val resolved = try {
            repository.resolveStreamUrl(movie, season, episode)
        } catch (_: Exception) {
            null
        } finally {
            resolvingId = null
        }
        if (resolved == null || resolved.streamUrl.isBlank()) {
            if (showUnavailable) unavailable = movie
            return null
        }
        return resolved
    }

    fun resumeSaved(item: WatchHistoryItem) {
        PlayerActivity.launch(
            context = context,
            id = item.id,
            urlOrPath = item.streamUrl,
            title = item.title,
            posterUrl = item.posterUrl,
            pageUrl = item.pageUrl,
            isSeries = item.isSeries,
            episodesJson = item.episodesJson,
            season = item.season,
            episode = item.episode,
            startPositionMs = item.positionMs
        )
    }

    fun playMovie(movie: Movie, resume: WatchHistoryItem? = null) {
        scope.launch {
            val savedStream = resume?.streamUrl?.takeIf { it.isNotBlank() }
            if (savedStream != null && !resume.isSeries) {
                detailMovie = null
                resumeSaved(resume)
                return@launch
            }
            val resolved = resolve(
                movie,
                resume?.season ?: 1,
                resume?.episode ?: 1,
                showUnavailable = savedStream == null
            )
            if (resolved == null) {
                if (resume != null && savedStream != null) {
                    detailMovie = null
                    resumeSaved(resume)
                }
                return@launch
            }
            detailMovie = null
            val saved = WatchHistoryManager.getProgress(resolved.id) ?: WatchHistoryManager.history.value.find { it.pageUrl.isNotBlank() && it.pageUrl == movie.pageUrl }
            val epsJson = org.json.JSONArray().apply {
                resolved.episodes.forEach { ep ->
                    put(org.json.JSONObject().apply {
                        put("season", ep.season)
                        put("number", ep.number)
                        put("title", ep.title)
                        put("streamUrl", ep.streamUrl)
                        put("sourceData", ep.sourceData)
                    })
                }
            }.toString()
            PlayerActivity.launch(
                context = context,
                id = resolved.id,
                urlOrPath = resolved.streamUrl,
                title = resolved.title,
                posterUrl = resolved.posterUrl,
                pageUrl = resolved.pageUrl,
                isLocal = false,
                isSeries = resolved.isSeries,
                seasonsCount = resolved.seasonsCount,
                episodesCount = resolved.episodesCount,
                episodesJson = epsJson,
                season = resume?.season ?: saved?.season ?: 1,
                episode = resume?.episode ?: saved?.episode ?: 1,
                startPositionMs = resume?.positionMs ?: saved?.positionMs ?: 0L
            )
        }
    }

    fun downloadMovie(movie: Movie) {
        scope.launch {
            val resolved = resolve(movie) ?: return@launch
            downloadManager.startDownload(
                id = resolved.id,
                title = resolved.title,
                subtitle = "${resolved.year} • ${resolved.genre}",
                posterUrl = resolved.posterUrl,
                streamUrl = resolved.streamUrl,
                isSeries = resolved.isSeries
            )
        }
    }

    Scaffold(
        containerColor = KinoColors.Background,
        bottomBar = {
            Column {
                HorizontalDivider(color = KinoColors.BorderSubtle, thickness = 0.5.dp)
                NavigationBar(
                    containerColor = KinoColors.Background,
                    tonalElevation = 0.dp
                ) {
                    val navItems = listOf(
                        Triple(0, "Лента", Icons.Rounded.Home),
                        Triple(1, "Поиск", Icons.Rounded.Search),
                        Triple(2, "Моё", Icons.Rounded.Bookmark),
                        Triple(3, authManager.currentUsername().take(12), Icons.Rounded.SentimentSatisfiedAlt)
                    )
                    navItems.forEach { (idx, label, icon) ->
                        val active = selectedTab == idx
                        NavigationBarItem(
                            selected = active,
                            onClick = { selectedTab = idx },
                            icon = {
                                if (idx == 2 && downloads.isNotEmpty()) {
                                    BadgedBox(
                                        badge = {
                                            Badge(containerColor = KinoColors.Accent) {
                                                Text("${downloads.size}", color = Color.White, fontSize = 10.sp)
                                            }
                                        }
                                    ) {
                                        Icon(icon, label)
                                    }
                                } else {
                                    Icon(icon, label)
                                }
                            },
                            label = {
                                Text(
                                    text = label,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color.White,
                                selectedTextColor = Color.White,
                                unselectedIconColor = KinoColors.TextSecondary,
                                unselectedTextColor = KinoColors.TextSecondary,
                                indicatorColor = Color.Transparent
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding()
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    (fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                        slideInVertically(tween(200, easing = FastOutSlowInEasing)) { it / 20 })
                        .togetherWith(fadeOut(tween(150)))
                },
                label = "tab_switch"
            ) { tab ->
                when (tab) {
                    0 -> FeedTab(
                        categories = categories,
                        selectedCategory = selectedCategory,
                        onSelectCategory = {
                            searchQuery = ""
                            selectedCategory = it
                        },
                        watchHistory = watchHistory,
                        movies = movies,
                        isLoading = isLoading,
                        resolvingId = resolvingId,
                        progressMap = progressMap,
                        downloads = downloads,
                        onResume = { item ->
                            if (item.isLocal) {
                                PlayerActivity.launch(context = context, id = item.id, urlOrPath = item.streamUrl,
                                    title = item.title, posterUrl = item.posterUrl, pageUrl = item.pageUrl,
                                    isLocal = true, isSeries = item.isSeries, season = item.season,
                                    episode = item.episode, startPositionMs = item.positionMs)
                            } else {
                                playMovie(Movie(item.id, item.title, "", "", "", "", item.posterUrl,
                                    pageUrl = item.pageUrl, isSeries = item.isSeries), item)
                            }
                        },
                        onOpenDetail = { detailMovie = it },
                        onPlay = { playMovie(it) },
                        onDownload = { downloadMovie(it) }
                    )

                    1 -> SearchGridTab(
                        searchQuery = searchQuery,
                        onQueryChange = { searchQuery = it },
                        categories = categories,
                        selectedCategory = selectedCategory,
                        onSelectCategory = {
                            searchQuery = ""
                            selectedCategory = it
                        },
                        movies = movies,
                        isLoading = isLoading,
                        onOpenDetail = { detailMovie = it }
                    )

                    2 -> MyDownloadsTab(
                        downloads = downloads,
                        onPlayOffline = { item ->
                            PlayerActivity.launch(
                                context = context,
                                id = item.id,
                                urlOrPath = item.localPath,
                                title = item.title,
                                posterUrl = item.posterUrl,
                                isLocal = true,
                                isSeries = item.isSeries
                            )
                        },
                        onDelete = { downloadManager.deleteDownload(it.id) }
                    )

                    3 -> AccountTab(
                        username = authManager.currentUsername(),
                        isKinogoAuthed = authManager.isKinogoAuthorized(),
                        preferredQuality = preferredQuality,
                        updateStatusMsg = updateStatusMsg,
                        onOpenQuality = { showQualityDialog = true },
                        onCheckUpdate = {
                            scope.launch {
                                updateStatusMsg = "Проверка обновлений..."
                                val info = UpdateManager.checkForUpdate(context)
                                if (info != null) {
                                    updateInfo = info
                                    updateStatusMsg = null
                                } else {
                                    updateStatusMsg = "У вас последняя версия RiffPoisk"
                                }
                            }
                        },
                        onSwitchAccount = {
                            authManager.logout()
                            onLogout()
                        }
                    )
                }
            }
        }
    }

    // Movie Detail Bottom Sheet
    if (detailMovie != null) {
        val m = detailMovie!!
        ModalBottomSheet(
            onDismissRequest = { detailMovie = null },
            containerColor = KinoColors.Surface,
            dragHandle = { BottomSheetDefaults.DragHandle(color = KinoColors.TextSecondary) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(m.posterUrl).crossfade(true).build(),
                        contentDescription = m.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(96.dp)
                            .height(142.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(m.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.rating, color = KinoColors.Success, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("${m.year} • ${m.genre}", color = KinoColors.TextSecondary, fontSize = 12.sp)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            m.description,
                            color = KinoColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 17.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { playMovie(m) },
                        enabled = resolvingId != m.id,
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = KinoColors.Accent)
                    ) {
                        if (resolvingId == m.id) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Смотреть", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }

                    OutlinedButton(
                        onClick = { downloadMovie(m) },
                        enabled = resolvingId != m.id,
                        modifier = Modifier.height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        val pct = progressMap[m.id]
                        if (pct != null) {
                            Text("$pct%", color = KinoColors.AccentSecondary, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Rounded.Download, "Скачать", tint = Color.White)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    val scanSite = androidx.activity.compose.rememberLauncherForActivityResult(
        com.journeyapps.barcodescanner.ScanContract()
    ) { result ->
        val url = result.contents ?: return@rememberLauncherForActivityResult
        val valid = url.matches(Regex("https://t[.]me/Rifflrc_bot[?]start=web_[A-Za-z0-9_-]{32}"))
        if (!valid) android.widget.Toast.makeText(context,"Нужен QR-код Riff или RiffPoisk",1).show()
        else runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }.onFailure { android.widget.Toast.makeText(context,"Откройте Telegram для подтверждения",1).show() }
    }
    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            containerColor = KinoColors.Surface,
            title = { Text("Настройки", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        showQualityDialog = false
                        scanSite.launch(com.journeyapps.barcodescanner.ScanOptions().setCaptureActivity(com.kinorif.app.RiffScanActivity::class.java)
                            .setDesiredBarcodeFormats("QR_CODE").setBeepEnabled(false)
                            .setOrientationLocked(false).setPrompt("Наведите камеру на QR-код Riff или RiffPoisk"))
                    }) { Text("Войти на ТВ или сайт по QR") }
                    Text("Подтвердите вход в Telegram. Сверьте цифры на обоих экранах.", color = KinoColors.TextSecondary)
                    Text("Качество видео", color = Color.White)
                    listOf("Авто", "1080p", "720p", "480p").forEach { q ->
                        val selected = q == preferredQuality
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) KinoColors.Accent.copy(alpha = 0.2f) else KinoColors.SurfaceElevated)
                                .clickable {
                                    WatchHistoryManager.setPreferredQuality(q)
                                    showQualityDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(q, color = Color.White, fontWeight = FontWeight.SemiBold)
                            if (selected) Icon(Icons.Rounded.Check, null, tint = KinoColors.Accent)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) {
                    Text("Готово", color = KinoColors.Accent)
                }
            }
        )
    }

    if (updateInfo != null) {
        val info = updateInfo!!
        AlertDialog(
            onDismissRequest = { if (updateProgress == null) updateInfo = null },
            containerColor = KinoColors.Surface,
            title = { Text("Доступно обновление ${info.versionName}", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(info.changelog, color = KinoColors.TextSecondary, fontSize = 13.sp)
                    if (updateProgress != null) {
                        LinearProgressIndicator(
                            progress = { updateProgress!! / 100f },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = KinoColors.Accent
                        )
                        Text("Загрузка обновления: ${updateProgress}%", color = KinoColors.AccentSecondary, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            updateProgress = 1
                            UpdateManager.downloadAndInstall(context, info.apkUrl) { updateProgress = it }
                            updateProgress = null
                            updateInfo = null
                        }
                    },
                    enabled = updateProgress == null,
                    colors = ButtonDefaults.buttonColors(containerColor = KinoColors.Accent)
                ) {
                    Text("Обновить", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                if (updateProgress == null) {
                    TextButton(onClick = { updateInfo = null }) {
                        Text("Позже", color = KinoColors.TextSecondary)
                    }
                }
            }
        )
    }
    unavailable?.let { movie ->
        AlertDialog(
            onDismissRequest = { unavailable = null },
            containerColor = KinoColors.Surface,
            title = { Text("Видео недоступно в плеере", color = Color.White) },
            text = { Text("Источник не вернул видео для «${movie.title}». Можно открыть страницу фильма в браузере.", color = Color.White) },
            confirmButton = {
                if (isMoviePage(movie.pageUrl)) TextButton(onClick = {
                    unavailable = null
                    openMoviePage(context, movie.pageUrl)
                }) { Text("Открыть в браузере") }
            },
            dismissButton = { TextButton(onClick = { unavailable = null }) { Text("Закрыть") } }
        )
    }

}

@Composable
private fun FeedTab(
    categories: List<Pair<String, String>>,
    selectedCategory: Pair<String, String>,
    onSelectCategory: (Pair<String, String>) -> Unit,
    watchHistory: List<WatchHistoryItem>,
    movies: List<Movie>,
    isLoading: Boolean,
    resolvingId: String?,
    progressMap: Map<String, Int>,
    downloads: List<DownloadedItem>,
    onResume: (WatchHistoryItem) -> Unit,
    onOpenDetail: (Movie) -> Unit,
    onPlay: (Movie) -> Unit,
    onDownload: (Movie) -> Unit
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize()) {
        // Top category pills (like Screenshot 3)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(categories) { cat ->
                val active = selectedCategory.first == cat.first
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) Color(0xFF34343D) else KinoColors.SurfaceElevated)
                        .border(
                            1.dp,
                            if (active) Color(0x55FFFFFF) else Color.Transparent,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { onSelectCategory(cat) }
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = cat.second,
                        color = if (active) Color.White else KinoColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = KinoColors.Accent)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // "Продолжить просмотр" horizontal cards
                if (watchHistory.isNotEmpty()) {
                    item(key = "continue_section") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Продолжить просмотр",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(watchHistory, key = { it.id }) { item ->
                                    val frac = if (item.durationMs > 0) {
                                        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0.06f, 1f)
                                    } else 0.25f

                                    Box(
                                        modifier = Modifier
                                            .width(230.dp)
                                            .height(132.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(KinoColors.Surface)
                                            .clickable(enabled = resolvingId != item.id) { onResume(item) }
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context).data(item.posterUrl).crossfade(true).build(),
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize().blur(10.dp)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(Color(0x55000000), Color(0xDD000000))
                                                    )
                                                )
                                        )
                                        // Top time pill
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(10.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color(0x99000000))
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = "с ${formatShortTime(item.positionMs)}",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }

                                        Column(
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .padding(12.dp)
                                        ) {
                                            Text(
                                                text = item.title,
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (item.isSeries) {
                                                Text(
                                                    text = "Сезон ${item.season} • Серия ${item.episode}",
                                                    color = KinoColors.TextSecondary,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }

                                        // Bottom red progress bar
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .fillMaxWidth(frac)
                                                .height(3.dp)
                                                .background(KinoColors.Accent)
                                        )
                                        if (resolvingId == item.id) {
                                            Box(
                                                modifier = Modifier.fillMaxSize().background(Color(0x99000000)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                                                    Spacer(Modifier.height(8.dp))
                                                    Text("Запускаем серию…", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Feed cards (Screenshot 3 style)
                items(movies, key = { it.id }) { movie ->
                    FeedMovieCard(
                        movie = movie,
                        isResolving = resolvingId == movie.id,
                        downloadProgress = progressMap[movie.id],
                        isDownloaded = downloads.any { it.id == movie.id },
                        onClick = { onOpenDetail(movie) },
                        onPlay = { onPlay(movie) },
                        onDownload = { onDownload(movie) }
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedMovieCard(
    movie: Movie,
    isResolving: Boolean,
    downloadProgress: Int?,
    isDownloaded: Boolean,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clickable { onClick() }
    ) {
        // Blurred ambient + centered crisp 2:3 poster (never distorted!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(KinoColors.Surface)
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(movie.posterUrl).crossfade(true).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(24.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x88000000))
            )
            Row(
                modifier = Modifier.fillMaxSize().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(movie.posterUrl).crossfade(true).build(),
                    contentDescription = movie.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(122.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = movie.title,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${movie.year} • ${movie.genre}",
                        color = KinoColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = onPlay,
                        enabled = !isResolving,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = KinoColors.Accent),
                        modifier = Modifier.fillMaxWidth().height(42.dp)
                    ) {
                        if (isResolving) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Смотреть", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = movie.description,
            color = KinoColors.TextPrimary,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = movie.rating,
                    color = KinoColors.Success,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${movie.year} • ${movie.genre}",
                    color = KinoColors.TextSecondary,
                    fontSize = 12.sp
                )
            }

            IconButton(onClick = onDownload, modifier = Modifier.size(32.dp)) {
                if (downloadProgress != null) {
                    Text("$downloadProgress%", color = KinoColors.AccentSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                } else if (isDownloaded) {
                    Icon(Icons.Rounded.BookmarkAdded, "Скачано", tint = KinoColors.Success, modifier = Modifier.size(20.dp))
                } else {
                    Icon(Icons.Rounded.BookmarkBorder, "Скачать", tint = KinoColors.TextSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun SearchGridTab(
    searchQuery: String,
    onQueryChange: (String) -> Unit,
    categories: List<Pair<String, String>>,
    selectedCategory: Pair<String, String>,
    onSelectCategory: (Pair<String, String>) -> Unit,
    movies: List<Movie>,
    isLoading: Boolean,
    onOpenDetail: (Movie) -> Unit
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize()) {
        // Search bar (Screenshot 2 style)
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onQueryChange,
            placeholder = { Text("Фильмы, сериалы и персоны", fontSize = 14.sp, color = KinoColors.TextSecondary) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = KinoColors.TextSecondary) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Rounded.Close, "Очистить", tint = KinoColors.TextSecondary)
                    }
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = KinoColors.SurfaceElevated,
                unfocusedContainerColor = KinoColors.SurfaceElevated,
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            )
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(categories) { cat ->
                val active = selectedCategory.first == cat.first && searchQuery.isBlank()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) Color(0xFF34343D) else KinoColors.SurfaceElevated)
                        .clickable { onSelectCategory(cat) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = cat.second,
                        color = if (active) Color.White else KinoColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Text(
            text = if (searchQuery.isBlank()) "Возможно, тебя заинтересует" else "Результаты поиска",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = KinoColors.Accent)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(movies, key = { it.id }) { movie ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.67f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(KinoColors.Surface)
                            .clickable { onOpenDetail(movie) }
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(movie.posterUrl).crossfade(true).build(),
                            contentDescription = movie.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        // Top badge (like Screenshot 2)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (movie.isSeries) Color(0xFFFF4D2D) else KinoColors.Accent)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (movie.isSeries) "сериал" else "хит",
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        // Bottom rating badge
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xCC000000))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = movie.rating,
                                color = KinoColors.Success,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MyDownloadsTab(
    downloads: List<DownloadedItem>,
    onPlayOffline: (DownloadedItem) -> Unit,
    onDelete: (DownloadedItem) -> Unit
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            text = "Скачанные фильмы",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(vertical = 14.dp)
        )
        if (downloads.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.CloudDownload, null, tint = KinoColors.TextSecondary, modifier = Modifier.size(56.dp))
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Скачанных фильмов пока нет", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Нажмите на закладку или иконку загрузки в карточке", color = KinoColors.TextSecondary, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(downloads, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(KinoColors.Surface)
                            .clickable { onPlayOffline(item) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(item.posterUrl).crossfade(true).build(),
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(56.dp).height(82.dp).clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("${item.subtitle} • ${item.sizeMb} МБ", color = KinoColors.TextSecondary, fontSize = 12.sp)
                        }
                        IconButton(onClick = { onPlayOffline(item) }) {
                            Icon(Icons.Rounded.PlayCircle, "Смотреть", tint = KinoColors.Accent, modifier = Modifier.size(30.dp))
                        }
                        IconButton(onClick = { onDelete(item) }) {
                            Icon(Icons.Rounded.DeleteOutline, "Удалить", tint = KinoColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountTab(
    username: String,
    isKinogoAuthed: Boolean,
    preferredQuality: String,
    updateStatusMsg: String?,
    onOpenQuality: () -> Unit,
    onCheckUpdate: () -> Unit,
    onSwitchAccount: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top gear & bell row (Screenshot 1 style)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onOpenQuality) {
                Icon(Icons.Rounded.Settings, "Настройки", tint = Color.White)
            }
            IconButton(onClick = onCheckUpdate) {
                Icon(Icons.Rounded.NotificationsNone, "Уведомления", tint = Color.White)
            }
        }

        // Big rounded green avatar
        Box(
            modifier = Modifier
                .size(78.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(KinoColors.AvatarGreen),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = username.removePrefix("@").take(1).uppercase().ifBlank { "R" },
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = username,
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Switch account + RU pill row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(KinoColors.SurfaceElevated)
                    .clickable { onSwitchAccount() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Rounded.CompareArrows, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Переключить аккаунт", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }

            Box(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(KinoColors.SurfaceElevated)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("🇷🇺 РУ", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Account cards (Screenshot 1 style)
        AccountMenuCard(
            icon = Icons.Rounded.VerifiedUser,
            iconTint = KinoColors.Accent,
            title = "Доступ KinoGo",
            subtitle = if (isKinogoAuthed) "Авторизован • Просмотр без рекламы" else "Подключено через Telegram-код",
            onClick = {}
        )
        Spacer(modifier = Modifier.height(12.dp))
        AccountMenuCard(
            icon = Icons.Rounded.Diamond,
            iconTint = KinoColors.TextSecondary,
            title = "Настройки и вход по QR",
            subtitle = "Выбрано: $preferredQuality (нажмите для смены)",
            onClick = onOpenQuality
        )
        Spacer(modifier = Modifier.height(12.dp))
        AccountMenuCard(
            icon = Icons.Rounded.SystemUpdate,
            iconTint = KinoColors.TextSecondary,
            title = "Обновления RiffPoisk",
            subtitle = updateStatusMsg ?: "Проверить новую версию на GitHub",
            onClick = onCheckUpdate
        )
    }
}

@Composable
private fun AccountMenuCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(KinoColors.Surface)
            .clickable { onClick() }
            .padding(18.dp)
    ) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(28.dp))
        Spacer(modifier = Modifier.height(14.dp))
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        Text(subtitle, color = KinoColors.TextSecondary, fontSize = 13.sp)
    }
}

private fun formatShortTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%02d:%02d".format(min, sec)
}
