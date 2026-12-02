package lab.proof

import lab.fixed.Indexer as FixedIndexer
import lab.given.Indexer as GivenIndexer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.concurrent.thread

class ThroughputTest {
    private val parts = makeInput()
    private val whole = listOf(parts.flatten())

    private fun measure(chunks: List<List<Pair<String, Int>>>, record: (String, Int) -> Unit): Long {
        val start = System.nanoTime()
        chunks.map { c -> thread { c.forEach { (p, l) -> record(p, l) } } }.forEach { it.join() }
        return (System.nanoTime() - start) / 1_000_000
    }

    @Test
    fun throughput() {
        val files = whole[0]
        val checked = FixedIndexer()
        measure(parts, checked::record)
        val stats = checked.snapshot()
        assertEquals(files.sumOf { it.second.toLong() }, stats.totalLines)
        assertEquals(files.groupingBy { it.first.substringAfterLast('.') }.eachCount(), stats.filesByExtension)

        val g8 = "given/, $THREADS потоков"
        val f8 = "fixed/, $THREADS потоков"
        val f1 = "fixed/, 1 поток"
        val variants = listOf<Pair<String, () -> Long>>(
            g8 to { measure(parts, GivenIndexer()::record) },
            f8 to { measure(parts, FixedIndexer()::record) },
            f1 to { measure(whole, FixedIndexer()::record) },
        )
        repeat(3) { variants.forEach { it.second() } }
        val results = variants.associate { it.first to mutableListOf<Long>() }
        repeat(5) { variants.forEach { (name, run) -> results[name]!!.add(run()) } }

        println("Условия: ${Runtime.getRuntime().availableProcessors()} процессоров, " +
                "${System.getProperty("os.name")}, JDK ${System.getProperty("java.version")}")
        println("Вход: $FILES элементов, SEED=$SEED; генерация вне замера.")
        println("Прогрев: 3 запуска; далее 5 измерений, мс:")
        val median = results.mapValues { it.value.sorted()[2] }
        results.forEach { (name, v) -> println("$name: ${v.joinToString(" ")}; медиана ${median[name]}") }

        val tg = median.getValue(g8)
        val tf = median.getValue(f8)
        val t1 = median.getValue(f1)
        println("\nИзменение времени: ($tf − $tg) / $tg × 100% ≈ ${"%.1f".format((tf - tg) * 100.0 / tg)}%")
        println("Масштабирование fixed/: t_1 / t_$THREADS = ${"%.2f".format(t1.toDouble() / tf)}")
    }
}