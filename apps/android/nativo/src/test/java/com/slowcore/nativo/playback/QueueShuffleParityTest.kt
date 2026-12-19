package com.slowcore.nativo.playback

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** N5.1a: o aleatório contra o do app antigo, passo a passo (`queueShuffleReference.test.ts` gera os casos). */
class QueueShuffleParityTest {
    private val cases = JSONObject(File("../../../packages/audio-reference/reference/queue-shuffle.json").readText()).getJSONArray("cases")

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    @Test
    fun everyStepEqualsTheOldApp() {
        var checked = 0
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            var ids = case.getJSONArray("start").strings()
            var index = 0
            var original: List<String>? = null
            val steps = case.getJSONArray("steps")
            for (s in 0 until steps.length()) {
                val step = steps.getJSONObject(s)
                when (step.getString("op")) {
                    "shuffle" -> {
                        val random = step.getJSONArray("random")
                        var i = 0
                        val next = QueueShuffle.shuffle(ids, index) { random.getDouble(i++) }
                        original = original ?: ids
                        ids = next.ids
                        index = next.index
                    }
                    "restore" -> original?.let {
                        val next = QueueShuffle.restore(ids, index, it)
                        ids = next.ids
                        index = next.index
                        original = null
                    }
                    // o resto quem faz é o Media3: aqui só o efeito na fila
                    "append" -> ids = ids + step.getJSONArray("ids").strings()
                    "replace" -> { ids = step.getJSONArray("ids").strings(); index = 0 }
                    "select" -> index = step.getInt("at")
                    "move" -> {
                        val from = step.getInt("at")
                        val to = from + step.getInt("direction")
                        if (to in ids.indices) {
                            val current = ids[index]
                            ids = ids.toMutableList().apply { add(to, removeAt(from)) }
                            index = ids.indexOf(current)
                        }
                    }
                    "remove" -> {
                        val at = step.getInt("at")
                        ids = ids.filterIndexed { i, _ -> i != at }
                        index = if (at < index) index - 1 else index.coerceAtMost((ids.size - 1).coerceAtLeast(0))
                    }
                }
                original = QueueShuffle.sync(original, ids)
                val where = "caso $c, passo $s (${step.getString("op")})"
                assertEquals(where, step.getJSONArray("items").strings(), ids)
                if (ids.isNotEmpty()) assertEquals(where, step.getInt("index"), index)
                assertEquals(where, step.getBoolean("shuffled"), original != null)
                checked++
            }
        }
        assertTrue(checked >= 900)
    }
}
