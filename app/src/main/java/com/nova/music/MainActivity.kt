package com.nova.music

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import android.content.ComponentName
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

private var Night by mutableStateOf(Color(0xFF0B0B10))
private var Panel by mutableStateOf(Color(0xFF191923))
private var Accent by mutableStateOf(Color(0xFFA78BFA))
private val Muted = Color(0xFF9995A8)

data class Track(val id: Long, val title: String, val artist: String, val uri: android.net.Uri, val duration: Long)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Night, surface = Panel)) { NovaMusicApp() } }
    }
}

@Composable
private fun NovaMusicApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var player by remember { mutableStateOf<MediaController?>(null) }
    val controllerFuture = remember(context) {
        MediaController.Builder(context, SessionToken(context, ComponentName(context, NovaPlaybackService::class.java))).buildAsync()
    }
    DisposableEffect(controllerFuture) {
        controllerFuture.addListener({ runCatching { player = controllerFuture.get() } }, MoreExecutors.directExecutor())
        onDispose { MediaController.releaseFuture(controllerFuture) }
    }
    val prefs = remember(context) { context.getSharedPreferences("nova_settings", android.content.Context.MODE_PRIVATE) }
    var profileName by remember { mutableStateOf(prefs.getString("profile_name", "") ?: "") }
    var profileBio by remember { mutableStateOf(prefs.getString("profile_bio", "") ?: "") }
    var profileGenres by remember { mutableStateOf(prefs.getString("profile_genres", "") ?: "") }
    var accentChoice by remember { mutableStateOf(prefs.getString("accent", "Фиолетовый") ?: "Фиолетовый") }
    var lightMode by remember { mutableStateOf(prefs.getBoolean("light_mode", false)) }
    LaunchedEffect(Unit) {
        Accent = when (accentChoice) {
            "Синий" -> Color(0xFF69A7FF)
            "Розовый" -> Color(0xFFFF78B7)
            "Зелёный" -> Color(0xFF65D6A4)
            else -> Color(0xFFA78BFA)
        }
        Night = if (lightMode) Color(0xFFF4F2F8) else Color(0xFF0B0B10)
        Panel = if (lightMode) Color(0xFFFFFFFF) else Color(0xFF191923)
    }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("Главная") }
    var current by remember { mutableStateOf<Track?>(null) }
    var playing by remember { mutableStateOf(false) }
    var permissionGranted by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()) }
    var playCounts by remember { mutableStateOf(prefs.getString("play_counts", "")?.split(",")?.mapNotNull { part -> val bits = part.split(":"); if (bits.size == 2) bits[0].toLongOrNull()?.let { id -> id to (bits[1].toIntOrNull() ?: 0) } else null }?.toMap() ?: emptyMap()) }
    var playlist by remember { mutableStateOf(listOf<Track>()) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("") }
    var savedPlaylists by remember { mutableStateOf(mapOf<String, List<Track>>()) }
    var progress by remember { mutableFloatStateOf(0f) }
    val importAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val added = uris.mapNotNull { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                var name = "Аудиофайл"
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) name = cursor.getString(0) ?: name
                }
                Track(uri.toString().hashCode().toLong(), name.substringBeforeLast(".", name), "Импортированный файл", uri, 0L)
            }.getOrNull()
        }
        if (added.isNotEmpty()) tracks = (tracks + added).distinctBy { it.uri }
    }

    fun loadTracks() {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION)
        val found = mutableListOf<Track>()
        context.contentResolver.query(collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                found += Track(id, cursor.getString(titleCol) ?: "Без названия", cursor.getString(artistCol) ?: "Неизвестный исполнитель", ContentUris.withAppendedId(collection, id), cursor.getLong(durationCol))
            }
        }
        tracks = found
    }

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        if (granted) loadTracks()
    }
    LaunchedEffect(Unit) {
        permissionGranted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (permissionGranted) loadTracks() else permissionLauncher.launch(permission)
    }
    DisposableEffect(player) {
        val activePlayer = player ?: return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val id = mediaItem?.mediaId?.toLongOrNull()
                current = tracks.firstOrNull { it.id == id }
            }
        }
        activePlayer.addListener(listener)
        onDispose { activePlayer.removeListener(listener) }
    }
    LaunchedEffect(player, playing) {
        while (playing) {
            val duration = player?.duration ?: 0L
            progress = if (duration > 0L) ((player?.currentPosition ?: 0L).toFloat() / duration).coerceIn(0f, 1f) else 0f
            delay(500)
        }
    }

    fun play(track: Track) {
        current = track
        playCounts = playCounts + (track.id to ((playCounts[track.id] ?: 0) + 1))
        prefs.edit().putString("play_counts", playCounts.entries.joinToString(",") { entry -> entry.key.toString() + ":" + entry.value }).apply()
        val index = tracks.indexOf(track).coerceAtLeast(0)
        player?.setMediaItems(tracks.map { trackItem ->
            MediaItem.Builder().setMediaId(trackItem.id.toString()).setUri(trackItem.uri).setMediaMetadata(
                MediaMetadata.Builder().setTitle(trackItem.title).setArtist(trackItem.artist).build()
            ).build()
        }, index, 0L)
        player?.prepare()
        player?.play()
    }

    val visibleTracks = tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
    val genreTokens = profileGenres.split(",", ";", " ").map { it.trim().lowercase() }.filter { it.length > 2 }
    val smartTracks = tracks.filter { it.id != current?.id }.sortedByDescending { track -> (if (track.id in favorites) 100 else 0) + (playCounts[track.id] ?: 0) * 12 + genreTokens.count { token -> track.title.contains(token, true) || track.artist.contains(token, true) } * 30 + (if (current != null && track.artist.equals(current?.artist, true)) 20 else 0) }.take(12)
    Column(Modifier.fillMaxSize().background(Night).padding(horizontal = 18.dp).animateContentSize(tween(420, easing = FastOutSlowInEasing))) {
        Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("NOVA", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
                Text("MUSIC", color = Accent, fontSize = 11.sp, letterSpacing = 4.sp, fontWeight = FontWeight.Bold)
            }
            Text("0.2.0", color = Muted, fontSize = 12.sp)
        }

        when (tab) {
            "Поиск" -> {
                Text("Найди свой звук", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                BasicTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(16.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 16.sp),
                    decorationBox = { inner -> if (query.isEmpty()) Text("Название или исполнитель", color = Muted); inner() })
                Spacer(Modifier.height(14.dp))
                TrackList(visibleTracks, favorites, onPlay = ::play, onFavorite = { id -> favorites = (if (id in favorites) favorites - id else favorites + id).also { updated -> prefs.edit().putStringSet("favorites", updated.map { it.toString() }.toSet()).apply() } }, onAdd = { playlist = playlist + it })
            }
            "Профиль" -> {
                Text("Твой профиль", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(22.dp)).padding(18.dp)) {
                    Box(Modifier.size(76.dp).background(Accent.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                        Text(profileName.trim().take(1).uppercase().ifBlank { "N" }, color = Accent, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(value = profileName, onValueChange = { profileName = it }, label = { Text("Имя") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = profileBio, onValueChange = { profileBio = it }, label = { Text("О себе") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = profileGenres, onValueChange = { profileGenres = it }, label = { Text("Любимые жанры") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = {
                        prefs.edit().putString("profile_name", profileName).putString("profile_bio", profileBio).putString("profile_genres", profileGenres).apply()
                    }, modifier = Modifier.fillMaxWidth()) { Text("Сохранить профиль") }
                    Text("Профиль хранится на этом устройстве. Аккаунт и синхронизация пока не подключены.", color = Muted, fontSize = 11.sp)
                }
            }
            "Настройки" -> {
                Text("Кастомизация", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(20.dp)).padding(16.dp)) {
                    Text("Цвет акцента", color = Color.White, fontWeight = FontWeight.Bold)
                    listOf("Фиолетовый", "Синий", "Розовый", "Зелёный").forEach { choice ->
                        Row(Modifier.fillMaxWidth().clickable {
                            accentChoice = choice
                            Accent = when (choice) {
                                "Синий" -> Color(0xFF69A7FF)
                                "Розовый" -> Color(0xFFFF78B7)
                                "Зелёный" -> Color(0xFF65D6A4)
                                else -> Color(0xFFA78BFA)
                            }
                            prefs.edit().putString("accent", choice).apply()
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(22.dp).background(when (choice) {
                                "Синий" -> Color(0xFF69A7FF)
                                "Розовый" -> Color(0xFFFF78B7)
                                "Зелёный" -> Color(0xFF65D6A4)
                                else -> Color(0xFFA78BFA)
                            }, CircleShape))
                            Text("  $choice", color = Color.White, modifier = Modifier.weight(1f))
                            if (accentChoice == choice) Icon(Icons.Rounded.Check, null, tint = Accent)
                        }
                    }
                    Divider(color = Muted.copy(alpha = 0.25f), modifier = Modifier.padding(vertical = 8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Светлая тема", color = Color.White, modifier = Modifier.weight(1f))
                        Switch(checked = lightMode, onCheckedChange = {
                            lightMode = it
                            Night = if (it) Color(0xFFF4F2F8) else Color(0xFF0B0B10)
                            Panel = if (it) Color.White else Color(0xFF191923)
                            prefs.edit().putBoolean("light_mode", it).apply()
                        })
                    }
                    Text("Настройки сохраняются на устройстве.", color = Muted, fontSize = 11.sp)
                }
            }
            "Библиотека" -> {
                Text("Твоя библиотека", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    Text("Плейлисты", color = Accent, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { importAudio.launch(arrayOf("audio/*")) }) { Text("Импорт") }
                    TextButton(onClick = { showCreatePlaylist = true }) { Text("+ Создать") }
                }
                if (savedPlaylists.isEmpty()) Text("Добавляй треки через кнопку + в списке музыки.", color = Muted)
                savedPlaylists.forEach { (name, songs) ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).glassSurface(RoundedCornerShape(14.dp)).clickable { playlist = songs }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = Accent)
                        Text("  $name · ${songs.size} трек(ов)", color = Color.White)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Все треки · ${tracks.size}", color = Muted)
                TrackList(tracks, favorites, onPlay = ::play, onFavorite = { id -> favorites = if (id in favorites) favorites - id else favorites + id }, onAdd = { playlist = playlist + it })
            }
            else -> {
                Text("ТВОЯ МУЗЫКА.", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text("ТВОИ ПРАВИЛА.", color = Accent, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(20.dp))
                Column(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(24.dp)).padding(20.dp).animateContentSize(tween(500))) {
                    Text("NOVA PLAYER", color = Accent, letterSpacing = 2.sp, fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("Локальная музыка. Без лишнего.", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Найдено треков: ${tracks.size}", color = Muted, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Недавно добавленные", color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { tab = "Библиотека" }) { Text("Вся музыка") }
                }
                TrackList(tracks.take(8), favorites, onPlay = ::play, onFavorite = { id -> favorites = if (id in favorites) favorites - id else favorites + id }, onAdd = { playlist = playlist + it })
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("УМНЫЙ ПОДБОР", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        Text("Для тебя", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(smartTracks.size.toString() + " треков", color = Muted, fontSize = 11.sp)
                }
                Text("Учитывает любимое, частоту прослушивания и жанры из профиля.", color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                TrackList(smartTracks, favorites, onPlay = ::play, onFavorite = { id -> favorites = (if (id in favorites) favorites - id else favorites + id).also { updated -> prefs.edit().putStringSet("favorites", updated.map { it.toString() }.toSet()).apply() } }, onAdd = { playlist = playlist + it })
                Spacer(Modifier.height(18.dp))
                OnlineMusicSources()
            }
        }

        AnimatedVisibility(visible = current != null, enter = fadeIn(tween(350)) + slideInVertically(initialOffsetY = { it / 2 }, animationSpec = tween(420)) + scaleIn(initialScale = 0.96f), exit = fadeOut(tween(220))) {
            current?.let { track ->
            Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp).glassSurface(RoundedCornerShape(18.dp)).padding(12.dp).animateContentSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1)
                        Spacer(Modifier.height(5.dp))
                        AnimatedEqualizer(active = playing, tint = Accent)
                    }
                    IconButton(onClick = { if (playing) player?.pause() else player?.play() }) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Accent) }
                    IconButton(onClick = { player?.seekToNextMediaItem() }) { Icon(Icons.Rounded.SkipNext, null, tint = Color.White) }
                }
                Slider(value = progress, onValueChange = { progress = it; if ((player?.duration ?: 0L) > 0) player?.seekTo((it * (player?.duration ?: 0L)).toLong()) }, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
                Text("${((player?.currentPosition ?: 0L) / 1000)} сек · ${((player?.duration ?: 0L) / 1000)} сек", color = Muted, fontSize = 10.sp)
            }
            }
        }

        Row(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(20.dp)).padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("Главная" to Icons.Rounded.Home, "Поиск" to Icons.Rounded.Search, "Библиотека" to Icons.Rounded.LibraryMusic, "Профиль" to Icons.Rounded.Person, "Настройки" to Icons.Rounded.Settings).forEach { (name, icon) ->
                val selected = tab == name
                val navScale by animateFloatAsState(if (selected) 1.16f else 1f, tween(260), label = "navScale")
                Column(Modifier.clickable { tab = name }.padding(horizontal = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, null, tint = if (selected) Accent else Muted, modifier = Modifier.scale(navScale))
                    Text(name, color = if (selected) Accent else Muted, fontSize = 10.sp)
                }
            }
        }
    }

    if (showCreatePlaylist) {
        AlertDialog(onDismissRequest = { showCreatePlaylist = false }, title = { Text("Новый плейлист") },
            text = { OutlinedTextField(value = playlistName, onValueChange = { playlistName = it }, label = { Text("Название") }) },
            confirmButton = { TextButton(onClick = { if (playlistName.isNotBlank()) { savedPlaylists = savedPlaylists + (playlistName.trim() to playlist); playlistName = ""; showCreatePlaylist = false } }) { Text("Создать") } },
            dismissButton = { TextButton(onClick = { showCreatePlaylist = false }) { Text("Отмена") } })
    }
}


@Composable
private fun OnlineMusicSources() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var onlineQuery by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(22.dp)).padding(16.dp)) {
        Text("ОНЛАЙН-МУЗЫКА", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(6.dp))
        Text("Ищи музыку в любимых сервисах", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = onlineQuery,
            onValueChange = { onlineQuery = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Трек или исполнитель") },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = Accent, unfocusedBorderColor = Muted,
                focusedLabelColor = Accent, unfocusedLabelColor = Muted, cursorColor = Accent
            )
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    val url = "https://www.youtube.com/results?search_query=" + android.net.Uri.encode(onlineQuery)
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                },
                enabled = onlineQuery.isNotBlank(), modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282238), contentColor = Color.White)
            ) { Text("YouTube") }
            Button(
                onClick = {
                    val url = "https://music.yandex.com/search?text=" + android.net.Uri.encode(onlineQuery)
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                },
                enabled = onlineQuery.isNotBlank(), modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282238), contentColor = Color.White)
            ) { Text("Яндекс Музыка") }
        }
        Spacer(Modifier.height(6.dp))
        Text("Открывает официальный сервис. Воспроизведение и подписка управляются в нём.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun TrackList(items: List<Track>, favorites: Set<Long>, onPlay: (Track) -> Unit, onFavorite: (Long) -> Unit, onAdd: (Track) -> Unit) {
    if (items.isEmpty()) {
        Text("Музыка не найдена. Разреши доступ к аудио или добавь файлы на устройство.", color = Muted, modifier = Modifier.padding(vertical = 24.dp))
        return
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        items(items, key = { it.id }) { track ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(Panel, RoundedCornerShape(14.dp)).animateContentSize(tween(260)).clickable { onPlay(track) }.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).background(Color(0xFF30234F), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MusicNote, null, tint = Accent)
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1)
                }
                IconButton(onClick = { onFavorite(track.id) }) { Icon(if (track.id in favorites) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null, tint = if (track.id in favorites) Accent else Muted) }
                IconButton(onClick = { onAdd(track) }) { Icon(Icons.Rounded.Add, "Добавить в текущий список", tint = Muted) }
            }
        }
    }
}


@Composable
private fun AnimatedEqualizer(active: Boolean, tint: Color) {
    val transition = rememberInfiniteTransition(label = "nova_equalizer")
    val heights = (0 until 5).map { index ->
        val animated by transition.animateFloat(
            initialValue = 4f,
            targetValue = if (active) (12f + (index % 3) * 5f) else 4f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 380 + index * 95, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar_$index"
        )
        animated
    }
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        heights.forEach { height ->
            Box(Modifier.width(3.dp).height(height.dp).background(tint.copy(alpha = if (active) 1f else 0.45f), RoundedCornerShape(4.dp)))
        }
    }
}


private fun Modifier.glassSurface(shape: RoundedCornerShape): Modifier = this
    .background(
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = if (Night == Color(0xFF0B0B10)) 0.105f else 0.72f),
                Accent.copy(alpha = if (Night == Color(0xFF0B0B10)) 0.075f else 0.10f),
                Color.White.copy(alpha = if (Night == Color(0xFF0B0B10)) 0.035f else 0.48f)
            )
        ),
        shape
    )
    .border(
        width = 1.dp,
        brush = Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.34f), Accent.copy(alpha = 0.20f), Color.White.copy(alpha = 0.07f))
        ),
        shape = shape
    )
