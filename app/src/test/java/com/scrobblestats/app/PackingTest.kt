package com.scrobblestats.app

import com.scrobblestats.app.ui.components.pack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random

class PackingTest {
    @Test fun circlesNeverOverlap() {
        repeat(20) { seed ->
            val rnd = Random(seed)
            val plays = List(30) { rnd.nextInt(1, 500) }.sortedDescending()
            val radii = plays.map { sqrt(it / plays.first().toFloat()) * 0.5f }
            val circles = pack(radii, 1.15f)
            assertEquals(radii.size, circles.size)
            for (i in circles.indices) for (j in i + 1 until circles.size) {
                val a = circles[i]; val b = circles[j]
                assertTrue("overlap $i/$j seed $seed", hypot(a.x - b.x, a.y - b.y) >= a.r + b.r - 1e-3f)
            }
        }
    }
}
