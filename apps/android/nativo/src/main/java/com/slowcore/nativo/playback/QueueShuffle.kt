package com.slowcore.nativo.playback

/**
 * N5.1a: o aleatório, com as regras do app antigo (`playlistQueue.ts`): a música que toca vai para o começo, as
 * outras são embaralhadas sem repetir, e desligar devolve a ordem de antes sem mudar a música. A fila de verdade
 * é reordenada (a pessoa vê a ordem em que vai tocar), em vez do modo aleatório do Media3, que esconde a ordem.
 */
object QueueShuffle {
    /** A fila (os ids na ordem em que tocam) e onde está a música atual. */
    data class Arranged(val ids: List<String>, val index: Int)

    /** [random] devolve de 0 (com) a 1 (sem), como o `Math.random`. */
    fun shuffle(ids: List<String>, index: Int, random: () -> Double): Arranged {
        if (ids.isEmpty()) return Arranged(ids, 0)
        val current = index.coerceIn(0, ids.lastIndex)
        val rest = ids.filterIndexed { i, _ -> i != current }.toMutableList()
        for (i in rest.lastIndex downTo 1) {
            val j = (random().coerceIn(0.0, 0.999999999) * (i + 1)).toInt()
            rest[i] = rest[j].also { rest[j] = rest[i] }
        }
        return Arranged(listOf(ids[current]) + rest, 0)
    }

    /** Volta para a ordem [original]; músicas que não estavam nela ficam no fim. */
    fun restore(ids: List<String>, index: Int, original: List<String>): Arranged {
        val order = sync(original, ids) ?: return Arranged(ids, index)
        return Arranged(order, order.indexOf(ids[index.coerceIn(0, ids.lastIndex)]))
    }

    /**
     * A fila mudou com o aleatório ligado: tira da ordem guardada o que saiu e põe no fim o que entrou.
     * Null = aleatório desligado (já estava, ou a fila foi trocada por outra).
     */
    fun sync(original: List<String>?, ids: List<String>): List<String>? {
        if (original == null) return null
        val present = ids.toSet()
        val kept = original.filter { it in present }
        if (kept.isEmpty()) return null
        val known = kept.toSet()
        return kept + ids.filter { it !in known }
    }
}
