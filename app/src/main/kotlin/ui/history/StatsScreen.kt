package br.com.ryuukossei.gymprogress.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.ryuukossei.gymprogress.data.local.StatRow
import br.com.ryuukossei.gymprogress.ui.common.appContainer
import java.text.Normalizer
import java.text.NumberFormat
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.*

private val periods = listOf(3,7,14,30,90).map { "Últimos $it dias" } +
    listOf("Última semana completa","Últimas 2 semanas","Últimas 3 semanas","Últimas 4 semanas","Últimos 12 meses")
private val units = listOf("Treinos","Volume","Tempo","Repetições")
private val axes = listOf("Pernas","Braços","Peito","Ombros","Costas","Core")
private val aliases = listOf(
    listOf("perna","quadriceps","glute","posterior de coxa","posteriores","isqui","panturr","adutor","abdutor","coxa","femoral"),
    listOf("braco","biceps","triceps","antebraco"), listOf("peito","peitor"),
    listOf("ombro","delto"), listOf("costas","dors","trapez","rombo","lombar"),
    listOf("core","abdom","obliqu"))
private fun axis(name: String): Int {
    val key = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    return aliases.indexOfFirst { words -> words.any { key.contains(it) } }
}
private val df = DateTimeFormatter.ofPattern("dd/MM")
private fun fmt(n: Number) = NumberFormat.getNumberInstance(Locale.forLanguageTag("pt-BR")).format(n)
private fun StatRow.date(zone: ZoneId) = Instant.ofEpochMilli(startedAt).atZone(zone).toLocalDate()

@Composable
private fun Pick(label: String, names: List<String>, index: Int, change: (Int)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(names.getOrNull(index) ?: label) }
        DropdownMenu(expanded = open, onDismissRequest = {open=false}) {
            names.forEachIndexed { i, name -> DropdownMenuItem(text={Text(name)}, onClick={change(i);open=false}) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(back: ()->Unit) {
    val repo = appContainer().repository
    var period by rememberSaveable { mutableIntStateOf(1) }
    var metric by rememberSaveable { mutableIntStateOf(0) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val end = if (period in 5..8) today.minusDays(today.dayOfWeek.value.toLong()) else today
    val start = when(period) {
        in 0..4 -> end.minusDays(listOf(3L,7L,14L,30L,90L)[period]-1)
        in 5..8 -> end.minusWeeks((period-4).toLong()).plusDays(1)
        else -> end.plusDays(1).minusMonths(12)
    }
    val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
    val until = end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val rows by key(from,until) { remember(repo,from,until) { repo.observe { repo.dao.statistics(from,until) } }.collectAsStateWithLifecycle(emptyList()) }
    val muscles by remember(repo) { repo.observe { repo.dao.observeExerciseMuscles() } }.collectAsStateWithLifecycle(emptyList())
    val sessions = remember(rows) { rows.groupBy { it.sessionId } }
    fun amount(list: List<StatRow>, unit: Int): Double = when(unit) {
        0 -> list.distinctBy { it.sessionId }.size.toDouble()
        1 -> list.sumOf { (it.weight ?: 0.0)*(it.reps ?: 0) }
        2 -> list.distinctBy { it.sessionId }.sumOf { (it.finishedAt-it.startedAt).coerceAtLeast(0) } / 60000.0
        else -> list.sumOf { (it.reps ?: 0).toLong() }.toDouble()
    }
    fun value(n: Double) = fmt(if(metric==2) n.roundToLong() else n) + listOf(" treinos"," kg"," min"," reps")[metric]
    val days = ChronoUnit.DAYS.between(start,end)+1
    fun bucket(d: LocalDate) = when {
        period==9 -> d.withDayOfMonth(1)
        days>14 -> start.plusDays(ChronoUnit.DAYS.between(start,d)/7*7)
        else -> d
    }
    val buckets = remember(start,end,rows,metric) {
        val groups = rows.groupBy { bucket(it.date(zone)) }
        (0L until days).map { bucket(start.plusDays(it)) }.distinct().map { it to amount(groups[it].orEmpty(),metric) }
    }
    var selected by remember(period) { mutableIntStateOf(buckets.lastIndex) }
    val selectedBar = buckets[selected.coerceIn(buckets.indices)]
    val theme = MaterialTheme.colorScheme
    val sets = remember(rows) { rows.filter { it.exerciseId != null } }
    val tags = remember(muscles) { muscles.groupBy { it.exercisePublicId }.mapValues { (_,v)->v.map { axis(it.muscleName) }.filter { it>=0 }.distinct() } }
    val groups = remember(sets,tags) { axes.indices.map { axis -> sets.filter { axis in tags[it.exerciseId].orEmpty() } } }
    Scaffold(topBar={ TopAppBar(title={Text("Estatísticas")}, navigationIcon={ TextButton(onClick=back){Text("Voltar")} }) },contentWindowInsets=WindowInsets(0)) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Pick("Período",periods,period){period=it}
            Text("${start.format(df)}/${start.year} — ${end.format(df)}/${end.year}")
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("Atividade no período",style=MaterialTheme.typography.titleMedium)
                Pick("Medida",units,metric){metric=it}
                Text(value(amount(rows,metric)),style=MaterialTheme.typography.headlineMedium)
                val max=buckets.maxOf { it.second }.coerceAtLeast(1.0)
                Row(Modifier.fillMaxWidth().height(100.dp),verticalAlignment=Alignment.Bottom) {
                    buckets.forEachIndexed { i,(d,n) -> Box(Modifier.weight(1f).fillMaxHeight()
                        .clickable { selected=i }.semantics { contentDescription="${d.format(df)}: ${value(n)}" }
                        .padding(horizontal=2.dp),contentAlignment=Alignment.BottomCenter) {
                        Spacer(Modifier.fillMaxWidth().height((2+94*n/max).dp)
                            .background(theme.primary.copy(alpha=if(i==selected) 1f else .55f)))
                    } }
                }
                val first= maxOf(start,selectedBar.first)
                val last=minOf(end, when {period==9 -> first.withDayOfMonth(1).plusMonths(1).minusDays(1);days>14 -> first.plusDays(6);else -> first})
                Text(first.format(df)+(if(first!=last) " – "+last.format(df) else "")+" · "+value(selectedBar.second))
                var more by rememberSaveable { mutableStateOf(false) }
                TextButton(onClick={more=!more}){Text(if(more)"Ocultar resumo" else "Resumo completo")}
                if(more) Text("${sessions.size} treinos · ${sets.size} séries · ${fmt(amount(rows,3))} repetições\n${fmt(amount(rows,1))} kg de volume · ${amount(rows,2).roundToLong()} min · média de ${(amount(rows,2)/sessions.size.coerceAtLeast(1)).roundToLong()} min/treino")
            } }
            Text("Distribuição muscular",style=MaterialTheme.typography.titleLarge)
            Radar(groups.map { it.size })
            var detail by rememberSaveable { mutableStateOf(false) }
            TextButton(onClick={detail=!detail}){Text(if(detail)"Ocultar grupos" else "Detalhar por grupo")}
            if(detail) {
                Text("Cada série conta uma vez em cada grupo muscular associado.")
                groups.forEachIndexed { i,list -> Text(axes[i]+" · "+list.size+" séries"+(list.lastOrNull()?.let { " · "+it.date(zone).format(df)+"\n"+list.mapNotNull { row->row.exerciseName }.distinct().joinToString() } ?: "")) }
                val unknown=sets.count { tags[it.exerciseId].isNullOrEmpty() }
                if(unknown>0) Text("$unknown séries sem grupo identificado.")
            }
            Text("Evolução de carga",style=MaterialTheme.typography.titleLarge)
            val exercises=remember(sets){sets.distinctBy { it.exerciseId }.sortedBy { it.exerciseName }}
            var chosen by rememberSaveable { mutableStateOf<String?>(null) }
            val i=exercises.indexOfFirst { it.exerciseId==chosen }.coerceAtLeast(0)
            if(exercises.isEmpty()) Text("Nenhuma série registrada neste período.")
            else {
                Pick("Exercício",exercises.map { it.exerciseName.orEmpty() },i){chosen=exercises[it].exerciseId}
                val history=sets.filter { it.exerciseId==exercises[i].exerciseId }.groupBy { it.sessionId }.values.toList()
                val peaks=history.map { session->session.maxOf { it.weight ?: 0.0 } }
                Text(fmt(peaks.last())+" kg na última sessão",style=MaterialTheme.typography.titleMedium)
                if(peaks.size>1) {
                    val diff=peaks.last()-peaks.first()
                    Text(if(diff==0.0)"Mesma carga máxima na primeira e na última sessão" else "Variação: "+fmt(diff)+" kg")
                    Canvas(Modifier.fillMaxWidth().height(75.dp).padding(5.dp)) {
                        val low=peaks.min(); val span=(peaks.max()-low)
                        val points=peaks.mapIndexed { index,n->Offset(size.width*index/peaks.lastIndex, if(span==0.0)size.height/2 else (size.height*(1-(n-low)/span)).toFloat()) }
                        points.zipWithNext().forEach { (a,b)->drawLine(theme.primary,a,b,3.dp.toPx()) }
                        points.forEach { drawCircle(theme.primary,3.dp.toPx(),it) }
                    }
                    Text(history.first().first().date(zone).format(df)+" — "+history.last().first().date(zone).format(df))
                }
                var compare by rememberSaveable { mutableStateOf(false) }
                TextButton(onClick={compare=!compare}){Text(if(compare)"Ocultar sessões" else "Comparar últimas sessões")}
                if(compare) {
                    val last = history.takeLast(3)
                    Row(Modifier.fillMaxWidth()) {
                        Text("Série",Modifier.width(48.dp))
                        last.forEach { session -> Text(session.first().date(zone).format(df),Modifier.weight(1f)) }
                    }
                    val numbers = last.flatten().mapNotNull { it.setNumber }.distinct().sorted()
                    numbers.forEach { number ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(number.toString(),Modifier.width(48.dp))
                            last.forEach { session ->
                                val values = session.filter { it.setNumber == number }
                                Text(values.joinToString("\n") { "${fmt(it.weight ?: 0)} kg × ${it.reps}" }.ifEmpty { "—" },
                                    Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Radar(counts: List<Int>) {
    val theme=MaterialTheme.colorScheme
    val step=ceil(counts.max()/4.0).toInt().coerceAtLeast(1)
    val desc=axes.zip(counts).joinToString { (g,n)->"$g: $n séries" }
    Canvas(Modifier.fillMaxWidth().height(240.dp).semantics { contentDescription=desc }) {
        val radius=min(size.width*.28f,size.height*.32f)
        fun at(i:Int,r:Float):Offset {
            val a=PI*i/3-PI/2
            return center+Offset((cos(a)*r).toFloat(),(sin(a)*r).toFloat())
        }
        fun polygon(rad:(Int)->Float)=Path().apply { axes.indices.forEach { i->val p=at(i,rad(i));if(i==0)moveTo(p.x,p.y) else lineTo(p.x,p.y) };close() }
        for(ring in 1..4)drawPath(polygon { radius*ring/4 },theme.outlineVariant,style=Stroke(1.dp.toPx()))
        val area=polygon { radius*counts[it]/(step*4) }
        axes.indices.forEach { drawLine(theme.outlineVariant,center,at(it,radius)) }
        drawPath(area,theme.primary.copy(alpha=.25f));drawPath(area,theme.primary,style=Stroke(2.dp.toPx()))
        val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color=theme.onSurface.toArgb();textAlign=android.graphics.Paint.Align.CENTER;textSize=13.sp.toPx()
        }
        axes.indices.forEach { i->
            val p=at(i,radius+20.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText(axes[i],p.x,p.y,paint)
            drawContext.canvas.nativeCanvas.drawText(counts[i].toString(),p.x,p.y+15.sp.toPx(),paint)
        }
    }
    Text("Séries · centro: 0 · borda: ${4*step}",style=MaterialTheme.typography.bodySmall)
}
