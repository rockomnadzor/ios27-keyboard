package com.rockomnadzor.ioskeyboard

/** Внешний вид клавиатуры. radius — скругление клавиш в единицах макета. */
class Style(
    val name: String,
    val background: Int,
    val backgroundEnd: Int,
    val key: Int,
    val special: Int,
    val pressed: Int,
    val popup: Int,
    val accent: Int,
    val onAccent: Int,
    val text: Int,
    val hint: Int,
    val divider: Int,
    val shadow: Int,
    val radius: Float = 9f,
    val border: Int = 0,
    val dark: Boolean = true,
    /** стеклянные клавиши с бликом и цветными пятнами на фоне */
    val gloss: Boolean = false,
) {
    /** Два цвета мягкого свечения на фоне; первый также подсвечивает нажатия. */
    val aura: Pair<Int, Int>
        get() = when (name) {
            "iOS тёмная" -> 0xFF4D8DFF.toInt() to 0xFF9B5CFF.toInt()
            "iOS светлая" -> 0xFF3D8BFF.toInt() to 0xFFFF7AB6.toInt()
            "AMOLED" -> 0xFF7C5CFF.toInt() to 0xFF00C2FF.toInt()
            "Жидкое стекло", "Фото" -> 0xFF8FD0FF.toInt() to 0xFFFF8FD8.toInt()
            "Стекло: аврора" -> 0xFFFF5FD2.toInt() to 0xFF5FE1FF.toInt()
            "Стекло: лагуна" -> 0xFF7FFFE0.toInt() to 0xFF5AA8FF.toInt()
            "Material" -> 0xFFA8C7FA.toInt() to 0xFFD0BCFF.toInt()
            else -> accent to special
        }

    companion object {
        private fun c(v: Long) = v.toInt()

        private val IOS_DARK = Style("iOS тёмная", c(0xFF232429), c(0xFF232429), c(0xFF4C4E55), c(0xFF393B41),
            c(0xFF74777F), c(0xFF64676F), c(0xFFE9E9EC), c(0xFF111216), c(0xFFFFFFFF), c(0xFF92949B),
            c(0xFF45474E), c(0x66000000))
        private val IOS_LIGHT = Style("iOS светлая", c(0xFFD3D6DD), c(0xFFD3D6DD), c(0xFFFFFFFF), c(0xFFB3B8C2),
            c(0xFFE4E6EB), c(0xFFFFFFFF), c(0xFFFFFFFF), c(0xFF000000), c(0xFF000000), c(0xFF70737B),
            c(0xFFB0B4BD), c(0x40000000), dark = false)

        /** Порядок менять нельзя: в настройках хранится номер. Новые стили добавлять в конец. */
        val ALL = listOf(
            IOS_DARK,
            IOS_LIGHT,
            Style("Жидкое стекло", c(0xFF2B3550), c(0xFF4A2F52), c(0x2EFFFFFF), c(0x17FFFFFF),
                c(0x66FFFFFF), c(0xF0606885), c(0xE6FFFFFF), c(0xFF1D2233), c(0xFFFFFFFF), c(0xB3FFFFFF),
                c(0x33FFFFFF), 0, radius = 12f, border = c(0x40FFFFFF), gloss = true),
            Style("AMOLED", c(0xFF000000), c(0xFF000000), c(0xFF17181B), c(0xFF0D0E10), c(0xFF3A3C42),
                c(0xFF2A2C31), c(0xFFFFFFFF), c(0xFF000000), c(0xFFFFFFFF), c(0xFF6E7077), c(0xFF26272B), 0),
            Style("Океан", c(0xFF0E2A47), c(0xFF0B4F6C), c(0xFF1D5C85), c(0xFF16476A), c(0xFF3C8DBC),
                c(0xFF2F78A8), c(0xFF64D2FF), c(0xFF06243A), c(0xFFFFFFFF), c(0xFF9CC7E0), c(0xFF2C6388),
                c(0x55000000)),
            Style("Сакура", c(0xFFFBE4EC), c(0xFFF6CBDD), c(0xFFFFFFFF), c(0xFFF2AFC8), c(0xFFFFD6E4),
                c(0xFFFFFFFF), c(0xFFE75A8E), c(0xFFFFFFFF), c(0xFF4A1F30), c(0xFF9C6478), c(0xFFE7A9C0),
                c(0x33A0305A), radius = 14f, dark = false),
            Style("Закат", c(0xFF3A1C71), c(0xFFB5475F), c(0x3DFFFFFF), c(0x26000000), c(0x80FFFFFF),
                c(0xFF8A4A86), c(0xFFFFB35C), c(0xFF3A1C40), c(0xFFFFFFFF), c(0xCCFFFFFF), c(0x40FFFFFF),
                0, radius = 11f),
            Style("Неон", c(0xFF0B0714), c(0xFF140B26), c(0xFF161022), c(0xFF1F1233), c(0xFF5B2A86),
                c(0xFF2A1745), c(0xFF00F5D4), c(0xFF08110F), c(0xFFF4ECFF), c(0xFF8E7BB0), c(0xFF34204F),
                0, radius = 8f, border = c(0xCCB14EFF)),
            Style("Мята", c(0xFFDDF3EA), c(0xFFDDF3EA), c(0xFFFFFFFF), c(0xFFB4E0CE), c(0xFFCDEFE1),
                c(0xFFFFFFFF), c(0xFF1F9D75), c(0xFFFFFFFF), c(0xFF103D2F), c(0xFF55806F), c(0xFF9FCDBB),
                c(0x33105040), radius = 22f, dark = false),
            Style("Material", c(0xFF1F1F23), c(0xFF1F1F23), c(0xFF35363C), c(0xFF45485A), c(0xFF5E6270),
                c(0xFF4A4C55), c(0xFFA8C7FA), c(0xFF062E6F), c(0xFFE3E2E6), c(0xFF8E9099), c(0xFF3C3D44),
                0, radius = 22f),
            Style("Ретро iOS 6", c(0xFF9AA2AE), c(0xFF5F6773), c(0xFFF4F5F7), c(0xFF6E7786), c(0xFFC4CAD3),
                c(0xFFFFFFFF), c(0xFF2F7BE8), c(0xFFFFFFFF), c(0xFF111111), c(0xFF5C626C), c(0xFF7D8591),
                c(0xAA22252B), radius = 6f, dark = false),
            Style("Стекло: аврора", c(0xFF1420B8), c(0xFF8A14C8), c(0x30FFFFFF), c(0x1CFFFFFF),
                c(0x70FFFFFF), c(0xF07848C8), c(0xF2FFFFFF), c(0xFF2A1260), c(0xFFFFFFFF), c(0xCCFFFFFF),
                c(0x40FFFFFF), 0, radius = 13f, border = c(0x55FFFFFF), gloss = true),
            Style("Стекло: лагуна", c(0xFF0038A8), c(0xFF00A8B8), c(0x30FFFFFF), c(0x1CFFFFFF),
                c(0x70FFFFFF), c(0xF02090C0), c(0xF2FFFFFF), c(0xFF053050), c(0xFFFFFFFF), c(0xCCFFFFFF),
                c(0x40FFFFFF), 0, radius = 13f, border = c(0x55FFFFFF), gloss = true),
        )

        /** Клавиши поверх своего фото. */
        val PHOTO = Style("Фото", c(0xFF101014), c(0xFF101014), c(0x40FFFFFF), c(0x30000000), c(0x90FFFFFF),
            c(0xF0505058), c(0xF2FFFFFF), c(0xFF101014), c(0xFFFFFFFF), c(0xCCFFFFFF), c(0x40FFFFFF), 0,
            radius = 11f, border = c(0x40FFFFFF), gloss = true)

        val LIGHT_INDEX = 1
        val DARK_INDEX = 0
    }
}
