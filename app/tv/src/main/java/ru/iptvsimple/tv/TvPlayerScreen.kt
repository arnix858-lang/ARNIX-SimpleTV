package ru.iptvsimple.tv

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import ru.iptvsimple.engine.channel.Channel
import ru.iptvsimple.engine.db.PlaylistWithCount
import ru.iptvsimple.engine.settings.ChannelAspect
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

/**
 * Эфир на весь экран. Пульт работает без видимого фокуса: вверх/вниз
 * переключают каналы, влево открывает группы, вправо — меню канала,
 * ОК показывает плашку канала, цифры включают канал по номеру.
 */
// PlayerSurface в media3 пока помечен как нестабильный API.
@OptIn(UnstableApi::class)
@Composable
fun TvPlayerScreen(
    player: Player?,
    channel: Channel?,
    zapTarget: Channel?,
    queue: List<Channel>,
    numbering: TvChannelNumbering,
    favorites: List<Channel>,
    playlists: List<PlaylistWithCount>,
    panelPlaylistUrl: String?,
    panelChannels: List<Channel>,
    isPlaying: Boolean,
    playbackState: Int,
    playbackFailed: Boolean,
    recovering: Boolean,
    networkOffline: Boolean,
    invertZapping: Boolean,
    showStreamInfo: Boolean,
    epgNow: String?,
    epgNext: String?,
    channelAspects: Map<Long, ChannelAspect>,
    onZap: (Int) -> Unit,
    onPlayNumber: (Int) -> Unit,
    onPlayFromPanel: (Channel, List<Channel>) -> Unit,
    onToggleFavorite: () -> Boolean?,
    onCycleAspect: () -> Unit,
    onOpenPanel: () -> Unit,
    onSelectPanelPlaylist: (String) -> Unit,
    onRestart: () -> Unit,
    onPlayPause: () -> Unit,
    onBack: () -> Unit,
) {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val isPhoneWidth = configuration.screenWidthDp < 600
    val keyFocusRequester = remember { FocusRequester() }
    val displayed = zapTarget ?: channel
    val displayedNumber = displayed?.let(numbering::numberOf)
    val favoriteIds = remember(favorites) { favorites.mapTo(mutableSetOf()) { it.id } }
    val aspect = channel?.let { channelAspects[it.id] } ?: ChannelAspect.AUTO
    val streamInfo = if (showStreamInfo) rememberStreamInfo(player) else null

    var panelVisible by remember { mutableStateOf(false) }
    var menuVisible by remember { mutableStateOf(false) }
    // Счётчики открытий: панель, открытая снова, пока прежняя ещё уезжает,
    // строится заново и сама берёт фокус.
    var panelOpens by remember { mutableIntStateOf(0) }
    var menuOpens by remember { mutableIntStateOf(0) }
    LaunchedEffect(panelVisible) { if (panelVisible) panelOpens++ }
    LaunchedEffect(menuVisible) { if (menuVisible) menuOpens++ }
    var infoToken by remember { mutableIntStateOf(0) }
    var infoVisible by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageToken by remember { mutableIntStateOf(0) }
    var backArmed by remember { mutableStateOf(false) }
    var digits by remember { mutableStateOf("") }

    val favoriteAdded = stringResource(R.string.tv_simple_favorite_added)
    val favoriteRemoved = stringResource(R.string.tv_simple_favorite_removed)
    val backAgain = stringResource(R.string.tv_simple_back_again)

    fun showMessage(text: String) {
        message = text
        messageToken++
    }

    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(displayed?.id) {
        if (displayed != null) infoToken++
    }
    LaunchedEffect(infoToken) {
        infoVisible = true
        delay(INFO_VISIBLE_MILLIS)
        infoVisible = false
    }
    LaunchedEffect(messageToken) {
        if (message == null) return@LaunchedEffect
        delay(MESSAGE_VISIBLE_MILLIS)
        message = null
        backArmed = false
    }
    LaunchedEffect(digits) {
        if (digits.isEmpty()) return@LaunchedEffect
        delay(DIGIT_COMMIT_MILLIS)
        digits.toIntOrNull()?.let(onPlayNumber)
        digits = ""
    }
    LaunchedEffect(panelVisible, menuVisible) {
        if (!panelVisible && !menuVisible) {
            yield()
            runCatching { keyFocusRequester.requestFocus() }
        }
    }

    BackHandler {
        when {
            menuVisible -> menuVisible = false
            panelVisible -> panelVisible = false
            backArmed -> {
                backArmed = false
                onBack()
            }

            else -> {
                backArmed = true
                showMessage(backAgain)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (player != null) {
            // Заданные вручную пропорции сужают картинку по ширине, по краям — чёрные поля.
            val ratio = aspect.ratio
            PlayerSurface(
                player = player,
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                modifier = if (ratio == null) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .align(Alignment.Center)
                        .fillMaxHeight()
                        .aspectRatio(ratio, matchHeightConstraintsFirst = true)
                }
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Сенсорное управление: короткое касание показывает информацию,
                // двойное касание ставит эфир на паузу, удержание открывает меню канала.
                .pointerInput(displayed?.id) {
                    detectTapGestures(
                        onTap = { infoToken++ },
                        onDoubleTap = { onPlayPause() },
                        onLongPress = { if (displayed != null) menuVisible = true },
                    )
                }
                // Свайпы сохраняют привычную логику пульта: вверх/вниз — каналы,
                // влево — список каналов, вправо — меню текущего канала.
                .pointerInput(displayed?.id, invertZapping) {
                    var dragX = 0f
                    var dragY = 0f
                    detectDragGestures(
                        onDragEnd = {
                            // На телефоне короткий свайп должен срабатывать легче,
                            // но на ТВ сохраняем привычный порог, чтобы не было случайных переключений.
                            val threshold = (if (isPhoneWidth) 40.dp else 56.dp).toPx()
                            when {
                                kotlin.math.abs(dragY) > kotlin.math.abs(dragX) &&
                                    kotlin.math.abs(dragY) > threshold ->
                                    onZap(if (dragY < 0f) {
                                        if (invertZapping) -1 else 1
                                    } else {
                                        if (invertZapping) 1 else -1
                                    })
                                kotlin.math.abs(dragX) > threshold && dragX < 0f -> {
                                    onOpenPanel()
                                    panelVisible = true
                                }
                                kotlin.math.abs(dragX) > threshold && dragX > 0f && displayed != null ->
                                    menuVisible = true
                            }
                            dragX = 0f
                            dragY = 0f
                        },
                        onDrag = { change, amount ->
                            dragX += amount.x
                            dragY += amount.y
                            change.consume()
                        },
                    )
                }
                .focusRequester(keyFocusRequester)
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val digit = event.nativeKeyEvent.keyCode.toDigit()
                    when {
                        digit != null -> {
                            digits = (digits + digit).takeLast(MAX_DIGITS)
                            true
                        }

                        event.key == Key.DirectionUp -> {
                            onZap(if (invertZapping) -1 else 1)
                            true
                        }

                        event.key == Key.DirectionDown -> {
                            onZap(if (invertZapping) 1 else -1)
                            true
                        }

                        event.key == Key.ChannelUp -> {
                            onZap(1)
                            true
                        }

                        event.key == Key.ChannelDown -> {
                            onZap(-1)
                            true
                        }

                        event.key == Key.DirectionLeft || event.key == Key.Menu -> {
                            onOpenPanel()
                            panelVisible = true
                            true
                        }

                        event.key == Key.DirectionRight -> {
                            if (displayed != null) menuVisible = true
                            true
                        }

                        event.key == Key.DirectionCenter ||
                            event.key == Key.Enter ||
                            event.key == Key.NumPadEnter -> {
                            if (digits.isNotEmpty()) {
                                digits.toIntOrNull()?.let(onPlayNumber)
                                digits = ""
                            } else {
                                infoToken++
                            }
                            true
                        }

                        event.key == Key.MediaPlayPause ||
                            event.key == Key.MediaPlay ||
                            event.key == Key.MediaPause -> {
                            onPlayPause()
                            true
                        }

                        else -> false
                    }
                }
                .focusable()
        )

        val status = when {
            networkOffline -> stringResource(R.string.tv_simple_no_network)
            playbackFailed -> stringResource(R.string.tv_simple_no_signal)
            recovering -> stringResource(R.string.tv_simple_recovering)
            zapTarget != null || playbackState == Player.STATE_BUFFERING ->
                stringResource(R.string.tv_simple_loading)

            playbackState == Player.STATE_READY && !isPlaying ->
                stringResource(R.string.tv_simple_paused)

            else -> null
        }

        AnimatedVisibility(
            visible = (infoVisible || playbackFailed || recovering || networkOffline) && displayed != null &&
                !panelVisible && !menuVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomStart)
        ) {
            if (displayed != null) {
                ChannelBanner(
                    channel = displayed,
                    number = displayedNumber,
                    favorite = displayed.id in favoriteIds,
                    status = status,
                    // Сведения относятся к идущему потоку, а не к каналу, на который листают.
                    streamInfo = streamInfo.takeIf { zapTarget == null },
                    epgNow = epgNow.takeIf { zapTarget == null },
                    epgNext = epgNext.takeIf { zapTarget == null },
                )
            }
        }

        if (status != null && !infoVisible && !playbackFailed && !recovering && !networkOffline && !panelVisible) {
            OverlayCapsule(
                text = status,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(TvSpacing.XLarge)
            )
        }

        message?.let { text ->
            OverlayCapsule(
                text = text,
                fontSize = TvType.Title,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = TvSpacing.Wide)
            )
        }

        if (digits.isNotEmpty()) {
            OverlayCapsule(
                text = digits,
                fontSize = TvType.Digits,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(TvSpacing.Wide)
            )
        }

        // Панели выезжают с края экрана и уезжают обратно.
        AnimatedVisibility(
            visible = panelVisible,
            enter = slideInHorizontally { -it / 4 } + fadeIn(),
            exit = slideOutHorizontally { -it / 4 } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            key(panelOpens) {
                TvChannelPanel(
                    playlists = playlists,
                    panelPlaylistUrl = panelPlaylistUrl,
                    channels = panelChannels,
                    favorites = favorites,
                    queue = queue,
                    numbering = numbering,
                    currentChannelId = displayed?.id,
                    onPlay = { target, group ->
                        panelVisible = false
                        onPlayFromPanel(target, group)
                    },
                    onSelectPlaylist = onSelectPanelPlaylist,
                )
            }
        }

        AnimatedVisibility(
            visible = menuVisible && displayed != null,
            enter = slideInHorizontally { it / 4 } + fadeIn(),
            exit = slideOutHorizontally { it / 4 } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            key(menuOpens) {
                val menuChannel = displayed ?: return@AnimatedVisibility
                TvChannelMenu(
                    channel = menuChannel,
                    number = displayedNumber,
                    favorite = menuChannel.id in favoriteIds,
                    aspect = channelAspects[menuChannel.id] ?: ChannelAspect.AUTO,
                    onCycleAspect = onCycleAspect,
                    onToggleFavorite = {
                        menuVisible = false
                        onToggleFavorite()?.let { added ->
                            showMessage(if (added) favoriteAdded else favoriteRemoved)
                        }
                    },
                    onRestart = {
                        menuVisible = false
                        onRestart()
                    },
                    onOpenChannels = {
                        menuVisible = false
                        onOpenPanel()
                        panelVisible = true
                    },
                    onClose = { menuVisible = false },
                )
            }
        }
    }
}

@Composable
private fun ChannelBanner(
    channel: Channel,
    number: Int?,
    favorite: Boolean,
    status: String?,
    streamInfo: String?,
    epgNow: String?,
    epgNext: String?,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(TvSpacing.Medium),
        modifier = Modifier
            .fillMaxWidth()
            .background(TvBrushes.Glass)
            .padding(horizontal = TvSpacing.XXLarge, vertical = TvSpacing.Large)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(TvSpacing.Large),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (number != null) {
                Text(
                    text = number.toString(),
                    color = TvColors.OnChosen,
                    fontSize = TvType.Display,
                    fontWeight = FontWeight.Bold,
                    fontFamily = TvFonts.Ui,
                    modifier = Modifier
                        .clip(TvShapes.Small)
                        .background(TvColors.Chosen)
                        .padding(horizontal = TvSpacing.Comfortable, vertical = TvSpacing.XSmall)
                )
            }
            if (!channel.logo.isNullOrBlank()) {
                AsyncImage(
                    model = channel.logo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(TvSizes.LogoLarge)
                )
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(TvSpacing.XSmall),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(TvSpacing.Compact),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = channel.title.capitalizedWords(),
                        color = TvColors.Ink,
                        fontSize = TvType.Display,
                        fontWeight = FontWeight.Bold,
                        fontFamily = TvFonts.Ui,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (favorite) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = TvColors.Star,
                            modifier = Modifier.size(TvSizes.IconLarge)
                        )
                    }
                }
                val subtitle = listOfNotNull(
                    channel.group.takeIf { it.isNotBlank() },
                    status,
                ).joinToString(separator = "  ·  ")
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        color = TvColors.InkSoft,
                        fontSize = TvType.Title,
                        fontFamily = TvFonts.Ui,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (!epgNow.isNullOrBlank() || !epgNext.isNullOrBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(TvSpacing.XSmall)) {
                if (!epgNow.isNullOrBlank()) Text(text = "СЕЙЧАС  ·  $epgNow", color = TvColors.Ink, fontSize = TvType.Title, fontFamily = TvFonts.Ui, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!epgNext.isNullOrBlank()) Text(text = "ДАЛЕЕ  ·  $epgNext", color = TvColors.InkSoft, fontSize = TvType.Body, fontFamily = TvFonts.Ui, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(TvSpacing.XLarge),
            modifier = Modifier.fillMaxWidth(),
        ) {
            listOf(
                stringResource(R.string.tv_simple_hint_zap),
                stringResource(R.string.tv_simple_hint_groups),
                stringResource(R.string.tv_simple_hint_favorite),
            ).forEach { hint ->
                Text(
                    text = hint,
                    color = TvColors.InkSoft,
                    fontSize = TvType.Body,
                    fontFamily = TvFonts.Ui,
                    maxLines = 1
                )
            }
            if (streamInfo != null) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = streamInfo,
                    color = TvColors.InkSoft,
                    fontSize = TvType.Body,
                    fontFamily = TvFonts.Ui,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun OverlayCapsule(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = TvType.Body,
) {
    Text(
        text = text,
        color = TvColors.Ink,
        fontSize = fontSize,
        fontWeight = FontWeight.SemiBold,
        fontFamily = TvFonts.Ui,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .widthIn(max = TvSizes.MessageMax)
            .clip(TvShapes.Medium)
            .background(TvColors.Veil)
            .padding(horizontal = TvSpacing.Large, vertical = TvSpacing.Compact)
    )
}

/**
 * Разрешение, частота кадров и кодек идущего потока, например
 * «1920×1080 · 25 FPS · H.264». Обновляется, когда плеер узнаёт о потоке больше.
 */
@Composable
private fun rememberStreamInfo(player: Player?): String? {
    var video by remember(player) { mutableStateOf(player?.let(::videoOf)) }
    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                video = videoOf(player)
            }

            override fun onTracksChanged(tracks: Tracks) {
                video = videoOf(player)
            }
        }
        player.addListener(listener)
        video = videoOf(player)
        onDispose { player.removeListener(listener) }
    }
    val current = video ?: return null
    if (current.width <= 0 || current.height <= 0) return null
    val fps = tvFrameRateText(current.frameRate)?.let { stringResource(R.string.tv_simple_stream_fps, it) }
    return listOfNotNull("${current.width}×${current.height}", fps, tvVideoCodecName(current.mimeType))
        .joinToString("  ·  ")
}

private class StreamVideo(val width: Int, val height: Int, val frameRate: Float, val mimeType: String?)

/** Размер берётся из декодера, частота и кодек — из выбранной видеодорожки. */
private fun videoOf(player: Player): StreamVideo {
    val format = player.currentTracks.groups
        .filter { it.type == C.TRACK_TYPE_VIDEO }
        .firstNotNullOfOrNull { group ->
            (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
        }
    val size = player.videoSize
    return StreamVideo(
        width = size.width.takeIf { it > 0 } ?: format?.width ?: 0,
        height = size.height.takeIf { it > 0 } ?: format?.height ?: 0,
        frameRate = format?.frameRate ?: -1f,
        mimeType = format?.sampleMimeType,
    )
}

private fun Int.toDigit(): Int? = when (this) {
    in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> this - AndroidKeyEvent.KEYCODE_0
    in AndroidKeyEvent.KEYCODE_NUMPAD_0..AndroidKeyEvent.KEYCODE_NUMPAD_9 ->
        this - AndroidKeyEvent.KEYCODE_NUMPAD_0

    else -> null
}

private const val INFO_VISIBLE_MILLIS = 5_000L
private const val MESSAGE_VISIBLE_MILLIS = 3_000L
private const val DIGIT_COMMIT_MILLIS = 2_000L
private const val MAX_DIGITS = 4
