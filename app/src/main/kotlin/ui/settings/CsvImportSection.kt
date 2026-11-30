package br.com.ryuukossei.gymprogress.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.com.ryuukossei.gymprogress.data.repository.*
import br.com.ryuukossei.gymprogress.ui.common.SectionTitle
import kotlinx.coroutines.*

@Composable
fun CsvImportSection(repository: GymRepository) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf(emptyList<CsvEntry>()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { action() } catch (e: CancellationException) { throw e }
            catch (e: IllegalArgumentException) { message = e.message ?: "Confira a planilha." }
            catch (_: Exception) { message = "Não foi possível concluir a operação." }
            finally { busy = false }
        }
    }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform {
            preview = withContext(Dispatchers.IO) {
                resolver.openInputStream(uri)!!.bufferedReader(Charsets.UTF_8).use { reader ->
                    val text = StringBuilder()
                    val buffer = CharArray(8192)
                    while (true) {
                        val n = reader.read(buffer)
                        if (n < 0) break
                        require(text.length + n <= 512_000) { "Planilha muito grande." }
                        text.append(buffer, 0, n)
                    }
                    WorkoutCsv.parse(text.toString())
                }
            }
            message = ""
        }
    }
    val download = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) perform {
            withContext(Dispatchers.IO) { resolver.openOutputStream(uri, "wt")!!.use { it.write(WorkoutCsv.template.toByteArray()) } }
            message = "Modelo salvo."
        }
    }
    SectionTitle("Importar planilha")
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Treinos e exercícios", style = MaterialTheme.typography.titleMedium)
            Text("Use um CSV UTF-8 separado por ponto e vírgula. Para exercícios novos, informe o nome do músculo usado no app.")
            TextButton(enabled = !busy, onClick = { download.launch("gymprogress-modelo.csv") }) { Text("Salvar modelo CSV") }
            Button(enabled = !busy, onClick = { choose.launch(arrayOf("*/*")) }) { Text("Selecionar CSV") }
            if (message.isNotBlank()) Text(message)
        }
    }
    if (preview.isNotEmpty()) AlertDialog(onDismissRequest = { if (!busy) preview = emptyList() },
        title = { Text("Conferir ${preview.size} linhas") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Nomes existentes serão reutilizados. Se houver conflito, nenhuma linha será gravada.")
            preview.forEach { Text(listOf(it.workout, it.exercise).filter { s -> s.isNotBlank() }.joinToString(" · ") +
                if (it.workout.isEmpty()) " · cadastro" else " · ${it.sets} × ${it.reps} · ${it.kg} kg · ${it.rest} s") }
        } },
        confirmButton = { TextButton(enabled = !busy, onClick = { val rows = preview; perform {
            try { repository.importCsv(rows); message = "Importação concluída." } finally { preview = emptyList() }
        } }) { Text("Importar") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { preview = emptyList() }) { Text("Cancelar") } })
}
