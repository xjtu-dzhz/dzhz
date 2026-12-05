package com.xjtu.toolbox.growth

internal val growthMultiOptionKinds = setOf("multi-select", "checkboxlist")

internal fun growthOptionIds(value: String): List<String> = value.split(',').map(String::trim).filter(String::isNotEmpty).distinct()

internal fun toggleGrowthOption(value: String, display: String, options: List<GrowthOption>, option: GrowthOption): Pair<String, String> {
    val original = growthOptionIds(value)
    val chosen = original.toMutableSet()
    if (!chosen.remove(option.id)) chosen.add(option.id)
    val oldLabels = display.split(',', '，', '、').map(String::trim)
        .takeIf { it.size == original.size }?.let { original.zip(it).toMap() }.orEmpty()
    val labels = (options + option).associate { it.id to it.label }
    return chosen.joinToString(",") to chosen.joinToString("、") { id ->
        labels[id]?.takeIf(String::isNotBlank) ?: oldLabels[id]?.takeIf(String::isNotBlank) ?: id
    }
}
