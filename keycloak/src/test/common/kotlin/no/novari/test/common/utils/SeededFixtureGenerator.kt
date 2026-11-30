package no.novari.test.common.utils

import java.util.UUID
import kotlin.random.Random

class SeededFixtureGenerator(
    val seed: Long,
    scope: String,
) {
    val random: Random = Random(seed xor scope.hashCode().toLong())

    fun uuid(): UUID = UUID(random.nextLong(), random.nextLong())
}
