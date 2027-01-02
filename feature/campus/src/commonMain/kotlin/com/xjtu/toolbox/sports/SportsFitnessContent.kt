package com.xjtu.toolbox.sports

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.media.CodePlate
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Text
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import com.xjtu.toolbox.fitness.*
import io.github.dzhz.ui.feedback.EmptyState
import com.xjtu.toolbox.campus.l10n.CampusStrings
import com.xjtu.toolbox.platform.qrCodeModules
import io.github.dzhz.ui.media.CodeDots
import io.github.dzhz.ui.media.CodePicture
import io.ktor.http.decodeURLPart

internal fun LazyListScope.sportsFitnessNotices(rows: List<SportsFitnessRecord>, target: SportsDestination.Notices, vm: CampusSportsViewModel) {
    if (rows.isEmpty()) item { EmptyState(CampusStrings.current.sportsFitnessNoticesEmpty) }
    else item { SportsSectionTitle(CampusStrings.current.sportsFitnessSchoolNotices) }
    itemsIndexed(rows) { _, row -> SportsChoice(row.title, row.summary, { vm.open(SportsDestination.Notice(row.id)) }) }
    val hasPrevious = target.page > 1
    val hasNext = rows.size >= 10
    if (hasPrevious || hasNext) item {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasPrevious) PillButton(CampusStrings.current.sportsFitnessPrevPage, { vm.open(target.copy(page = target.page - 1), replace = true) }, Modifier.weight(1f), small = true)
            if (hasNext) PillButton(CampusStrings.current.sportsFitnessNextPage, { vm.open(target.copy(page = target.page + 1), replace = true) }, Modifier.weight(1f), small = true)
        }
    }
}

@Composable
internal fun SportsDocument(document: SportsFitnessDocument, onOpenWeb: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SportsFields(document.information.fields, document.information.title)
        if (document.links.isNotEmpty()) SportsSectionTitle(CampusStrings.current.sportsFitnessAttachments)
        document.links.forEachIndexed { index, raw ->
            sportsLinkName(raw)?.let { name ->
                SportsChoice(CampusStrings.current.sportsFitnessAttachmentIdx(index + 1), name, { onOpenWeb(raw) }, icon = Icons.Outlined.AttachFile)
            }
        }
    }
}

/** 附件链接显示的文件名；不是 https 的返回 null，不给点。 */
internal fun sportsLinkName(raw: String): String? {
    if (!raw.startsWith("https://", ignoreCase = true)) return null
    val rest = raw.drop("https://".length).substringBefore('#').substringBefore('?')
    if (rest.substringBefore('/').substringAfterLast('@').substringBefore(':').isBlank()) return null
    val name = rest.substringAfter('/', "").trimEnd('/').substringAfterLast('/')
    return runCatching { name.decodeURLPart() }.getOrDefault(name)
}

@Composable
internal fun SportsQrCode(value: String) {
    val matrix = remember(value) { qrCodeModules(value) }
    if (matrix == null) return ErrorState(CampusStrings.current.sportsFitnessQrFailed, compact = true)
    Box(Modifier.fillMaxWidth(), Alignment.Center) {
        CodePlate(value) {
            CodePicture(
                remember(matrix) { CodeDots(matrix.width, matrix.height) { x, y -> matrix[x, y] } },
                Modifier.size(240.dp).semantics { contentDescription = CampusStrings.current.sportsTitleQrcode },
                quiet = 1,
            )
            Text(CampusStrings.current.sportsFitnessStudentId(value), style = DzhzTheme.type.small)
        }
    }
}
