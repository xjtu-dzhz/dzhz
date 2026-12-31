package com.xjtu.toolbox.sports

import androidx.compose.ui.Alignment
import io.github.dzhz.ui.lists.Dot
import io.github.dzhz.ui.theme.SemanticColors
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.lists.SectionDivider
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.fitness.*
import io.github.dzhz.ui.fields.TextField
import com.xjtu.toolbox.campus.l10n.CampusStrings

internal fun LazyListScope.sportsFitnessStandards(
    sex: FitnessStandardSex,
    year: FitnessStandardYear,
    onSex: (FitnessStandardSex) -> Unit,
    onYear: (FitnessStandardYear) -> Unit,
) {
        item { SportsHero(CampusStrings.current.sportsStdHeroTitle, "100 + 20", CampusStrings.current.sportsStdHeroSub) }
        item { SportsCard {
            val primary = DzhzTheme.colors.accent
            val summary = DzhzTheme.colors.muted
            Text(CampusStrings.current.sportsStdWeightsTitle, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
            FITNESS_STANDARD_WEIGHTS.forEach { (name, weight) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(name, Modifier.weight(1f), style = DzhzTheme.type.small)
                        Text("$weight%", style = DzhzTheme.type.small, fontWeight = FontWeight.SemiBold)
                    }
                    Canvas(Modifier.fillMaxWidth().height(7.dp).semantics { contentDescription = CampusStrings.current.sportsStdWeightCd(name, weight) }) {
                        drawRoundRect(primary.copy(alpha = .10f), cornerRadius = CornerRadius(size.height / 2))
                        drawRoundRect(primary, size = size.copy(width = size.width * weight / 20f), cornerRadius = CornerRadius(size.height / 2))
                    }
                }
            }
            Text(CampusStrings.current.sportsStdWeightsNote, style = DzhzTheme.type.note, color = summary)
        } }
        item { SportsCard {
            val primary = DzhzTheme.colors.accent
            val summary = DzhzTheme.colors.muted
            Text(CampusStrings.current.sportsStdGradeTitle, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
            val tones = SemanticColors.current
            listOf(
                Triple(CampusStrings.current.sportsStdGradeExc, CampusStrings.current.sportsStdGradeExcRange, tones.success.foreground), Triple(CampusStrings.current.sportsStdGradeGood, CampusStrings.current.sportsStdGradeGoodRange, primary),
                Triple(CampusStrings.current.sportsStdGradePass, CampusStrings.current.sportsStdGradePassRange, tones.warning.foreground), Triple(CampusStrings.current.sportsStdGradeFail, CampusStrings.current.sportsStdGradeFailRange, DzhzTheme.colors.danger),
            ).forEach { (label, range, color) ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(color)
                    Text(label, Modifier.weight(1f), style = DzhzTheme.type.small)
                    Text(range, style = DzhzTheme.type.small)
                }
            }
            Text(CampusStrings.current.sportsStdGradeNote, style = DzhzTheme.type.note, color = summary)
        } }
        item { SportsSectionTitle(CampusStrings.current.sportsStdBonusTitle) }
        item { SportsFilters(listOf(CampusStrings.current.sportsStdMale, CampusStrings.current.sportsStdFemale), sex.ordinal) { onSex(FitnessStandardSex.entries[it]) } }
        item { SportsFilters(listOf(CampusStrings.current.sportsStdLowerYears, CampusStrings.current.sportsStdUpperYears), year.ordinal) { onYear(FitnessStandardYear.entries[it]) } }
        val strength = if (sex == FitnessStandardSex.MALE) CampusStrings.current.sportsStdPullup else CampusStrings.current.sportsStdSitup
        val run = if (sex == FitnessStandardSex.MALE) CampusStrings.current.sportsStd1000m else CampusStrings.current.sportsStd800m
        item { SportsCard {
            val primary = DzhzTheme.colors.accent
            Text(CampusStrings.current.sportsStdBonusHint, style = DzhzTheme.type.small)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(CampusStrings.current.sportsStdBonusCol, Modifier.width(42.dp), style = DzhzTheme.type.note)
                Text(CampusStrings.current.sportsStdStrengthCol(strength), Modifier.weight(1f), style = DzhzTheme.type.note)
                Text(CampusStrings.current.sportsStdRunCol(run), Modifier.weight(1f), style = DzhzTheme.type.note)
            }
            fitnessBonusThresholds(sex, year).asReversed().forEach { row ->
                SectionDivider(0.dp, 0.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("+${row.bonus}", Modifier.width(42.dp), color = primary, fontWeight = FontWeight.SemiBold)
                    Text("≥ ${row.repetitions}", Modifier.weight(1f), style = DzhzTheme.type.small)
                    Text("≤ ${sportsMinutes(row.runSeconds)}", Modifier.weight(1f), style = DzhzTheme.type.small)
                }
            }
        } }
        item { FitnessBonusCalculator(sex, year, strength, run) }
        item { SportsCard {
            Text(CampusStrings.current.sportsStdGradTitle, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
            Text(CampusStrings.current.sportsStdGradFormula, style = DzhzTheme.type.small)
            Text(CampusStrings.current.sportsStdGradNote,
                style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
        } }
}

@Composable
private fun FitnessBonusCalculator(sex: FitnessStandardSex, year: FitnessStandardYear, strength: String, run: String) {
    var base by rememberSaveable(sex, year) { mutableStateOf("") }
    var repetitions by rememberSaveable(sex, year) { mutableStateOf("") }
    var time by rememberSaveable(sex, year) { mutableStateOf("") }
    val baseValue = base.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100.0 }
    val repValue = repetitions.toIntOrNull()?.takeIf { it in 0..10_000 }
    val seconds = sportsRunSeconds(time)
    val valid = (base.isBlank() || baseValue != null) && (repetitions.isBlank() || repValue != null) && (time.isBlank() || seconds != null)
    val bonus = fitnessExtraPoints(sex, year, repValue, seconds)
    SportsCard {
        Text(CampusStrings.current.sportsStdCalcTitle, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
        TextField(base, { base = it }, label = CampusStrings.current.sportsStdCalcBase, singleLine = true, modifier = Modifier.fillMaxWidth())
        TextField(repetitions, { repetitions = it }, label = CampusStrings.current.sportsStdCalcReps(strength), singleLine = true, modifier = Modifier.fillMaxWidth())
        TextField(time, { time = it }, label = CampusStrings.current.sportsStdCalcTime(run), singleLine = true, modifier = Modifier.fillMaxWidth())
        if (!valid) Text(CampusStrings.current.sportsStdCalcInvalid, color = DzhzTheme.colors.danger, style = DzhzTheme.type.note)
        else if (repetitions.isNotBlank() || time.isNotBlank()) {
            Text(CampusStrings.current.sportsStdCalcBonusLine(bonus.first, bonus.second, bonus.first + bonus.second),
                style = DzhzTheme.type.small, fontWeight = FontWeight.SemiBold)
            baseValue?.let {
                val total = it + bonus.first + bonus.second
                Text(CampusStrings.current.sportsStdCalcTotalLine(sportsPoints(total), fitnessStandardGrade(total)), color = DzhzTheme.colors.accent)
            }
        }
        Text(CampusStrings.current.sportsStdCalcNote,
            style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
    }
}

internal fun sportsMinutes(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
internal fun sportsRunSeconds(raw: String): Int? {
    val match = Regex("""^(\d{1,2})[:：](\d{1,2})$""").matchEntire(raw.trim()) ?: return null
    val minutes = match.groupValues[1].toInt()
    val seconds = match.groupValues[2].toInt()
    return (minutes * 60 + seconds).takeIf { seconds < 60 && it > 0 }
}
internal fun sportsPoints(value: Double) = if (value % 1 == 0.0) value.toLong().toString() else value.toString()
