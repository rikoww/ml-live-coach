package com.mlcoach.offline.coach

/** Data disusun dari tier list dan panduan rotasi publik per 23 Desember 2026 (patch 2.2.38). */
const val DATA_DATE = "23 Des 2026"

enum class Role(val label: String) { JUNGLER("Jungler"), GOLD("Gold"), EXP("EXP"), MID("Mid"), ROAM("Roam") }

enum class Damage(val label: String) { PHYSICAL("Physical"), MAGIC("Magic"), TANK("Tank") }

enum class Threat(val label: String) {
    HEAL("Banyak heal"),
    ARMOR("Banyak tank"),
    MAGIC_BURST("Magic burst"),
    MAGIC_SUSTAINED("Magic terus-menerus"),
    PHYSICAL_BURST("Skill physical sakit"),
    MARKSMAN("Marksman sakit"),
}

data class Profile(
    val role: Role? = null,
    val damage: Damage = Damage.PHYSICAL,
    val threats: Set<Threat> = emptySet(),
)

data class HeroPick(val name: String, val reason: String)

data class ItemPick(val name: String, val reason: String)

object Strategy {

    fun heroes(role: Role): List<HeroPick> = when (role) {
        Role.JUNGLER -> listOf(
            HeroPick("Hirara", "Terkuat saat ini, tapi sering di-ban"),
            HeroPick("Saber", "Menghentikan hero lincah dan marksman"),
            HeroPick("Sun", "Win rate bagus, bisa juga di EXP"),
            HeroPick("Julian", "Gank cepat, lemah lawan banyak CC"),
            HeroPick("Aulus", "Kuat dikejar, kebal CC saat bergerak"),
        )
        Role.GOLD -> listOf(
            HeroPick("Bruno", "Win rate tertinggi di Gold Lane"),
            HeroPick("Obsidia", "Kuat di akhir game, sering di-ban"),
            HeroPick("Hanabi", "Shield menahan CC, enak untuk solo"),
            HeroPick("Karrie", "Terbaik melawan tank tebal"),
            HeroPick("Claude", "Lincah dan kuat saat team fight"),
        )
        Role.EXP -> listOf(
            HeroPick("Freya", "Kuat 1 lawan 1, cocok untuk solo"),
            HeroPick("Argus", "Win rate tinggi, jarang di-ban"),
            HeroPick("Phoveus", "Pilih saat musuh banyak hero dash"),
            HeroPick("Sun", "Kuat dorong lane"),
            HeroPick("Paquito", "Burst cepat di awal game"),
        )
        Role.MID -> listOf(
            HeroPick("Zhuxin", "Menarik musuh dan mengeksekusi"),
            HeroPick("Zetian", "Ultimate membuka map, cocok untuk solo"),
            HeroPick("Eudora", "Burst hero lincah, sering di-ban"),
            HeroPick("Valir", "Menjauhkan musuh yang masuk"),
            HeroPick("Selena", "Stun panjang, trap untuk vision"),
        )
        Role.ROAM -> listOf(
            HeroPick("Floryn", "Heal satu map, win rate tinggi"),
            HeroPick("Minotaur", "CC area dan heal untuk tim"),
            HeroPick("Khufra", "Menghentikan hero dash"),
            HeroPick("Rafaela", "Heal dan speed, mudah dipakai"),
            HeroPick("Belerick", "Taunt kuat, sering di-ban"),
        )
    }

    fun coreItems(role: Role, damage: Damage): List<ItemPick> = when (damage) {
        Damage.TANK -> listOf(
            ItemPick("Dominance Ice", "Tahan banting, sekaligus anti-heal"),
            ItemPick("Thunder Belt", "Slow dan pertahanan bertumpuk"),
            ItemPick("Oracle", "Heal dan shield ke kamu lebih besar"),
        )
        Damage.MAGIC -> listOf(
            ItemPick("Enchanted Talisman", "Cooldown lebih cepat"),
            ItemPick("Genius Wand", "Penetrasi magic awal"),
            ItemPick("Holy Crystal", "Damage besar di akhir game"),
        )
        Damage.PHYSICAL -> when (role) {
            Role.GOLD -> listOf(
                ItemPick("Windtalker", "Attack speed, lalu lanjut Berserker's Fury"),
                ItemPick("Demon Hunter Sword", "Bagus untuk hero basic attack"),
                ItemPick("Blade of Despair", "Penutup build"),
            )
            else -> listOf(
                ItemPick("War Axe", "Damage dan HP untuk war lama"),
                ItemPick("Hunter Strike", "Penetrasi dan kejar musuh"),
                ItemPick("Queen's Wings", "Bertahan saat HP rendah"),
            )
        }
    }

    fun counterItem(threat: Threat, damage: Damage): ItemPick? = when (threat) {
        Threat.HEAL -> when (damage) {
            Damage.PHYSICAL -> ItemPick("Sea Halberd", "Mengurangi heal dan shield musuh")
            Damage.MAGIC -> ItemPick("Glowing Wand", "Mengurangi heal dan shield musuh")
            Damage.TANK -> ItemPick("Dominance Ice", "Aura anti-heal di sekitarmu")
        }
        Threat.ARMOR -> when (damage) {
            Damage.PHYSICAL -> ItemPick("Malefic Roar", "Menembus armor, item ke-3 atau lebih")
            Damage.MAGIC -> ItemPick("Divine Glaive", "Menembus magic defense, item ke-3 atau lebih")
            Damage.TANK -> null
        }
        Threat.MAGIC_BURST -> ItemPick("Valkyrie's Shield", "Dulu Athena's Shield, menahan burst magic")
        Threat.MAGIC_SUSTAINED -> ItemPick("Radiant Armor", "Menahan magic yang terus-menerus")
        Threat.PHYSICAL_BURST -> when (damage) {
            Damage.MAGIC -> ItemPick("Winter Crown", "Kebal 2 detik saat diserbu")
            else -> ItemPick("Antique Cuirass", "Melemahkan skill physical musuh")
        }
        Threat.MARKSMAN -> when (damage) {
            Damage.PHYSICAL -> ItemPick("Wind of Nature", "Kebal physical sesaat")
            Damage.MAGIC -> ItemPick("Winter Crown", "Kebal 2 detik saat diserbu")
            Damage.TANK -> ItemPick("Blade Armor", "Menahan basic attack dan crit")
        }
    }

    fun counterItems(profile: Profile): List<ItemPick> =
        Threat.entries.filter { it in profile.threats }
            .mapNotNull { counterItem(it, profile.damage) }
            .distinctBy { it.name }

    /** Jadwal penting per role; dipakai hanya bila tidak ada kejadian yang lebih mendesak. */
    fun timedAdvice(role: Role, clock: Int): Advice? {
        fun farm(headline: String, reason: String) = Advice(AdviceType.FARMING, headline, reason)
        fun goal(headline: String, reason: String) = Advice(AdviceType.OBJECTIVE, headline, reason)
        return when (role) {
            Role.JUNGLER -> when (clock) {
                in 0..24 -> farm("Siap di buff pertama", "Creep muncul 0:25")
                in 25..64 -> farm("Habiskan jungle dulu", "Kejar level 4 sebelum gank")
                in 65..84 -> Advice(AdviceType.WAR, "Gank lane terdekat", "Sebelum Turtle pertama 2:00")
                else -> null
            }
            Role.ROAM -> when (clock) {
                in 0..39 -> farm("Temani Mid atau Jungler", "Jaga buff dari serbuan musuh")
                in 40..60 -> goal("Bantu ambil Lithowanderer", "Muncul sekitar 0:48")
                else -> null
            }
            Role.MID -> when (clock) {
                in 0..39 -> farm("Bersihkan wave secepatnya", "Supaya bisa rotasi duluan")
                in 40..60 -> goal("Bantu ambil Lithowanderer", "Muncul sekitar 0:48")
                else -> null
            }
            Role.EXP -> when (clock) {
                in 0..34 -> farm("Kejar level 2 duluan", "Bersihkan wave pertama")
                in 35..55 -> farm("Rebut Scavenger Crab", "Muncul 0:42, bila heromu kuat di awal")
                else -> null
            }
            Role.GOLD -> if (clock in 0..90) farm("Utamakan minion siege", "Gold ekstra di wave awal") else null
        } ?: when (clock) {
            in 295..320 -> goal("Tekan turret luar", "Perlindungan turret luar habis di 5:00")
            in 715..740 -> Advice(AdviceType.DEFEND, "Jaga base mulai sekarang", "Perlindungan base turret habis di 12:00")
            in 1070..1095 -> goal("Jangan mati konyol", "18:00 Lord berevolusi dan respawn makin lama")
            else -> null
        }
    }

    fun beforeObjective(role: Role, name: String): String = when (role) {
        Role.JUNGLER -> "Simpan Retribution, ke $name"
        Role.ROAM -> "Buka semak dekat $name"
        Role.MID -> "Habiskan wave, lalu ke $name"
        Role.EXP -> if (name == "Lord") "Dorong lane samping dulu" else "Bawa ultimate ke $name"
        Role.GOLD -> if (name == "Lord") "Kumpul tim dekat Lord" else "Tetap farm, awas gank"
    }

    fun duringObjective(role: Role, name: String): String = when (role) {
        Role.JUNGLER -> "Amankan $name dengan Retribution"
        Role.ROAM -> "Halangi jungler musuh di $name"
        Role.MID -> "Jaga jarak, bantu $name"
        Role.EXP -> "Tahan musuh yang masuk ke $name"
        Role.GOLD -> if (name == "Lord") "Serang $name dari belakang tank" else "Tetap farm, awas gank"
    }

    fun whenAhead(role: Role): String = when (role) {
        Role.JUNGLER -> "Ambil jungle musuh"
        Role.ROAM -> "Buka vision, kawal tim dorong"
        Role.MID -> "Dorong mid bersama tim"
        Role.EXP, Role.GOLD -> "Dorong turret, jangan kejar"
    }

    fun calmTips(role: Role, late: Boolean): List<Advice> {
        fun tip(headline: String, reason: String) = Advice(AdviceType.FARMING, headline, reason)
        return when (role) {
            Role.JUNGLER -> listOf(
                tip("Ambil creep, lalu gank", "Buff muncul lagi tiap 90 detik"),
                tip("Cari lane yang musuhnya maju", "Gank paling mudah berhasil di sana"),
            )
            Role.GOLD -> if (late) listOf(
                tip("Selalu dekat tim", "Jangan dorong lane sendirian"),
                tip("Pukul yang terdekat dulu", "Posisi aman lebih penting dari kill"),
            ) else listOf(
                tip("Fokus last hit", "Item jadi lebih cepat dari musuh"),
                tip("Main dekat turret", "Bila musuh tidak terlihat di map"),
            )
            Role.EXP -> listOf(
                tip("Tahan wave dekat semakmu", "Musuh jadi sulit ambil minion"),
                tip("Wave beres, cek rotasi", "Bantu tim lalu kembali ke lane"),
            )
            Role.MID -> listOf(
                tip("Clear wave, bantu side lane", "Lewat semak yang aman"),
                tip("Jangan lama hilang dari mid", "Mid terdorong = tim duluan ke sungai"),
            )
            Role.ROAM -> listOf(
                tip("Buka vision di sungai", "Cek semak sebelum tim lewat"),
                tip("Dekat Mid atau Jungler", "Ke Gold hanya bila lane-nya ditekan"),
            )
        }
    }
}
