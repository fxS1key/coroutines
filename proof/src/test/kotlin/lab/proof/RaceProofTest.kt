package lab.proof

import lab.given.Stats
import lab.fixed.Indexer as FixedIndexer
import lab.given.Indexer as GivenIndexer

import org.jetbrains.lincheck.Lincheck
import org.jetbrains.lincheck.LincheckAssertionError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.concurrent.thread

@Tag("race-proof")
class RaceProofTest {
    private var firstTrace: String? = null

    @Test
    fun checkTarget() {
        val target = requireNotNull(System.getProperty("kfd.target"))
        require(target in setOf("given", "fixed")) { "Unknown target: $target" }
        val failures = (1..10).count { defectReproduced(target) }
        println("RACE-PROOF: $failures/100 runs failed on $target/")
        println(firstTrace ?: "no trace")
        assertEquals(0, failures, "Counterexample found")
    }

    private fun defectReproduced(target: String): Boolean {
        try {
            Lincheck.runConcurrentTest {
                val record: (String, Int) -> Unit
                val snapshot: () -> Pair<Long, Map<String, Int>>

                when (target) {
                    "given" -> {
                        val idx = GivenIndexer()
                        record = idx::record
                        snapshot = { idx.snapshot().let { it.totalLines to it.filesByExtension} }
                    }
                    "fixed" -> {
                        val idx = FixedIndexer()
                        record = idx::record
                        snapshot = { idx.snapshot().let { it.totalLines to it.filesByExtension} }
                    }
                    else -> throw AssertionError("Unknown target: $target")
                }

                val t1 = thread { record("A.kt", 3) }
                val t2 = thread { record("B.kt", 5) }

                t1.join()
                t2.join()

                val result = snapshot()
                if ( ! (result.first == 8L && result.second == mapOf("kt" to 2))) {
                    error("totalLines excepted 8, actual ${result.first}" +
                            "filesByExtension[kt] excepted 2, actual ${result.second["kt"]}")
                }
            }
        }
        catch (e: LincheckAssertionError) {
            if (firstTrace == null) firstTrace = e.toString()
            return true
        }
        return false
    }
}
