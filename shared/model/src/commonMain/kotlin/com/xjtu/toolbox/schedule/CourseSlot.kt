package com.xjtu.toolbox.schedule


/** `ZCMC` 周次文本 → 周集合。 */
fun parseWeeksText(zcmc: String?): List<Int> {
    if (zcmc.isNullOrBlank()) return emptyList()
    val out = mutableSetOf<Int>()
    val seg = Regex("^(\\d+)(?:-(\\d+))?周(?:\\(([单双])\\))?$")
    for (part in zcmc.replace(Regex("\\s+"), "").split(',')) {
        if (part.isEmpty()) continue
        val m = seg.find(part) ?: continue
        val start = m.groupValues[1].toIntOrNull() ?: continue
        val end = m.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: start
        val parity = m.groupValues[3]
        for (w in start..end) {
            if (parity == "单" && w % 2 == 0) continue
            if (parity == "双" && w % 2 == 1) continue
            out.add(w)
        }
    }
    return out.sorted()
}
