package com.mlcoach.offline.coach

import kotlin.math.abs

/** Isi papan skor yang dibuka pemain. Nilai null berarti tidak terbaca. */
data class Scoreboard(
    val allies: List<String>,
    val enemies: List<String>,
    val allyGold: Map<String, Int>,
    val allyTeamGold: Int?,
    val enemyTeamGold: Int?,
    /** Baris hero di sisi kiri: nama ke posisi vertikal 0..1, untuk mencari baris pemain sendiri. */
    val allyRows: Map<String, Float>,
)

object Heroes {
    enum class Trait { HEAL, TANK, MAGIC_BURST, MAGIC, PHYSICAL_BURST, MARKSMAN }

    private val table: Map<String, Set<Trait>> = buildMap {
        fun add(names: String, vararg traits: Trait) =
            names.split(",").forEach { put(it.trim(), getOrElse(it.trim()) { emptySet() } + traits) }
        add("Miya,Bruno,Clint,Layla,Moskov,Karrie,Irithel,Lesley,Hanabi,Claude,Granger,Wanwan,Popol and Kupa,Brody,Beatrix,Natan,Melissa,Ixia,Obsidia", Trait.MARKSMAN)
        add("Kimmy", Trait.MARKSMAN, Trait.MAGIC)
        add("Tigreal,Akai,Franco,Minotaur,Lolita,Johnson,Gatotkaca,Grock,Hylos,Uranus,Belerick,Khufra,Baxia,Atlas,Barats,Gloo,Edith,Fredrinn,Hilda", Trait.TANK)
        add("Estes,Rafaela,Floryn,Angela,Uranus,Alice,Esmeralda,Minotaur,Belerick,Ruby,Alucard,Yu Zhong,Thamuz,Balmond,Masha,Cici", Trait.HEAL)
        add("Eudora,Aurora,Gord,Vexana,Kadita,Kagura,Harley,Odette,Selena,Cecilion,Xavier,Gusion,Aamon,Guinevere,Novaria,Pharsa,Zhuxin,Lylia,Vale,Cyclops", Trait.MAGIC_BURST)
        add("Valir,Chang'e,Harith,Lunox,Yve,Luo Yi,Zetian,Valentina,Karina,Faramis,Nana,Zhask,Julian,Silvanna,Joy,Mathilda", Trait.MAGIC)
        add("Saber,Lancelot,Hayabusa,Fanny,Ling,Natalia,Helcurt,Hanzo,Benedetta,Paquito,Nolan,Zilong,Alpha,Aldous,Martis,Hirara,Suyou,Dyrroth,Yin,Lapu-Lapu,Chou,Leomord,Jawhead,Badang", Trait.PHYSICAL_BURST)
        add("Yi Sun-shin,Roger,Sun,Argus,Freya,Terizla,Khaleed,X.Borg,Phoveus,Arlott,Aulus,Bane,Kaja,Diggie,Carmilla,Minsitthar,Chip,Lukas,Kalea,Sora,Marcel,Bruno,Dori")
    }

    private val byKey = table.keys.associateBy(::key)

    private fun key(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

    fun traits(name: String): Set<Trait> = table[name].orEmpty()

    /** Nama harus sama persis, atau beda satu huruf untuk nama panjang. */
    fun match(text: String): String? {
        val k = key(text)
        if (k.length < 3) return null
        byKey[k]?.let { return it }
        if (k.length < 6) return null
        return byKey.entries.filter { abs(it.key.length - k.length) <= 1 && it.key.length >= 6 }
            .firstOrNull { HudParser.editDistance(it.key, k) <= 1 }?.value
    }

    /** Ancaman dari komposisi musuh yang benar-benar terbaca. */
    fun threats(enemies: List<String>): Set<Threat> {
        fun count(trait: Trait) = enemies.count { trait in traits(it) }
        return buildSet {
            if (count(Trait.HEAL) >= 1) add(Threat.HEAL)
            if (count(Trait.TANK) >= 2) add(Threat.ARMOR)
            if (count(Trait.MAGIC_BURST) >= 1) add(Threat.MAGIC_BURST)
            if (count(Trait.MAGIC) >= 2) add(Threat.MAGIC_SUSTAINED)
            if (count(Trait.PHYSICAL_BURST) >= 2) add(Threat.PHYSICAL_BURST)
            if (count(Trait.MARKSMAN) >= 1) add(Threat.MARKSMAN)
        }
    }
}

object ScoreboardParser {

    private val goldRegex = Regex("""(\d{1,3})[.,](\d)\s?[kK]""")

    fun parse(lines: List<OcrLine>): Scoreboard? {
        val header = lines.any { it.centerY < 0.16f && it.text.lowercase().let { t -> "equip" in t || "atribut" in t || "attrib" in t } }
        if (!header) return null
        val names = lines.filter { it.centerY in 0.26f..0.90f }
            .mapNotNull { line -> Heroes.match(line.text)?.let { it to line } }
        val left = names.filter { it.second.left in 0.17f..0.24f }.distinctBy { it.first }.sortedBy { it.second.centerY }
        val right = names.filter { it.second.right in 0.77f..0.83f }.distinctBy { it.first }.sortedBy { it.second.centerY }
        // Satu sisi boleh tertutup panel; yang tidak terbaca tetap kosong.
        if (left.size < 3 && right.size < 3) return null

        val numbers = lines.mapNotNull { line -> line.text.trim().toIntOrNull()?.let { line to it } }
        val gold = left.mapNotNull { (hero, row) ->
            numbers.filter { (l, v) -> l.centerX in 0.44f..0.50f && row.centerY - l.centerY in 0f..0.06f && v >= 100 }
                .minByOrNull { (l, _) -> abs(row.centerY - l.centerY) }?.let { hero to it.second }
        }.toMap()

        fun teamGold(range: ClosedFloatingPointRange<Float>) = lines
            .filter { it.centerY in 0.14f..0.21f && it.centerX in range }
            .firstNotNullOfOrNull { goldRegex.find(it.text) }
            ?.let { it.groupValues[1].toInt() * 1000 + it.groupValues[2].toInt() * 100 }

        return Scoreboard(
            left.map { it.first }.take(5), right.map { it.first }.take(5), gold,
            teamGold(0.36f..0.47f), teamGold(0.54f..0.65f),
            left.associate { it.first to it.second.centerY },
        )
    }

    /** Kill, death, assist pemain di kanan atas. Hanya diterima bila tepat tiga angka terbaca. */
    fun parseKda(lines: List<OcrLine>): Triple<Int, Int, Int>? {
        val numbers = lines.filter { it.centerY < 0.08f && it.left > 0.74f && it.right < 0.875f }
            .sortedBy { it.left }
            .distinctBy { (it.left * 60).toInt() }
            .flatMap { Regex("""\d{1,2}""").findAll(it.text).map { m -> m.value.toInt() } }
        return if (numbers.size == 3) Triple(numbers[0], numbers[1], numbers[2]) else null
    }

    /** Hitung mundur Turtle atau Lord yang tertulis di minimap, dalam detik. */
    fun parsePit(texts: List<String>): Int? = texts
        .mapNotNull { it.trim().replace('O', '0').replace('o', '0').toIntOrNull() }
        .singleOrNull()?.takeIf { it in 1..180 }
}
