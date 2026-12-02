package com.flowstate.app

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt
import kotlin.random.Random

private data class PokemonCompanion(val id:String,val name:String,val gifPath:String,val height:Int,val speed:Int,val enabled:Boolean)

private object PokemonCompanionStore {
    private const val PREFS = "flowstate_pokemon_companions"
    private fun prefs(context:android.content.Context)=context.getSharedPreferences(PREFS,android.content.Context.MODE_PRIVATE)
    fun read(context:android.content.Context):List<PokemonCompanion> = runCatching {
        val a=JSONArray(prefs(context).getString("companions","[]") ?: "[]")
        (0 until a.length()).mapNotNull { i ->
            val o=a.optJSONObject(i) ?: return@mapNotNull null
            val path=o.optString("gifPath")
            if(!File(path).isFile) null else PokemonCompanion(o.optString("id"),o.optString("name","Pokemon"),path,o.optInt("height",0).coerceIn(0,240),o.optInt("speed",8).coerceIn(3,20),o.optBoolean("enabled",true))
        }
    }.getOrDefault(emptyList())
    fun save(context:android.content.Context,list:List<PokemonCompanion>) {
        val a=JSONArray()
        list.forEach { p -> a.put(JSONObject().put("id",p.id).put("name",p.name).put("gifPath",p.gifPath).put("height",p.height).put("speed",p.speed).put("enabled",p.enabled)) }
        prefs(context).edit().putString("companions",a.toString()).apply()
    }
    fun delete(context:android.content.Context,p:PokemonCompanion) {
        val root=File(context.filesDir,"pokemon_companions").canonicalFile
        runCatching { val f=File(p.gifPath).canonicalFile; if(f.path.startsWith(root.path+File.separator)) f.delete() }
    }
}

@Composable
internal fun PokemonCompanionSettings(onChanged: () -> Unit = {}) {
    val context= LocalContext.current
    var companions by remember { mutableStateOf(PokemonCompanionStore.read(context)) }
    var show by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("My Pokémon") }
    var dexNumber by remember { mutableStateOf("25") }
    var shiny by remember { mutableStateOf(false) }
    var spriteError by remember { mutableStateOf<String?>(null) }
    var height by remember { mutableIntStateOf(0) }
    var speed by remember { mutableIntStateOf(8) }
    var pending by remember { mutableStateOf(false) }
    val picker= rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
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
                    PokemonCompanion(UUID.randomUUID().toString(),name.ifBlank { "My Pokémon" },file.absolutePath,height,speed,true)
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
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("POKÉMON COMPANIONS",color=FlowBlue,fontSize=11.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
        Text("Import animated GIFs and let them wander across every main tab.",fontSize=11.sp)
        TextButton(onClick={show=true}) { Text("Manage Pokémon companions") }
    }
    if(show) AlertDialog(
        onDismissRequest={show=false},
        title={Text("Pokémon companions")},
        text={
            Column(Modifier.fillMaxWidth().heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("Pokédex sprites · Animated Gen 5",fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold)
                OutlinedTextField(value=dexNumber,onValueChange={dexNumber=it.filter(Char::isDigit).take(4)},label={Text("Pokédex number (1–649)")},singleLine=true)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Shiny sprite",modifier=Modifier.weight(1f))
                    Switch(checked=shiny,onCheckedChange={shiny=it})
                }
                Button(enabled=!pending && (dexNumber.toIntOrNull() ?: 0) in 1..649,onClick={
                    pending=true
                    val number=dexNumber.toInt()
                    val useShiny=shiny
                    val nickname=name.ifBlank { "Pokémon #" + number }
                    Thread {
                        val result=runCatching {
                            val shinyPath=if(useShiny) "shiny/" else ""
                            val url=URL("https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/versions/generation-v/black-white/animated/" + shinyPath + number + ".gif")
                            val connection=url.openConnection() as HttpURLConnection
                            connection.connectTimeout=12000
                            connection.readTimeout=20000
                            try {
                                if(connection.responseCode!=HttpURLConnection.HTTP_OK) error("No animated Gen 5 sprite found for #" + number)
                                val folder=File(context.filesDir,"pokemon_companions").apply { mkdirs() }
                                val destination=File(folder,"gen5-" + number + "-" + UUID.randomUUID() + ".gif")
                                connection.inputStream.use { input -> destination.outputStream().use { output -> input.copyTo(output) } }
                                PokemonCompanion(UUID.randomUUID().toString(),nickname,destination.absolutePath,height,speed,true)
                            } finally { connection.disconnect() }
                        }
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            result.onSuccess { companions=companions+it; PokemonCompanionStore.save(context,companions); onChanged(); spriteError=null }
                                .onFailure { spriteError=it.message ?: "Sprite download failed." }
                            pending=false
                        }
                    }.start()
                }) { Text(if(pending) "Loading sprite…" else "＋ Add Gen 5 Pokémon") }
                spriteError?.let { Text(it,color=MaterialTheme.colorScheme.error,fontSize=11.sp) }
                Text("Or import your own GIF",fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold)
                OutlinedTextField(value=name,onValueChange={name=it},label={Text("Companion name")},singleLine=true)
                Text("Flying height · $height",fontSize=12.sp)
                Slider(value=height.toFloat(),onValueChange={height=it.roundToInt()},valueRange=0f..240f)
                Text(if(height==0) "Ground level" else "Hovering above the ground",fontSize=10.sp)
                Text("Wandering speed · $speed",fontSize=12.sp)
                Slider(value=speed.toFloat(),onValueChange={speed=it.roundToInt()},valueRange=3f..20f)
                Button(onClick={picker.launch("image/gif")},enabled=!pending) { Text(if(pending) "Importing…" else "＋ Import GIF") }
                companions.forEach { p ->
                    Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold)
                                Text(if(p.height==0) "Ground level" else "Flying · height ${p.height}",fontSize=10.sp)
                            }
                            Switch(checked=p.enabled,onCheckedChange={v -> companions=companions.map { if(it.id==p.id) it.copy(enabled=v) else it }; PokemonCompanionStore.save(context,companions);onChanged()})
                            TextButton(onClick={companions=companions.filterNot{it.id==p.id};PokemonCompanionStore.save(context,companions);PokemonCompanionStore.delete(context,p);onChanged()}) { Text("Remove") }
                        }
                        Text("Elevation · ${p.height}",fontSize=11.sp)
                        Slider(value=p.height.toFloat(),onValueChange={v -> companions=companions.map { if(it.id==p.id) it.copy(height=v.roundToInt()) else it }; PokemonCompanionStore.save(context,companions);onChanged()},valueRange=0f..240f)
                        Text("Movement speed · ${p.speed}",fontSize=11.sp)
                        Slider(value=p.speed.toFloat(),onValueChange={v -> companions=companions.map { if(it.id==p.id) it.copy(speed=v.roundToInt()) else it }; PokemonCompanionStore.save(context,companions);onChanged()},valueRange=3f..20f)
                    }
                    HorizontalDivider()
                }
                Text("GIFs are stored locally on this device. Companions appear on all main tabs; flying height is adjustable per Pokémon.",fontSize=10.sp)
            }
        },
        confirmButton={TextButton(onClick={show=false}){Text("Done")}}
    )
}

@Composable
internal fun PokemonCompanionOverlay(tabKey:String, refreshKey:Int=0) {
    val context= LocalContext.current
    val companions= remember(refreshKey) { PokemonCompanionStore.read(context).filter { it.enabled } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current.density
        val maxX=(constraints.maxWidth/ density - 72f).coerceAtLeast(0f)
        val maxY=(constraints.maxHeight/ density - 72f).coerceAtLeast(0f)
        companions.forEachIndexed { index,p ->
            key(p.id,tabKey) {
                val x= remember { Animatable(Random.nextFloat()*maxX) }
                val y= remember { Animatable(Random.nextFloat()*maxY) }
                LaunchedEffect(p.id,tabKey,maxX,maxY) {
                    while(true) {
                        val nx=Random.nextFloat()*maxX
                        val ny=(Random.nextFloat()*maxY - p.height).coerceIn(0f,maxY)
                        val duration=(12000-p.speed*450).coerceIn(3000,11000)
                        kotlinx.coroutines.coroutineScope {
                            launch { x.animateTo(nx,tween(duration)) }
                            launch { y.animateTo(ny,tween(duration)) }
                        }
                        delay(Random.nextLong(700,2200))
                    }
                }
                AndroidView(
                    modifier=Modifier.offset { IntOffset((x.value*density).roundToInt(),(y.value*density).roundToInt()) }.size(68.dp),
                    factory={ ctx ->
                        ImageView(ctx).apply {
                            isClickable=false
                            isFocusable=false
                            scaleType=ImageView.ScaleType.FIT_CENTER
                            runCatching {
                                if (android.os.Build.VERSION.SDK_INT >= 28) {
                                    val source=ImageDecoder.createSource(File(p.gifPath))
                                    val drawable=ImageDecoder.decodeDrawable(source)
                                    setImageDrawable(drawable)
                                    if(drawable is AnimatedImageDrawable) drawable.start()
                                }
                            }
                        }
                    },
                    update={ view ->
                        view.contentDescription=p.name
                    }
                )
            }
        }
    }
}
