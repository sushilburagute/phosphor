package dev.sush.phosphor.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import dev.sush.phosphor.platform.*
import kotlinx.coroutines.*

@Composable
internal fun WeatherControl(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val links = LocalUriHandler.current
    var city by remember { mutableStateOf(Weather.city(context)) }
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<City>()) }
    var status by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    ToggleRow("Local weather", city ?: "Choose a city for rain, cloud and sunlight.", enabled && city != null,
        { if (it && city == null) open = true else onChange(it) })
    if (city != null) TextButton({ open = true }) { Text("Change or forget city") }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text("Weather location") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Search sends your city to Open-Meteo. Weather looks use its coordinates up to once an hour while visible. Your choice applies to all weather looks on this phone.")
                TextButton({ links.openUri("https://open-meteo.com/") }) { Text("Weather data by Open-Meteo") }
                OutlinedTextField(query, { query = it.take(80) }, label = { Text("City") }, singleLine = true)
                TextButton({
                    scope.launch {
                        searching = true
                        results = emptyList()
                        status = "Searching..."
                        try {
                            results = withContext(Dispatchers.IO) { Weather.search(query) }
                            status = if (results.isEmpty()) "No cities found." else "Choose a city"
                        } catch (_: Exception) { status = "Search unavailable. Try again later." }
                        finally { searching = false }
                    }
                }, enabled = !searching && query.trim().length >= 2) { Text("Search") }
                Text(status)
                results.forEach { item ->
                    TextButton({
                        Weather.select(context, item)
                        city = item.name
                        onChange(true)
                        open = false
                    }) { Text(item.name) }
                }
                if (city != null) TextButton({
                    Weather.select(context, null)
                    city = null
                    onChange(false)
                    open = false
                }) { Text("Forget city for all looks") }
            }
        }, confirmButton = { TextButton({ open = false }) { Text("Cancel") } })
}
