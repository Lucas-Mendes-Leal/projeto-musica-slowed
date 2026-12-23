package com.slowcore.nativo.ui.backdrop.performer

/**
 * N7.5: as posições do Intérprete, uma por linha. Cada pose são [SIZE] números: o tronco e os quatro membros. Um membro é
 * a parte de cima, a abertura dela, a parte de baixo e a abertura dela, em graus: 0 = para baixo, 90 = para a frente,
 * 180 = para cima. `yaw` 0 é de perfil para a direita e 90, de frente. O que a linha não diz vem da pose de base;
 * "guard" no começo parte da guarda de luta.
 */
internal object Poses {
    const val LEAN = 0
    const val SIDE = 1
    const val TWIST = 2
    const val HEAD = 3
    const val HEAD_ROLL = 4
    const val YAW = 5
    const val AIR = 6
    const val X = 7
    const val SCALE = 8
    const val LEFT_ARM = 9
    const val RIGHT_ARM = 13
    const val LEFT_LEG = 17
    const val RIGHT_LEG = 21
    const val SIZE = 25

    private val places = mapOf(
        "lean" to LEAN, "side" to SIDE, "twist" to TWIST, "hp" to HEAD, "hr" to HEAD_ROLL, "yaw" to YAW, "air" to AIR, "x" to X, "k" to SCALE,
        "la" to LEFT_ARM, "ra" to RIGHT_ARM, "ll" to LEFT_LEG, "rl" to RIGHT_LEG,
    )

    private const val BASE = "lean 4, yaw 24, k 1, la 10 10 24 8, ra -6 10 14 8, ll 9 5 -3 3, rl -10 5 -15 3"

    private const val TABLE = """
        guard: lean 13, yaw 32, hp 8, la 44 10 142 -6, ra 24 16 146 -14, ll 27 8 -9 4, rl -13 10 -36 6
        guard2: guard lean 18, hp 10, ll 40 8 -16 4, rl -14 10 -46 6
        jab: guard lean 21, twist -22, la 92 2 92 0, ll 44 6 4 3, rl -34 8 -48 5
        jabW: guard lean 9, twist 14, la 24 16 128 -6
        cross: guard lean 28, twist 38, ra 93 -6 91 -6, la 30 14 138 -4, ll 46 6 6 3, rl -44 7 -56 4
        crossW: guard lean 8, twist -22, ra -22 24 118 0
        hook: guard lean 22, twist 46, side -10, ra 84 34 92 -58, ll 40 8 2 4, rl -30 8 -52 4
        hookW: guard lean 12, twist -34, ra 10 62 70 30
        upper: guard lean -6, hp -24, twist 24, air 9, ra 138 2 170 0, la 24 20 96 0, ll 14 6 -8 3, rl -24 6 -44 4
        upperW: guard lean 36, twist -20, ra -8 14 66 0, ll 66 9 -34 5, rl 18 10 -66 6
        over: guard lean 44, hp 26, twist 34, ra 74 0 52 0, la -16 26 30 10, ll 58 8 -4 4, rl -42 8 -60 4
        overW: guard lean -14, hp -14, twist -20, ra 206 18 262 0, la 86 14 100 0
        front: guard lean -24, hp 16, rl 100 0 96 0, ll -6 4 -10 3, la 34 22 120 0, ra -36 26 14 10
        frontW: guard lean 6, rl 88 2 -20 0, ll 8 5 -10 3
        round: guard lean -34, side -8, hp 24, yaw 52, rl 108 18 104 14, ll -10 4 -6 3, la 62 26 112 0, ra -58 34 -30 24
        roundW: guard lean 4, yaw -14, rl 52 26 -46 14, ll 6 4 -8 3, ra 30 30 110 0
        axe: guard lean -14, rl 142 4 146 0, ll -8 4 -6 3, air 12, la 120 40 150 10, ra 100 44 130 10
        duck: guard lean 40, hp 30, ll 86 12 -46 7, rl 36 14 -84 8, la 60 12 140 -8, ra 40 14 142 -10
        slip: guard lean -16, side 24, hp 6, ll 22 8 -6 4
        slip2: guard lean 26, side -22, ll 48 10 -18 5
        block: guard lean 2, hp 16, la 78 2 166 -8, ra 70 4 164 -10
        bang: lean 52, hp 104, yaw 58, la 28 30 40 10, ra 14 30 30 10, ll 20 20 4 12, rl -14 22 -22 12
        bangU: lean -8, hp -30, yaw 58, la 18 40 60 20, ra 4 40 50 20, ll 20 20 4 12, rl -14 22 -22 12
        guitar: lean -14, hp -26, yaw 62, la 56 52 92 34, ra 8 34 74 -34, ll 20 20 4 12, rl -14 22 -22 12
        guitarD: lean 46, hp 98, yaw 62, la 62 50 96 30, ra 6 30 34 -20, ll 20 20 4 12, rl -14 22 -22 12
        mill: lean 16, hp 26, yaw 62, la 58 52 94 34, ra -4 20 20 -10, ll 20 20 4 12, rl -14 22 -22 12
        millW: lean -22, hp -24, yaw 62, la 60 52 98 34, ra 192 14 186 0, ll 20 20 4 12, rl -14 22 -22 12
        solo: lean -38, hp -52, yaw 48, la 72 48 112 30, ra 14 30 84 -30, ll 84 16 -78 6, rl 24 18 -92 4
        jump: lean 12, hp -10, yaw 56, air 44, la 168 34 176 20, ra 172 36 178 20, ll 62 16 -66 8, rl 8 18 -92 8
        crouch: lean 46, hp 30, yaw 56, la -34 30 -20 20, ra -40 30 -26 20, ll 82 16 -44 8, rl 46 18 -76 8
        land: lean 38, hp 18, yaw 56, la 40 58 20 40, ra -10 62 -14 40, ll 80 22 -28 10, rl 24 26 -70 12
        fist: lean -6, hp -22, yaw 58, ra 172 10 180 0, la 20 40 70 10, ll 20 20 4 12, rl -14 22 -22 12
        fistD: lean 14, hp 16, yaw 58, ra 120 20 172 0, la 20 40 60 10, ll 20 20 4 12, rl -14 22 -22 12
        ara: lean 30, hp -14, yaw 14, la 104 8 100 2, ra -58 34 -66 26, ll 2 2 -5 1, rl -82 6 -72 2
        sway: lean -4, side 16, hp -8, hr 14, yaw 66, la 128 46 150 34, ra -14 46 14 40, ll 6 16 0 8, rl 4 8 -26 4
        sway2: lean -2, side -16, hp 4, hr -14, yaw 112, la 8 48 20 42, ra 132 44 152 30, ll 4 8 -22 4, rl 6 16 0 8
        reach: lean -12, hp -34, yaw 34, air 3, la 166 8 174 2, ra 8 34 44 24, ll 6 3 2 1, rl -18 4 -34 2
        lunge: lean 8, hp -6, yaw 22, la 84 18 96 8, ra -76 26 -88 18, ll 70 6 4 2, rl -60 6 -66 3
        curl: lean 46, hp 58, yaw 44, la 58 26 108 -34, ra 50 26 100 -34, ll 62 8 -30 4, rl 30 8 -58 4
        arch: lean -36, hp -62, yaw 20, la 196 16 220 8, ra 158 28 182 16, ll 20 6 -10 3, rl -24 6 -46 3
        passe: lean -4, hp -6, yaw 40, air 4, la 84 44 96 -36, ra 84 44 96 -36, ll 0 1 -1 0, rl 66 34 -40 -18
        glide: lean -14, hp 4, yaw 12, la 34 20 64 8, ra -40 26 -24 18, ll 26 4 14 2, rl -22 5 -50 3
        glide2: lean -10, hp 8, yaw 12, la -20 22 6 14, ra 48 20 76 6, ll -16 5 -44 3, rl 24 4 12 2
        open: lean -10, hp -20, yaw 88, k 1.12, la 70 66 96 56, ra 70 66 96 56, ll 10 12 2 6, rl -8 13 -14 6
        vee: lean -16, hp -36, yaw 90, k 1.1, la 168 40 176 24, ra 168 40 176 24, ll 12 12 0 6, rl -10 13 -18 6
        heart: lean 6, hp 12, yaw 72, k 1.1, ra 36 14 128 -56, la 54 56 80 48, ll 14 10 2 5, rl -12 10 -22 5
        offer: lean 20, hp -8, yaw 34, k 1.14, la 98 14 104 4, ra -24 52 -6 44, ll 48 8 4 4, rl -42 9 -52 5
        low: lean 26, hp 34, yaw 84, k 1.12, la 6 62 16 50, ra 6 62 16 50, ll 34 14 -10 7, rl 10 15 -34 7
        mic: lean 16, hp 2, yaw 40, la 52 16 148 -22, ra 30 30 84 10, ll 32 10 -6 5, rl -14 12 -36 6
        rap1: lean 24, hp 8, yaw 40, la 52 16 148 -22, ra 90 8 88 0, ll 38 10 0 5, rl -22 12 -44 6
        rap2: lean 36, hp 26, yaw 40, la 52 16 148 -22, ra 52 14 24 0, ll 36 10 -10 5, rl -10 12 -40 6
        rap3: lean -6, hp -20, yaw 40, la 54 16 150 -22, ra 136 26 158 8, ll 22 10 -4 5, rl -18 12 -34 6
        rap4: lean 20, hp 10, yaw 52, twist 24, la 52 16 148 -22, ra 74 -24 86 -58, ll 34 12 -6 6, rl -10 14 -34 6
        rap5: lean 4, hp -6, yaw 52, twist -26, la 52 16 148 -22, ra 52 74 70 66, ll 28 14 -6 6, rl -16 14 -30 6
        still: lean 2, hp 6, yaw 36, la 4 8 12 4, ra -4 8 6 4, ll 5 4 0 2, rl -5 4 -8 2
        sky: lean -7, hp -36, yaw 30, la 2 14 8 10, ra -8 14 0 10, ll 6 4 0 2, rl -8 4 -12 2
        palm: lean 6, hp 20, yaw 28, ra 62 8 92 2, la -6 10 6 6, ll 8 4 0 2, rl -8 4 -14 2
        hug: lean 14, hp 34, yaw 40, la 40 6 118 -56, ra 36 6 112 -56, ll 8 4 -4 2, rl -4 4 -12 2
        touch: lean 44, hp 36, yaw 20, ra 48 6 24 0, la 20 14 60 -10, ll 92 8 -34 4, rl 12 8 -92 3
        sit: lean 12, hp 24, yaw 30, la 44 16 84 -20, ra 34 14 72 -18, ll 112 10 8 4, rl 104 14 -2 6
        back: guard lean 56, hp -6, yaw 16, rl -96 6 -94 4, ll 10 4 -14 3, la 60 20 110 0, ra -10 30 40 10
        backW: guard lean 18, rl 30 4 -70 4, ll 16 5 -16 3
        coil: guard lean 58, hp 54, la -46 24 -20 20, ra -52 24 -26 20, ll 88 10 -50 5, rl 52 12 -84 7
        flyK: guard lean -20, side -6, hp 18, yaw 20, air 58, rl 98 4 96 2, ll 74 10 -72 6, la 70 34 120 6, ra -70 34 -30 24
        leap: lean 6, hp -22, yaw 16, air 56, la 150 20 158 14, ra -72 34 -80 26, ll 88 6 84 2, rl -84 8 -88 4
        shred: lean -30, hp -46, yaw 50, air 54, la 72 48 108 30, ra 12 32 70 -30, ll 58 24 -82 12, rl 22 28 -104 14
        soar: lean -22, hp -44, yaw 80, air 26, k 1.06, la 120 66 140 54, ra 120 66 140 54, ll 8 6 -10 3, rl -16 8 -40 4
        slam: guard lean 62, hp 28, yaw 34, ra 44 6 6 0, la -70 44 -86 36, ll 92 16 -44 8, rl 20 16 -92 8
        roar: lean -22, hp -44, yaw 64, la 34 58 -4 64, ra 34 58 -4 64, ll 20 26 4 16, rl -16 26 -22 16
        elbow: guard lean -8, hp -6, twist -46, ra -96 14 -8 20, la 50 14 136 -6, ll 30 8 2 4, rl -30 10 -48 6
        elbowW: guard lean 20, twist 26, ra 62 4 120 -10
        fistB: guard lean -4, hp -4, twist -58, ra -98 16 -94 12, la 40 18 130 -6, ll 34 8 4 4, rl -36 10 -50 6
        fistBW: guard lean 20, twist 34, ra 70 -10 140 -40
        knee: guard lean -12, hp 4, air 16, rl 104 0 -24 0, ll -14 5 -52 4, la 30 20 70 0, ra -40 24 -10 10
        kneeW: guard lean 30, ll 60 8 -40 4, rl -10 10 -70 5
        sweep: guard lean 42, hp 10, yaw 40, ll 84 14 -70 8, rl 72 20 76 12, la 20 30 10 10, ra -40 40 -30 20
        sweepW: guard lean 36, ll 80 12 -64 7, rl -40 20 -60 10
        run1: lean 22, hp 4, yaw 14, la 60 10 130 0, ra -50 10 10 0, ll -34 4 -86 2, rl 52 4 6 2
        run2: lean 22, hp 4, yaw 14, la -50 10 10 0, ra 60 10 130 0, ll 52 4 6 2, rl -34 4 -86 2
        recoil: lean -26, hp -34, yaw 20, la 40 34 60 20, ra 60 34 80 20, ll 24 8 -2 4, rl -6 8 -30 4
        fly: lean -66, hp -40, yaw 14, la 90 40 110 30, ra 120 40 140 30, ll 62 12 34 8, rl 38 14 -6 8
        rest: lean 9, hp 26, yaw 34, la 14 12 34 4, ra 6 12 24 4, ll 12 7 -4 3, rl -9 8 -18 4
        hold: lean 54, hp 70, yaw 40, la 70 14 150 -44, ra 64 14 146 -44, ll 92 8 -50 4, rl 60 10 -80 5
        burst: lean -20, hp -44, yaw 66, air 30, k 1.06, la 150 58 160 48, ra 150 58 160 48, ll 34 42 20 34, rl -30 42 -50 30
        bow: lean 64, hp 70, yaw 62, la 30 64 40 50, ra 40 10 96 -44, ll 14 6 2 3, rl -20 6 -34 3
    """

    private val all: Map<String, DoubleArray> by lazy {
        val poses = HashMap<String, DoubleArray>()
        val base = DoubleArray(SIZE).also { read(BASE, it) }
        for (line in TABLE.lines().filter { it.isNotBlank() }) {
            val (name, text) = line.trim().split(": ", limit = 2)
            val guard = text.startsWith("guard ")
            poses[name] = (if (guard) poses.getValue("guard") else base).copyOf().also { read(text.removePrefix("guard "), it) }
        }
        poses
    }

    private fun read(text: String, into: DoubleArray) {
        for (item in text.split(", ")) {
            val words = item.split(" ")
            val at = places.getValue(words[0])
            for (i in 1 until words.size) into[at + i - 1] = words[i].toDouble()
        }
    }

    operator fun get(name: String): DoubleArray = all.getValue(name)

    /** Para os testes: os nomes de todas. */
    val names: Set<String> get() = all.keys
}
