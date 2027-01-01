package it.marco.mqttmanager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private data class Entry(val topic: String, val payload: String, val qos: Int, val retained: Boolean, val time: String)
private data class Preset(val name: String, val topic: String, val payload: String, val qos: Int, val retain: Boolean)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("mqtt_settings", MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val context = LocalContext.current
                var page by remember { mutableIntStateOf(0) }
                var host by remember { mutableStateOf(prefs.getString("host", "") ?: "") }
                var port by remember { mutableStateOf(prefs.getString("port", "1883") ?: "1883") }
                var user by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
                var password by remember { mutableStateOf("") }
                var status by remember { mutableStateOf("Disconnesso") }
                var client by remember { mutableStateOf<MqttAsyncClient?>(null) }
                val messages = remember { mutableStateListOf<Entry>() }
                val latest = remember { mutableStateMapOf<String, Entry>() }
                val expanded = remember { mutableStateMapOf<String, Boolean>() }
                val filters = remember { mutableStateListOf<String>() }
                val active = remember { mutableStateListOf<String>() }
                val presets = remember { mutableStateListOf<Preset>() }
                var topic by remember { mutableStateOf("") }
                var payload by remember { mutableStateOf("") }
                var qos by remember { mutableIntStateOf(0) }
                var retain by remember { mutableStateOf(false) }
                var presetName by remember { mutableStateOf("") }
                var newFilter by remember { mutableStateOf("#") }
                var search by remember { mutableStateOf("") }
                var confirm by remember { mutableStateOf(false) }
                var info by remember { mutableStateOf("") }

                LaunchedEffect(Unit) {
                    runCatching {
                        val a = JSONArray(prefs.getString("filters", "[]"))
                        for (i in 0 until a.length()) filters.add(a.getString(i))
                    }
                    runCatching {
                        val a = JSONArray(prefs.getString("presets", "[]"))
                        for (i in 0 until a.length()) {
                            val o = a.getJSONObject(i)
                            presets.add(Preset(o.getString("name"), o.getString("topic"), o.getString("payload"), o.getInt("qos"), o.getBoolean("retain")))
                        }
                    }
                }
                fun saveFilters() { prefs.edit().putString("filters", JSONArray(filters.toList()).toString()).apply() }
                fun savePresets() {
                    val a = JSONArray()
                    presets.forEach { p -> a.put(JSONObject().put("name", p.name).put("topic", p.topic).put("payload", p.payload).put("qos", p.qos).put("retain", p.retain)) }
                    prefs.edit().putString("presets", a.toString()).apply()
                }
                fun copy(text: String) {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("MQTT", text))
                    info = "Copiato negli appunti"
                }
                fun publish() {
                    val c = client
                    if (c?.isConnected != true) { info = "Non connesso"; return }
                    if (topic.isBlank() || topic.contains('#') || topic.contains('+')) { info = "Topic publish non valido"; return }
                    runCatching {
                        val message = MqttMessage(payload.toByteArray(Charsets.UTF_8))
                        message.qos = qos
                        message.isRetained = retain
                        c.publish(topic, message)
                        info = "Publish richiesto su $topic"
                    }.onFailure { info = "Errore: ${it.message}" }
                }
                if (confirm) AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text("Conferma publish") },
                    text = { Text("Inviare a $topic?\nPayload: $payload\nQoS: $qos · Retain: $retain") },
                    confirmButton = { TextButton(onClick = { confirm = false; publish() }) { Text("INVIA") } },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annulla") } }
                )
                Column(Modifier.fillMaxSize().padding(12.dp)) {
                    Text("MQTT Manager", style = MaterialTheme.typography.headlineMedium)
                    Text(status, color = if (status == "Connesso") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    ScrollableTabRow(selectedTabIndex = page, edgePadding = 0.dp) {
                        listOf("Albero", "Monitor", "Publish", "Filtri", "Preset", "Broker").forEachIndexed { i, label ->
                            Tab(selected = page == i, onClick = { page = i }, text = { Text(label) })
                        }
                    }
                    if (info.isNotBlank()) Text(info, color = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.height(8.dp))
                    when (page) {
                        0 -> {
                            Field("Cerca topic", search) { search = it }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { latest.clear(); expanded.clear() }) { Text("Svuota albero") }
                                Spacer(Modifier.width(8.dp)); Text("${latest.size} topic")
                            }
                            val paths = remember(latest.keys.toList(), search) {
                                val nodes = sortedSetOf<String>()
                                latest.keys.filter { search.isBlank() || it.contains(search, true) }.forEach { t ->
                                    var p = ""
                                    t.split('/').forEach { segment ->
                                        p = if (p.isEmpty()) segment else "$p/$segment"
                                        nodes.add(p)
                                    }
                                }
                                nodes.toList()
                            }
                            LazyColumn {
                                items(paths) { path ->
                                    val depth = path.count { it == '/' }
                                    val parent = path.substringBeforeLast('/', "")
                                    val visible = search.isNotBlank() || parent.isEmpty() ||
                                        generateSequence(parent) { it.substringBeforeLast('/', "").ifEmpty { null } }
                                            .all { expanded[it] == true }
                                    if (visible) {
                                        val hasChildren = paths.any { it.startsWith("$path/") }
                                        val item = latest[path]
                                        Column(Modifier.fillMaxWidth().padding(start = (depth * 12).coerceAtMost(120).dp)) {
                                            Row(Modifier.fillMaxWidth().clickable {
                                                if (hasChildren) expanded[path] = expanded[path] != true
                                                else { topic = path; payload = item?.payload ?: ""; page = 2 }
                                            }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(if (hasChildren) (if (expanded[path] == true) "▼ " else "▶ ") else "• ")
                                                Text(path.substringAfterLast('/'), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                TextButton(onClick = { copy(path) }) { Text("Copia") }
                                                TextButton(onClick = { topic = path; payload = item?.payload ?: ""; page = 2 }) { Text("Pub") }
                                            }
                                            if (item != null) Text("${item.payload.take(180)}  Q${item.qos} R:${item.retained}", style = MaterialTheme.typography.bodySmall)
                                            HorizontalDivider()
                                        }
                                    }
                                }
                            }
                        }
                        1 -> {
                            Field("Filtra topic o payload", search) { search = it }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { messages.clear() }) { Text("Pulisci monitor") }
                                Spacer(Modifier.width(8.dp)); Text("${messages.size} messaggi")
                            }
                            LazyColumn {
                                items(messages.filter { search.isBlank() || it.topic.contains(search, true) || it.payload.contains(search, true) }) { m ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                        Text("${m.time} · ${m.topic}", style = MaterialTheme.typography.titleSmall)
                                        Text("${m.payload.take(500)}\nQoS ${m.qos} · Retain ${m.retained}")
                                        Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
                                            TextButton(onClick = { copy(m.topic) }) { Text("Copia topic") }
                                            TextButton(onClick = { copy(m.payload) }) { Text("Copia payload") }
                                            TextButton(onClick = { topic = m.topic; payload = m.payload; page = 2 }) { Text("Publish") }
                                            TextButton(onClick = { newFilter = m.topic; page = 3 }) { Text("Filtro") }
                                        }
                                        HorizontalDivider()
                                    }
                                }
                            }
                        }
                        2 -> Column(Modifier.verticalScroll(rememberScrollState())) {
                            Field("Topic", topic) { topic = it }
                            Row { TextButton(onClick = { copy(topic) }) { Text("Copia topic") }; TextButton(onClick = { newFilter = topic; page = 3 }) { Text("Crea filtro") } }
                            Field("Payload", payload, minLines = 4) { payload = it }
                            Row { TextButton(onClick = { copy(payload) }) { Text("Copia payload") }; TextButton(onClick = { payload = "" }) { Text("Svuota") } }
                            Text("QoS")
                            Row { (0..2).forEach { n -> FilterChip(selected = qos == n, onClick = { qos = n }, label = { Text("$n") }); Spacer(Modifier.width(8.dp)) } }
                            Row(verticalAlignment = Alignment.CenterVertically) { Text("Retain"); Spacer(Modifier.width(8.dp)); Switch(checked = retain, onCheckedChange = { retain = it }) }
                            Button(onClick = { confirm = true }, enabled = client?.isConnected == true && topic.isNotBlank()) { Text("PUBBLICA (con conferma)") }
                            Field("Nome preset", presetName) { presetName = it }
                            Button(onClick = {
                                if (presetName.isNotBlank() && topic.isNotBlank()) {
                                    presets.add(Preset(presetName, topic, payload, qos, retain)); savePresets(); info = "Preset salvato"
                                } else info = "Inserisci nome e topic"
                            }) { Text("Salva publish predefinito") }
                        }
                        3 -> Column {
                            Field("Filtro subscribe (# e +)", newFilter) { newFilter = it }
                            Button(onClick = {
                                val f = newFilter.trim()
                                if (f.isNotEmpty() && !filters.contains(f)) { filters.add(f); saveFilters() }
                            }) { Text("Salva filtro") }
                            LazyColumn {
                                items(filters.toList()) { f ->
                                    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                                        Text(f); TextButton(onClick = { copy(f) }) { Text("Copia") }
                                        TextButton(onClick = {
                                            val c = client
                                            if (c?.isConnected == true) runCatching {
                                                if (active.contains(f)) { c.unsubscribe(f); active.remove(f) }
                                                else { c.subscribe(f, 0); active.add(f) }
                                            }.onFailure { info = "Errore: ${it.message}" }
                                            else info = "Connetti prima il broker"
                                        }) { Text(if (active.contains(f)) "OFF" else "ON") }
                                        TextButton(onClick = {
                                            filters.remove(f); saveFilters()
                                            if (active.contains(f)) { runCatching { client?.unsubscribe(f) }; active.remove(f) }
                                        }) { Text("Elimina") }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                        4 -> LazyColumn {
                            items(presets.toList()) { p ->
                                Column(Modifier.fillMaxWidth().padding(8.dp)) {
                                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                                    Text(p.topic)
                                    Text("${p.payload.take(120)} · QoS ${p.qos} · Retain ${p.retain}")
                                    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
                                        TextButton(onClick = { topic = p.topic; payload = p.payload; qos = p.qos; retain = p.retain; presetName = p.name; page = 2 }) { Text("Carica") }
                                        TextButton(onClick = { topic = p.topic; payload = p.payload; qos = p.qos; retain = p.retain; confirm = true }) { Text("Invia") }
                                        TextButton(onClick = { copy(p.topic) }) { Text("Copia") }
                                        TextButton(onClick = { presets.remove(p); savePresets() }) { Text("Elimina") }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                        5 -> Column(Modifier.verticalScroll(rememberScrollState())) {
                            Field("Host o IP", host) { host = it }
                            Field("Porta", port) { port = it }
                            Field("Username", user) { user = it }
                            OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password (non salvata)") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                            Text("Client ID univoco generato a ogni connessione")
                            Row {
                                Button(onClick = {
                                    val p = port.toIntOrNull()
                                    if (host.isBlank() || p == null || p !in 1..65535) info = "Host o porta non validi"
                                    else {
                                        prefs.edit().putString("host", host).putString("port", port).putString("user", user).apply()
                                        runCatching { client?.disconnectForcibly() }
                                        status = "Connessione..."
                                        try {
                                            val c = MqttAsyncClient("tcp://$host:$p", "android-${UUID.randomUUID()}", MemoryPersistence())
                                            client = c
                                            c.setCallback(object : MqttCallback {
                                                override fun connectionLost(cause: Throwable?) {
                                                    runOnUiThread { status = "Disconnesso: ${cause?.message ?: "connessione persa"}"; active.clear() }
                                                }
                                                override fun messageArrived(t: String, m: MqttMessage) {
                                                    val e = Entry(t, String(m.payload, Charsets.UTF_8), m.qos, m.isRetained, SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()))
                                                    runOnUiThread { latest[t] = e; messages.add(0, e); if (messages.size > 500) messages.removeAt(messages.lastIndex) }
                                                }
                                                override fun deliveryComplete(token: IMqttDeliveryToken?) {}
                                            })
                                            val options = MqttConnectOptions().apply {
                                                isAutomaticReconnect = true
                                                isCleanSession = true
                                                connectionTimeout = 10
                                                keepAliveInterval = 30
                                                if (user.isNotBlank()) userName = user
                                                if (password.isNotBlank()) this.password = password.toCharArray()
                                            }
                                            c.connect(options, null, object : IMqttActionListener {
                                                override fun onSuccess(token: IMqttToken?) {
                                                    runOnUiThread { status = "Connesso"; info = "Broker collegato" }
                                                    filters.toList().forEach { f -> runCatching { c.subscribe(f, 0); runOnUiThread { if (!active.contains(f)) active.add(f) } } }
                                                }
                                                override fun onFailure(token: IMqttToken?, exception: Throwable?) {
                                                    runOnUiThread { status = "Disconnesso"; info = "Connessione fallita: ${exception?.message}" }
                                                }
                                            })
                                        } catch (e: Exception) { status = "Disconnesso"; info = e.message ?: "Errore" }
                                    }
                                }) { Text("Connetti") }
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = { runCatching { client?.disconnectForcibly() }; client = null; active.clear(); status = "Disconnesso" }) { Text("Disconnetti") }
                            }
                            Text("MQTT TCP 1883 senza TLS: usare solo su rete fidata o VPN. La password non viene salvata.")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, minLines: Int = 1, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), minLines = minLines)
}

}

@Composable private fun Field(label:String,value:String,minLines:Int=1,onChange:(String)->Unit) {
    OutlinedTextField(value=value,onValueChange=onChange,label={Text(label)},modifier=Modifier.fillMaxWidth().padding(vertical=3.dp),minLines=minLines)
}
