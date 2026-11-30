package br.com.ryuukossei.gymprogress.data.repository

data class CsvEntry(val line: Int, val workout: String, val category: String, val exercise: String,
    val muscle: String, val sets: Int, val reps: Int, val kg: Double, val rest: Int)

object WorkoutCsv {
    const val header = "treino;categoria;exercicio;series;repeticoes;carga_kg;descanso_s"
    const val template = "\uFEFF" + header + ";musculo\r\nLower A;Hipertrofia;Afundo;3;10;16;90;Quadríceps\r\n;;Prancha;;;;;Abdominais\r\n"
    private val field = Regex("""(?:"(?:[^"]|"")*"|[^";]*);""")
    fun parse(text: String): List<CsvEntry> {
        val lines = text.removePrefix("\uFEFF").lineSequence().toList()
        val head = lines.first().trim()
        require(head == header || head == header + ";musculo") { "Use o cabeçalho do modelo CSV." }
        val entries = lines.drop(1).mapIndexedNotNull { index, line ->
            if (line.isBlank()) return@mapIndexedNotNull null
            val error = "Linha " + (index + 2) + ": confira nomes, campos e limites numéricos."
            require(line.length <= 2000) { error }
            val tokens = field.findAll(line + ";").toList()
            require(tokens.joinToString("") { it.value } == line + ";") { error }
            val f = tokens.map { it.value.dropLast(1).removeSurrounding("\"").replace("\"\"", "\"").trim().replace(Regex("\\s+"), " ") }
            require(f.size == head.count { it == ';' } + 1 && f[2].length in 3..100) { error }
            val planned = f[0].isNotEmpty()
            if (planned) require(f[0].length in 3..100 && f[1].length in 1..100) { error }
            else require(listOf(1,3,4,5,6).all { f[it].isEmpty() }) { error }
            fun integer(i: Int, range: IntRange) = if (planned) requireNotNull(f[i].toIntOrNull()?.takeIf { it in range }) { error } else 0
            val weight = if (planned) requireNotNull(f[5].replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..1000.0 }) { error } else 0.0
            CsvEntry(index+2, f[0], f[1], f[2], f.getOrElse(7){""}, integer(3,1..20), integer(4,0..100), weight, integer(6,0..3600))
        }
        require(entries.size in 1..1000) { "Use de 1 a 1000 linhas de exercícios." }
        require(entries.distinctBy { it.workout.lowercase() to it.exercise.lowercase() }.size == entries.size) { "Exercício repetido no mesmo cadastro." }
        return entries
    }
}
