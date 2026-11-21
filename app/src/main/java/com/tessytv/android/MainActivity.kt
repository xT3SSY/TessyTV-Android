package com.tessytv.android

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tessytv.android.data.DatabaseHelper
import com.tessytv.android.data.PlaylistImporter
import com.tessytv.android.data.StreamClassifier
import com.tessytv.android.data.StreamItem
import com.tessytv.android.player.VlcPlayerActivity
import com.tessytv.android.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val db = DatabaseHelper(applicationContext)
        setContent {
            TessyTheme {
                TessyAppRoot(db)
            }
        }
    }
}

private enum class AppTab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Default.Home),
    Channels("Channels", Icons.Default.List),
    Movies("Movies", Icons.Default.PlayArrow),
    Series("Series", Icons.Default.Menu),
    Settings("Settings", Icons.Default.Settings)
}

@Composable
private fun TessyAppRoot(db: DatabaseHelper) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("tessytv_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var currentTab by remember {
        val hasUrl = !prefs.getString("m3u_url", "").isNullOrBlank()
        mutableStateOf(if (hasUrl) AppTab.Home else AppTab.Settings)
    }
    var favUrls by remember { mutableStateOf(emptySet<String>()) }
    var refreshSignal by remember { mutableIntStateOf(0) }
    var jumpToSeriesSearch by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refreshSignal) {
        favUrls = withContext(Dispatchers.IO) { db.getFavoriteUrls() }
    }

    fun openPlayer(item: StreamItem) {
        scope.launch(Dispatchers.IO) { db.addRecent(item) }
        val intent = Intent(context, VlcPlayerActivity::class.java).apply {
            putExtra("url", item.url)
            putExtra("title", item.title)
            putExtra("is_live", item.kind == "Channels")
        }
        context.startActivity(intent)
    }

    fun toggleFav(item: StreamItem) {
        scope.launch {
            val added = withContext(Dispatchers.IO) { db.toggleFavorite(item) }
            favUrls = withContext(Dispatchers.IO) { db.getFavoriteUrls() }
            refreshSignal++
            Toast.makeText(
                context,
                if (added) "Aggiunto ai Preferiti" else "Rimosso dai Preferiti",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun startOfflineDownload(item: StreamItem) {
        try {
            val safeName = item.title.replace(Regex("""[^a-zA-Z0-9._ -]"""), "_").take(80)
            val ext = if (item.url.lowercase().contains(".mkv")) ".mkv" else ".mp4"
            val req = DownloadManager.Request(Uri.parse(item.url))
                .setTitle(item.title)
                .setDescription("Download offline TessyTV")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "TessyTV/$safeName$ext")
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            Toast.makeText(context, "Download avviato in Download/TessyTV", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Errore download: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF0A1224), LiquidBgDark, LiquidBgDeep))
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("TessyTV", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = currentTab.label,
                        color = AccentCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x2E38BDF8))
                            .border(1.dp, Color(0x7338BDF8), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }

            // Contenuto principale
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = 86.dp)
            ) {
                when (currentTab) {
                    AppTab.Home -> HomeScreen(
                        db = db,
                        refreshSignal = refreshSignal,
                        favUrls = favUrls,
                        onPlay = ::openPlayer,
                        onToggleFav = ::toggleFav,
                        onOpenSeriesSearch = { seriesTitle ->
                            jumpToSeriesSearch = seriesTitle
                            currentTab = AppTab.Series
                        }
                    )
                    AppTab.Channels, AppTab.Movies, AppTab.Series -> CatalogScreen(
                        db = db,
                        kind = currentTab.label,
                        favUrls = favUrls,
                        initialSearch = if (currentTab == AppTab.Series) jumpToSeriesSearch else null,
                        onConsumeInitialSearch = { jumpToSeriesSearch = null },
                        onPlay = ::openPlayer,
                        onToggleFav = ::toggleFav,
                        onDownload = ::startOfflineDownload
                    )
                    AppTab.Settings -> SettingsScreen(
                        db = db,
                        prefs = prefs,
                        onImportComplete = {
                            refreshSignal++
                            currentTab = AppTab.Channels
                        }
                    )
                }
            }
        }

        // Dock inferiore flottante Liquid Glass
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .fillMaxWidth()
                .height(68.dp)
                .clip(RoundedCornerShape(34.dp))
                .background(LiquidDockFill)
                .border(1.2.dp, LiquidBorder, RoundedCornerShape(34.dp))
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppTab.values().forEach { tab ->
                val selected = tab == currentTab
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = 6.dp, horizontal = 2.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(if (selected) Color(0x88000000) else Color.Transparent)
                        .clickable { currentTab = tab }
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) AccentCyan else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = tab.label,
                        color = if (selected) AccentCyan else Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    db: DatabaseHelper,
    refreshSignal: Int,
    favUrls: Set<String>,
    onPlay: (StreamItem) -> Unit,
    onToggleFav: (StreamItem) -> Unit,
    onOpenSeriesSearch: (String) -> Unit
) {
    var selectedSection by remember { mutableIntStateOf(0) }
    val sections = listOf("Preferiti", "Recenti", "Ultimi Aggiunti")
    var favs by remember { mutableStateOf(emptyList<StreamItem>()) }
    var recents by remember { mutableStateOf(emptyList<StreamItem>()) }
    var added by remember { mutableStateOf(emptyList<StreamItem>()) }

    LaunchedEffect(refreshSignal, selectedSection) {
        withContext(Dispatchers.IO) {
            favs = db.getFavorites()
            recents = db.getRecents()
            added = db.getRecentlyAdded(25)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            sections.forEachIndexed { idx, label ->
                val active = selectedSection == idx
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (active) Color(0x3838BDF8) else LiquidCardFill)
                        .border(1.dp, if (active) AccentCyan else LiquidBorder, RoundedCornerShape(18.dp))
                        .clickable { selectedSection = idx }
                        .padding(vertical = 10.dp)
                ) {
                    Text(
                        text = label,
                        color = if (active) AccentCyan else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        val list = when (selectedSection) {
            0 -> favs
            1 -> recents
            else -> added
        }

        if (list.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nessun elemento in ${sections[selectedSection]}", color = TextSecondary)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { "${selectedSection}_${it.url}_${it.title}" }) { item ->
                    StreamRowCard(
                        item = item,
                        showPoster = selectedSection == 2,
                        isFavorite = favUrls.contains(item.url),
                        showDownload = false,
                        onClick = {
                            if (selectedSection == 2 && item.kind == "Series") {
                                onOpenSeriesSearch(item.title)
                            } else {
                                onPlay(item)
                            }
                        },
                        onToggleFav = { onToggleFav(item) },
                        onDownload = {}
                    )
                }
            }
        }
    }
}

@Composable
private fun CatalogScreen(
    db: DatabaseHelper,
    kind: String,
    favUrls: Set<String>,
    initialSearch: String?,
    onConsumeInitialSearch: () -> Unit,
    onPlay: (StreamItem) -> Unit,
    onToggleFav: (StreamItem) -> Unit,
    onDownload: (StreamItem) -> Unit
) {
    var searchQuery by remember(kind) { mutableStateOf("") }
    var groups by remember(kind) { mutableStateOf(emptyList<String>()) }
    var selectedGroup by remember(kind) { mutableStateOf<String?>(null) }
    var itemsList by remember(kind) { mutableStateOf(emptyList<StreamItem>()) }
    var expandedSeries by remember(kind) { mutableStateOf<String?>(null) }
    var expandedSeason by remember(kind) { mutableStateOf<String?>(null) }

    LaunchedEffect(initialSearch) {
        if (!initialSearch.isNullOrBlank()) {
            searchQuery = initialSearch
            selectedGroup = null
            onConsumeInitialSearch()
        }
    }

    LaunchedEffect(kind) {
        groups = withContext(Dispatchers.IO) { db.getGroups(kind) }
    }

    LaunchedEffect(kind, selectedGroup, searchQuery) {
        itemsList = withContext(Dispatchers.IO) {
            when {
                searchQuery.isNotBlank() -> db.search(kind, searchQuery.trim())
                selectedGroup != null -> db.getItemsByGroup(kind, selectedGroup!!)
                else -> emptyList()
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        // Barra di ricerca
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Cerca in $kind...", color = TextSecondary) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AccentCyan) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Pulisci", tint = Color.White)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentCyan,
                unfocusedBorderColor = LiquidBorder,
                focusedContainerColor = LiquidCardFill,
                unfocusedContainerColor = LiquidCardFill,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
        )

        // Pulsante torna alle categorie se siamo dentro un gruppo
        if (selectedGroup != null && searchQuery.isBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x2838BDF8))
                    .clickable {
                        selectedGroup = null
                        expandedSeries = null
                        expandedSeason = null
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Indietro", tint = AccentCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(selectedGroup ?: "", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }

        if (selectedGroup == null && searchQuery.isBlank()) {
            // Elenco Categorie
            if (groups.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Nessuna categoria. Importa una lista da Settings.", color = TextSecondary)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(groups, key = { it }) { grp ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(LiquidCardFill)
                                .border(1.dp, LiquidBorder, RoundedCornerShape(14.dp))
                                .clickable { selectedGroup = grp }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(grp, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = AccentCyan)
                        }
                    }
                }
            }
        } else if (kind == "Series") {
            // Albero Serie -> Stagioni -> Episodi
            val seriesMap = remember(itemsList) {
                itemsList.groupBy { StreamClassifier.getBaseTitle(it.title) }
                    .toSortedMap(String.CASE_INSENSITIVE_ORDER)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                seriesMap.forEach { (seriesName, episodes) ->
                    val seasonsMap = episodes.groupBy { StreamClassifier.extractSeasonNumber(it.title) }.toSortedMap()
                    val isSeriesOpen = expandedSeries == seriesName

                    item(key = "ser_$seriesName") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isSeriesOpen) Color(0x3D2563EB) else LiquidCardFill)
                                .border(1.dp, if (isSeriesOpen) AccentCyan else LiquidBorder, RoundedCornerShape(14.dp))
                                .clickable {
                                    expandedSeries = if (isSeriesOpen) null else seriesName
                                    expandedSeason = if (!isSeriesOpen && seasonsMap.size == 1) "${seriesName}::${seasonsMap.firstKey()}" else null
                                }
                                .padding(horizontal = 14.dp, vertical = 13.dp)
                        ) {
                            Text(seriesName, color = if (isSeriesOpen) AccentIce else Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            Text("${seasonsMap.size} Stag.", color = TextSecondary, fontSize = 12.sp)
                        }
                    }

                    if (isSeriesOpen) {
                        if (seasonsMap.size == 1) {
                            val eps = seasonsMap.values.first()
                            items(eps, key = { "ep_${it.id}_${it.url}" }) { ep ->
                                Box(modifier = Modifier.padding(start = 18.dp)) {
                                    StreamRowCard(ep, false, favUrls.contains(ep.url), true, { onPlay(ep) }, { onToggleFav(ep) }, { onDownload(ep) })
                                }
                            }
                        } else {
                            seasonsMap.forEach { (sNum, eps) ->
                                val sKey = "$seriesName::$sNum"
                                val isSeasonOpen = expandedSeason == sKey
                                item(key = "st_$sKey") {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isSeasonOpen) Color(0x3338BDF8) else Color(0x2238BDF8))
                                            .clickable { expandedSeason = if (isSeasonOpen) null else sKey }
                                            .padding(horizontal = 14.dp, vertical = 11.dp)
                                    ) {
                                        Text("Stagione $sNum", color = AccentIce, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text("${eps.size} ep.", color = TextSecondary, fontSize = 12.sp)
                                    }
                                }
                                if (isSeasonOpen) {
                                    items(eps, key = { "ep_${it.id}_${it.url}" }) { ep ->
                                        Box(modifier = Modifier.padding(start = 26.dp)) {
                                            StreamRowCard(ep, false, favUrls.contains(ep.url), true, { onPlay(ep) }, { onToggleFav(ep) }, { onDownload(ep) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Lista Canali / Film
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(itemsList, key = { "${it.id}_${it.url}" }) { item ->
                    StreamRowCard(
                        item = item,
                        showPoster = kind == "Movies",
                        isFavorite = favUrls.contains(item.url),
                        showDownload = kind == "Movies",
                        onClick = { onPlay(item) },
                        onToggleFav = { onToggleFav(item) },
                        onDownload = { onDownload(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamRowCard(
    item: StreamItem,
    showPoster: Boolean,
    isFavorite: Boolean,
    showDownload: Boolean,
    onClick: () -> Unit,
    onToggleFav: () -> Unit,
    onDownload: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(LiquidCardFill)
            .border(1.dp, LiquidBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        if (showPoster && item.logo.isNotBlank()) {
            AsyncImage(
                model = item.logo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 38.dp, height = 52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x22FFFFFF))
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = item.title,
            color = Color.White,
            fontSize = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (showDownload) {
            IconButton(onClick = onDownload, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Scarica", tint = TextSecondary, modifier = Modifier.size(20.dp))
            }
        }
        IconButton(onClick = onToggleFav, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.Star,
                contentDescription = "Preferito",
                tint = if (isFavorite) AccentCyan else TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun SettingsScreen(
    db: DatabaseHelper,
    prefs: android.content.SharedPreferences,
    onImportComplete: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var useXtream by remember { mutableStateOf(false) }
    var m3uUrl by remember { mutableStateOf(prefs.getString("m3u_url", "") ?: "") }
    var xtHost by remember { mutableStateOf(prefs.getString("xt_host", "") ?: "") }
    var xtUser by remember { mutableStateOf(prefs.getString("xt_user", "") ?: "") }
    var xtPass by remember { mutableStateOf(prefs.getString("xt_pass", "") ?: "") }
    var statusMsg by remember { mutableStateOf("Inserisci il link M3U o le credenziali Xtream.") }
    var isImporting by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(LiquidCardFill)
            .border(1.dp, LiquidBorder, RoundedCornerShape(22.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Configurazione Sorgente IPTV", color = AccentCyan, fontSize = 18.sp, fontWeight = FontWeight.Bold)

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(selected = !useXtream, onClick = { useXtream = false }, label = { Text("Link M3U") })
            FilterChip(selected = useXtream, onClick = { useXtream = true }, label = { Text("Xtream Codes") })
        }

        if (!useXtream) {
            OutlinedTextField(
                value = m3uUrl,
                onValueChange = { m3uUrl = it },
                label = { Text("URL Playlist M3U") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            OutlinedTextField(value = xtHost, onValueChange = { xtHost = it }, label = { Text("Server URL (http://...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = xtUser, onValueChange = { xtUser = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = xtPass, onValueChange = { xtPass = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                enabled = !isImporting,
                onClick = {
                    val finalUrl = if (useXtream) {
                        val h = xtHost.trim().trimEnd('/')
                        "$h/get.php?username=${Uri.encode(xtUser.trim())}&password=${Uri.encode(xtPass.trim())}&type=m3u_plus&output=ts"
                    } else {
                        m3uUrl.trim()
                    }
                    if (finalUrl.isBlank()) {
                        statusMsg = "Inserisci un URL valido."
                        return@Button
                    }
                    prefs.edit()
                        .putString("m3u_url", finalUrl)
                        .putString("xt_host", xtHost.trim())
                        .putString("xt_user", xtUser.trim())
                        .putString("xt_pass", xtPass.trim())
                        .apply()

                    isImporting = true
                    statusMsg = "Connessione al server IPTV..."
                    scope.launch {
                        try {
                            val total = PlaylistImporter.importFromUrl(db, finalUrl) { count ->
                                statusMsg = "Importati $count elementi..."
                            }
                            statusMsg = "Completato! $total elementi salvati."
                            isImporting = false
                            onImportComplete()
                        } catch (e: Exception) {
                            statusMsg = "Errore: ${e.message}"
                            isImporting = false
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color(0xFF06101C)),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (isImporting) "Caricamento..." else "Salva e Carica", fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                enabled = !isImporting,
                onClick = {
                    scope.launch(Dispatchers.IO) { db.clearChannels() }
                    statusMsg = "Database svuotato."
                }
            ) {
                Text("Svuota", color = Color(0xFFF87171))
            }
        }

        if (isImporting) {
            LinearProgressIndicator(color = AccentCyan, modifier = Modifier.fillMaxWidth())
        }
        Text(statusMsg, color = AccentIce, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

