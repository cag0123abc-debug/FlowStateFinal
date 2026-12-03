package com.flowstate.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt
import kotlin.random.Random

private data class PokemonSpecies(val dexNumber:Int,val name:String)
private data class PokemonCompanion(
    val id:String,
    val name:String,
    val gifPath:String,
    val height:Int,
    val speed:Int,
    val enabled:Boolean,
    val dexNumber:Int=0,
    val shiny:Boolean=false
)

private object PokemonDexRepository {
    private const val PREFS = "flowstate_pokemon_companions"
    private const val CACHE_KEY = "national_dex_species_v1"

    suspend fun load(context:android.content.Context):List<PokemonSpecies> = withContext(Dispatchers.IO) {
        val prefs=context.getSharedPreferences(PREFS,android.content.Context.MODE_PRIVATE)
        val cached=runCatching {
            val array=JSONArray(prefs.getString(CACHE_KEY,"[]") ?: "[]")
            (0 until array.length()).mapNotNull { index ->
                val item=array.optJSONObject(index) ?: return@mapNotNull null
                val id=item.optInt("id")
                val name=item.optString("name")
                if(id in 1..1025 && name.isNotBlank()) PokemonSpecies(id,name) else null
            }.sortedBy { it.dexNumber }.takeIf { it.map { species -> species.dexNumber }==(1..1025).toList() }
        }.getOrNull()
        if(cached!=null)return@withContext cached

        val connection=URL("https://pokeapi.co/api/v2/pokemon-species?limit=1025&offset=0").openConnection() as HttpURLConnection
        connection.connectTimeout=12000
        connection.readTimeout=20000
        try {
            if(connection.responseCode!=HttpURLConnection.HTTP_OK) error("Pokédex request failed (HTTP ${connection.responseCode}).")
            val json=JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val results=json.optJSONArray("results") ?: error("Pokédex response was incomplete.")
            val species=(0 until results.length()).mapNotNull { index ->
                val item=results.optJSONObject(index) ?: return@mapNotNull null
                val url=item.optString("url")
                val id=Regex("/pokemon-species/(\\d+)/?$").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: return@mapNotNull null
                if(id !in 1..1025)return@mapNotNull null
                PokemonSpecies(id,formatPokemonName(item.optString("name")))
            }.sortedBy { it.dexNumber }
            require(species.size==1025 && species.map { it.dexNumber }==(1..1025).toList()) {
                "The National Pokédex did not return all 1,025 species."
            }
            val saved=JSONArray()
            species.forEach { saved.put(JSONObject().put("id",it.dexNumber).put("name",it.name)) }
            prefs.edit().putString(CACHE_KEY,saved.toString()).apply()
            species
        } finally { connection.disconnect() }
    }

    private fun formatPokemonName(slug:String):String {
        val special=mapOf(
            "nidoran-f" to "Nidoran♀","nidoran-m" to "Nidoran♂","mr-mime" to "Mr. Mime",
            "mime-jr" to "Mime Jr.","mr-rime" to "Mr. Rime","farfetchd" to "Farfetch'd",
            "sirfetchd" to "Sirfetch'd","ho-oh" to "Ho-Oh","flabebe" to "Flabébé",
            "type-null" to "Type: Null","jangmo-o" to "Jangmo-o","hakamo-o" to "Hakamo-o",
            "kommo-o" to "Kommo-o"
        )
        return special[slug] ?: slug.split("-").joinToString("-") { part ->
            part.replaceFirstChar { if(it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }
}

private object PokemonSpriteSources {
    private const val ROOT="https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon"
    fun candidates(id:Int,shiny:Boolean):List<Pair<String,String>> {
        val variant=if(shiny) "shiny/" else ""
        return listOf(
            "$ROOT/versions/generation-v/black-white/animated/${variant}$id.gif" to "gif",
            "$ROOT/versions/generation-v/black-white/${variant}$id.png" to "png",
            "$ROOT/other/showdown/${variant}$id.gif" to "gif",
            "$ROOT/other/home/${variant}$id.png" to "png",
            "$ROOT/versions/generation-ix/scarlet-violet/${variant}$id.png" to "png",
            "$ROOT/${variant}$id.png" to "png"
        )
    }

    fun download(context:android.content.Context,id:Int,shiny:Boolean):File {
        val folder=File(context.filesDir,"pokemon_companions").apply { mkdirs() }
        var lastError:Throwable?=null
        for((address,extension) in candidates(id,shiny)) {
            val connection=try { URL(address).openConnection() as HttpURLConnection } catch(error:Throwable) { lastError=error; continue }
            try {
                connection.connectTimeout=8000
                connection.readTimeout=15000
                connection.instanceFollowRedirects=true
                if(connection.responseCode!=HttpURLConnection.HTTP_OK) continue
                val destination=File(folder,"dex-${id}-${if(shiny) "shiny" else "normal"}-${UUID.randomUUID()}.$extension")
                connection.inputStream.use { input -> destination.outputStream().use { output -> input.copyTo(output) } }
                if(destination.length()>100L)return destination
                destination.delete()
            } catch(error:Throwable) {
                lastError=error
            } finally { connection.disconnect() }
        }
        throw lastError ?: IllegalStateException("No compatible sprite was found for National Dex #$id.")
    }
}

private suspend fun loadPokemonThumbnail(context:android.content.Context,id:Int,shiny:Boolean):Bitmap? = withContext(Dispatchers.IO) {
    val folder=File(context.cacheDir,"pokemon_sprite_thumbnails").apply { mkdirs() }
    val variant=if(shiny) "shiny/" else ""
    val cached=File(folder,"$id-${if(shiny) "shiny" else "normal"}.png")
    if(cached.isFile)BitmapFactory.decodeFile(cached.absolutePath)?.let { return@withContext it }
    val urls=listOf(
        "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/other/home/${variant}$id.png",
        "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/versions/generation-ix/scarlet-violet/${variant}$id.png",
        "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/${variant}$id.png"
    )
    for(address in urls) {
        val connection=runCatching { URL(address).openConnection() as HttpURLConnection }.getOrNull() ?: continue
        try {
            connection.connectTimeout=6000
            connection.readTimeout=10000
            if(connection.responseCode!=HttpURLConnection.HTTP_OK)continue
            val bytes=connection.inputStream.use { it.readBytes() }
            if(bytes.isNotEmpty()) {
                cached.writeBytes(bytes)
                BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.let { return@withContext it }
            }
        } catch(_:Throwable) {
        } finally { connection.disconnect() }
    }
    null
}

@Composable
private fun PokemonSpriteThumbnail(dexNumber:Int,shiny:Boolean) {
    val context=LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue=null,key1=dexNumber,key2=shiny) {
        value=loadPokemonThumbnail(context,dexNumber,shiny)
    }
    if(bitmap!=null) {
        Image(bitmap!!.asImageBitmap(),contentDescription=null,modifier=Modifier.size(46.dp),contentScale=ContentScale.Fit)
    } else {
        Surface(modifier=Modifier.size(46.dp),shape=MaterialTheme.shapes.medium,color=FlowBlue.copy(alpha=.08f)) {
            Box(contentAlignment=Alignment.Center) { Text("#$dexNumber",fontSize=10.sp,color=FlowBlue) }
        }
    }
}

private object PokemonCompanionStore {
    private const val PREFS = "flowstate_pokemon_companions"
    private fun prefs(context:android.content.Context)=context.getSharedPreferences(PREFS,android.content.Context.MODE_PRIVATE)
    fun read(context:android.content.Context):List<PokemonCompanion> = runCatching {
        val a=JSONArray(prefs(context).getString("companions","[]") ?: "[]")
        (0 until a.length()).mapNotNull { i ->
            val o=a.optJSONObject(i) ?: return@mapNotNull null
            val path=o.optString("gifPath")
            if(!File(path).isFile) null else PokemonCompanion(
                o.optString("id"),o.optString("name","Pokemon"),path,
                o.optInt("height",0).coerceIn(0,240),o.optInt("speed",8).coerceIn(3,20),
                o.optBoolean("enabled",true),o.optInt("dexNumber",0).coerceIn(0,1025),o.optBoolean("shiny",false)
            )
        }
    }.getOrDefault(emptyList())
    fun save(context:android.content.Context,list:List<PokemonCompanion>) {
        val a=JSONArray()
        list.forEach { p -> a.put(JSONObject().put("id",p.id).put("name",p.name).put("gifPath",p.gifPath).put("height",p.height).put("speed",p.speed).put("enabled",p.enabled).put("dexNumber",p.dexNumber).put("shiny",p.shiny)) }
        prefs(context).edit().putString("companions",a.toString()).apply()
    }
    fun delete(context:android.content.Context,p:PokemonCompanion) {
        val root=File(context.filesDir,"pokemon_companions").canonicalFile
        runCatching { val f=File(p.gifPath).canonicalFile; if(f.path.startsWith(root.path+File.separator)) f.delete() }
    }
}

@Composable
internal fun PokemonCompanionSettings(onChanged: () -> Unit = {}) {
    val context=LocalContext.current
    var companions by remember { mutableStateOf(PokemonCompanionStore.read(context)) }
    var show by remember { mutableStateOf(false) }
    var species by remember { mutableStateOf<List<PokemonSpecies>>(emptyList()) }
    var dexLoading by remember { mutableStateOf(false) }
    var dexError by remember { mutableStateOf<String?>(null) }
    var dexReloadKey by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var shiny by remember { mutableStateOf(false) }
    var spriteError by remember { mutableStateOf<String?>(null) }
    var height by remember { mutableIntStateOf(0) }
    var speed by remember { mutableIntStateOf(14) }
    var selectedRegion by remember { mutableStateOf("All") }
    var pending by remember { mutableStateOf(false) }

    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if(uris.isNotEmpty()) {
            pending=true
            val chosen=uris.toList()
            Thread {
                val folder=File(context.filesDir,"pokemon_companions").apply { mkdirs() }
                val added=chosen.mapNotNull { uri -> runCatching {
                    val mime=context.contentResolver.getType(uri).orEmpty()
                    require(mime=="image/gif" || uri.toString().lowercase().endsWith(".gif")) { "Please select GIF files." }
                    val file=File(folder,"${UUID.randomUUID()}.gif")
                    context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } } ?: error("Could not read GIF")
                    PokemonCompanion(UUID.randomUUID().toString(),nickname.ifBlank { "My Pokémon" },file.absolutePath,height,speed,true)
                }.getOrNull() }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    companions=companions+added
                    PokemonCompanionStore.save(context,companions)
                    onChanged()
                    pending=false
                }
            }.start()
        }
    }

    LaunchedEffect(show,dexReloadKey) {
        if(show && species.isEmpty() && !dexLoading) {
            dexLoading=true
            dexError=null
            runCatching { PokemonDexRepository.load(context) }
                .onSuccess { species=it }
                .onFailure { dexError=it.message ?: "Could not load the National Pokédex." }
            dexLoading=false
        }
    }

    val regionRanges = mapOf(
        "Kanto" to (1..151), "Johto" to (152..251), "Hoenn" to (252..386),
        "Sinnoh" to (387..493), "Unova" to (494..649), "Kalos" to (650..721),
        "Alola" to (722..809), "Galar" to (810..905), "Paldea" to (906..1025)
    )
    val filteredSpecies=remember(species,search,selectedRegion) {
        val query=search.trim().removePrefix("#")
        val region=regionRanges[selectedRegion]
        species.filter { entry ->
            (region==null || entry.dexNumber in region) &&
                (query.isBlank() || entry.name.contains(query,ignoreCase=true) || entry.dexNumber.toString().contains(query))
        }
    }

    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("POKÉMON COMPANIONS",color=FlowBlue,fontSize=11.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
        Text("Choose from the full National Pokédex, import your own GIFs, and let your companions wander across every tab.",fontSize=11.sp)
        TextButton(onClick={show=true}) { Text("Browse Pokémon & manage companions") }
        Text("${companions.size} companion${if(companions.size==1) "" else "s"} saved",fontSize=10.sp,color=FlowInk.copy(alpha=.62f))
    }

    if(show) AlertDialog(
        onDismissRequest={if(!pending)show=false},
        title={Text("Pokémon companions")},
        text={
            Column(Modifier.fillMaxWidth().heightIn(max=500.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("NATIONAL POKÉDEX · 1,025 SPECIES",fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold,color=FlowBlue,fontSize=11.sp)
                OutlinedTextField(
                    value=search,
                    onValueChange={search=it},
                    modifier=Modifier.fillMaxWidth(),
                    label={Text("Search by Pokémon name or Dex number")},
                    placeholder={Text("Try Pikachu, Eevee, or 1008")},
                    singleLine=true
                )
                OutlinedTextField(
                    value=nickname,
                    onValueChange={nickname=it},
                    modifier=Modifier.fillMaxWidth(),
                    label={Text("Nickname (optional)")},
                    singleLine=true
                )
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Use shiny sprite",modifier=Modifier.weight(1f),fontSize=12.sp)
                    Switch(checked=shiny,onCheckedChange={shiny=it})
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Flying height · $height",modifier=Modifier.weight(1f),fontSize=11.sp)
                    Text("Speed · $speed",fontSize=11.sp)
                }
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Slider(value=height.toFloat(),onValueChange={height=it.roundToInt()},valueRange=0f..240f,modifier=Modifier.weight(1f))
                    Slider(value=speed.toFloat(),onValueChange={speed=it.roundToInt()},valueRange=3f..20f,modifier=Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    (listOf("All") + regionRanges.keys).forEach { region ->
                        FilterChip(selected=selectedRegion==region,onClick={selectedRegion=region},
                            label={Text(region,fontSize=10.sp)},modifier=Modifier.height(34.dp))
                    }
                }
                if(dexLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Loading all 1,025 Pokémon…",fontSize=11.sp)
                } else if(dexError!=null) {
                    Text(dexError!!,color=MaterialTheme.colorScheme.error,fontSize=11.sp)
                    TextButton(onClick={species=emptyList();dexError=null;dexReloadKey++}) { Text("Retry Pokédex") }
                } else {
                    Text("${filteredSpecies.size} Pokémon · Select a tile to add it",fontSize=10.sp,color=FlowInk.copy(alpha=.62f))
                    LazyVerticalGrid(columns=GridCells.Adaptive(minSize=104.dp),
                        modifier=Modifier.fillMaxWidth().height(250.dp),
                        verticalArrangement=Arrangement.spacedBy(6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        items(filteredSpecies,key={it.dexNumber}) { entry ->
                            Card(modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),
                                colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.55f))) {
                                Column(Modifier.fillMaxWidth().padding(7.dp),horizontalAlignment=Alignment.CenterHorizontally,
                                    verticalArrangement=Arrangement.spacedBy(2.dp)) {
                                    PokemonSpriteThumbnail(entry.dexNumber,shiny)
                                    Text("#${entry.dexNumber.toString().padStart(4,'0')}",fontSize=9.sp,color=FlowInk.copy(alpha=.55f))
                                    Text(entry.name,fontSize=11.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold,maxLines=1)
                                    TextButton(enabled=!pending,onClick={
                                        pending=true
                                        spriteError=null
                                        val selected=entry
                                        val useShiny=shiny
                                        val chosenName=nickname.trim().ifBlank { selected.name }
                                        val chosenHeight=height
                                        val chosenSpeed=speed
                                        Thread {
                                            val result=runCatching {
                                                val file=PokemonSpriteSources.download(context,selected.dexNumber,useShiny)
                                                PokemonCompanion(UUID.randomUUID().toString(),chosenName,file.absolutePath,
                                                    chosenHeight,chosenSpeed,true,selected.dexNumber,useShiny)
                                            }
                                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                result.onSuccess {
                                                    companions=companions+it
                                                    PokemonCompanionStore.save(context,companions)
                                                    onChanged()
                                                    nickname=""
                                                }.onFailure { spriteError=it.message ?: "Could not load this Pokémon's sprite." }
                                                pending=false
                                            }
                                        }.start()
                                    }) { Text("＋ Add",fontSize=10.sp) }
                                }
                            }
                        }
                        if(filteredSpecies.isEmpty() && species.isNotEmpty()) item {
                            Text("No Pokémon match this filter. Try another region or search.",fontSize=11.sp,
                                color=FlowInk.copy(alpha=.62f),modifier=Modifier.padding(12.dp))
                        }
                    }
                }
                if(pending) LinearProgressIndicator(Modifier.fillMaxWidth())
                spriteError?.let { Text(it,color=MaterialTheme.colorScheme.error,fontSize=10.sp) }
                HorizontalDivider()
                Text("YOUR COMPANIONS",fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold,fontSize=12.sp)
                if(companions.isEmpty()) Text("No companions added yet.",fontSize=11.sp,color=FlowInk.copy(alpha=.62f))
                companions.forEach { p ->
                    Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold,fontSize=12.sp)
                                Text(if(p.dexNumber>0) "National Dex #${p.dexNumber}" else "Imported GIF",fontSize=10.sp,color=FlowInk.copy(alpha=.62f))
                            }
                            Switch(checked=p.enabled,onCheckedChange={v ->
                                companions=companions.map { if(it.id==p.id) it.copy(enabled=v) else it }
                                PokemonCompanionStore.save(context,companions);onChanged()
                            })
                            TextButton(onClick={
                                companions=companions.filterNot{it.id==p.id}
                                PokemonCompanionStore.save(context,companions)
                                PokemonCompanionStore.delete(context,p)
                                onChanged()
                            }) { Text("Remove",fontSize=10.sp) }
                        }
                        Text("Elevation · ${p.height}",fontSize=10.sp)
                        Slider(value=p.height.toFloat(),onValueChange={v ->
                            companions=companions.map { if(it.id==p.id) it.copy(height=v.roundToInt()) else it }
                            PokemonCompanionStore.save(context,companions);onChanged()
                        },valueRange=0f..240f)
                        Text("Movement speed · ${p.speed}",fontSize=10.sp)
                        Slider(value=p.speed.toFloat(),onValueChange={v ->
                            companions=companions.map { if(it.id==p.id) it.copy(speed=v.roundToInt()) else it }
                            PokemonCompanionStore.save(context,companions);onChanged()
                        },valueRange=3f..20f)
                    }
                    HorizontalDivider()
                }
                TextButton(onClick={picker.launch("image/gif")},enabled=!pending) { Text("＋ Import a custom GIF") }
                Text("The picker searches all 1,025 species by name or number. Sprite loading follows the same Gen V → Showdown → HOME → Scarlet/Violet fallback order as your Nuzlocke tracker.",fontSize=10.sp,color=FlowInk.copy(alpha=.62f))
            }
        },
        confirmButton={TextButton(onClick={if(!pending)show=false}){Text("Done")}}
    )
}

@Composable
internal fun PokemonCompanionOverlay(tabKey:String, refreshKey:Int=0) {
    val context=LocalContext.current
    val companions=remember(refreshKey) { PokemonCompanionStore.read(context).filter { it.enabled } }
    if(companions.isEmpty()) return
    // Honor the app-wide Reduce motion preference for both movement and animated GIF playback.
    val reduceMotion=remember(refreshKey) { LegacyAppearance.reduceMotion(context) }

    val lifecycleOwner=LocalLifecycleOwner.current
    var appVisible by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer=LifecycleEventObserver { _, event ->
            when(event) {
                Lifecycle.Event.ON_RESUME -> appVisible=true
                Lifecycle.Event.ON_PAUSE -> appVisible=false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density=androidx.compose.ui.platform.LocalDensity.current.density
        val maxX=(constraints.maxWidth/density-72f).coerceAtLeast(0f)
        val maxY=(constraints.maxHeight/density-72f).coerceAtLeast(0f)
        companions.forEach { p ->
            key(p.id) {
                val initialX=remember { Random.nextFloat()*maxX }
                val initialY=remember { Random.nextFloat()*maxY }
                var fromX by remember { mutableFloatStateOf(initialX) }
                var fromY by remember { mutableFloatStateOf(initialY) }
                var targetX by remember { mutableFloatStateOf(initialX) }
                var targetY by remember { mutableFloatStateOf(initialY) }
                val progress=remember { Animatable(0f) }
                val x=fromX+(targetX-fromX)*progress.value
                val y=fromY+(targetY-fromY)*progress.value

                val sprite by produceState<Drawable?>(initialValue=null,key1=p.gifPath) {
                    value=withContext(Dispatchers.IO) {
                        if(android.os.Build.VERSION.SDK_INT>=28) runCatching {
                            ImageDecoder.decodeDrawable(ImageDecoder.createSource(File(p.gifPath)))
                        }.getOrNull() else null
                    }
                }
                val motionActive=appVisible && !reduceMotion
                DisposableEffect(sprite,motionActive) {
                    val animated=sprite as? AnimatedImageDrawable
                    if(motionActive) animated?.start() else animated?.stop()
                    onDispose { animated?.stop() }
                }

                LaunchedEffect(p.id,maxX,maxY,p.height,p.speed,motionActive) {
                    if(!motionActive) {
                        progress.snapTo(0f)
                        return@LaunchedEffect
                    }
                    while(true) {
                        fromX=targetX
                        fromY=targetY
                        targetX=Random.nextFloat()*maxX
                        targetY=(Random.nextFloat()*maxY-p.height).coerceIn(0f,maxY)
                        progress.snapTo(0f)
                        val duration=(4800-p.speed*190).coerceIn(1100,4200)
                        progress.animateTo(1f,tween(duration))
                        delay(Random.nextLong(200,500))
                    }
                }

                AndroidView(
                    modifier=Modifier.size(64.dp).graphicsLayer {
                        translationX=x*density
                        translationY=y*density
                    },
                    factory={ ctx -> ImageView(ctx).apply {
                        isClickable=false
                        isFocusable=false
                        scaleType=ImageView.ScaleType.FIT_CENTER
                    } },
                    update={ view ->
                        view.contentDescription=p.name
                        if(sprite!=null && view.drawable!==sprite) view.setImageDrawable(sprite)
                    }
                )
            }
        }
    }
}