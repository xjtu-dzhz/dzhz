package com.xjtu.toolbox.jiaocai1

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class TextbookPenTool(val label: String) {
    Ink("划线"),
    Highlight("矩形高亮"),
    Note("点位批注"),
    Erase("擦除"),
}

private data class NoteEditor(val point: Offset, val existing: Jiaocai1Annotation?)

@Composable
internal fun AnnotatedTextbookPage(
    bitmap: ImageBitmap,
    label: String,
    pageId: String,
    store: Jiaocai1AnnotationStore,
    tool: TextbookPenTool?,
) {
    var marks by remember(store, pageId) { mutableStateOf<List<Jiaocai1Annotation>?>(null) }
    var saving by remember(store, pageId) { mutableStateOf(false) }
    var error by remember(store, pageId) { mutableStateOf<String?>(null) }
    var editor by remember(store, pageId) { mutableStateOf<NoteEditor?>(null) }
    val draft = remember(store, pageId) { TextbookStrokeDraft() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(store, pageId) {
        try {
            marks = store.load(pageId)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            error = "无法读取本页批注"
        }
    }

    fun change(edit: (List<Jiaocai1Annotation>) -> List<Jiaocai1Annotation>) {
        if (marks == null || saving) return
        saving = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                marks = store.update(pageId, edit)
                error = null
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                error = "无法保存本页批注"
            } finally {
                saving = false
            }
        }
    }

    fun add(entry: Jiaocai1Annotation) {
        if ((marks?.size ?: 0) >= JIAOCAI_MAX_ANNOTATIONS) {
            error = "本页批注数量已达上限"
            return
        }
        change { it + entry }
    }

    val acceptPen by rememberUpdatedState(marks != null && !saving && editor == null)
    val finishPen by rememberUpdatedState<(TextbookPenTool, List<Offset>) -> Unit> { activeTool, points ->
        val end = points.last()
        when (activeTool) {
            TextbookPenTool.Ink -> add(Jiaocai1Annotation(Jiaocai1AnnotationKind.Ink, points))
            TextbookPenTool.Highlight -> add(Jiaocai1Annotation(Jiaocai1AnnotationKind.Highlight, listOf(points.first(), end)))
            TextbookPenTool.Note -> {
                val target = marks?.lastOrNull {
                    it.kind == Jiaocai1AnnotationKind.Note && (it.points.first() - end).getDistance() < 0.025f
                }
                editor = NoteEditor(target?.points?.first() ?: end, target)
            }
            TextbookPenTool.Erase -> {
                val target = marks?.lastOrNull { it.isNear(end) }
                if (target != null) change { marks -> marks.filterNot { it.id == target.id } }
            }
        }
    }

    TextbookAnnotationCanvas(
        bitmap = bitmap,
        label = label,
        marks = marks.orEmpty(),
        draft = draft,
        error = error,
        pen = Modifier.textbookPenInput(draft, tool, { acceptPen }, { active, points -> finishPen(active, points) }),
    )

    editor?.let { target ->
        TextbookNoteEditor(target, onDismiss = { editor = null }) { note ->
            when (val existing = target.existing) {
                null -> add(Jiaocai1Annotation(Jiaocai1AnnotationKind.Note, listOf(target.point), note))
                else -> change { pageMarks -> pageMarks.map { if (it.id == existing.id) it.copy(text = note) else it } }
            }
            editor = null
        }
    }
}

@Composable
private fun TextbookAnnotationCanvas(
    bitmap: ImageBitmap,
    label: String,
    marks: List<Jiaocai1Annotation>,
    draft: TextbookStrokeDraft,
    error: String?,
    pen: Modifier,
) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val frame = fitTextbookPage(
            IntSize(constraints.maxWidth, constraints.maxHeight),
            IntSize(bitmap.width, bitmap.height),
        )
        if (frame.width > 0 && frame.height > 0) {
            val density = LocalDensity.current
            Box(
                Modifier.size(with(density) { frame.width.toDp() }, with(density) { frame.height.toDp() })
                    .clipToBounds()
                    .then(pen),
            ) {
                Image(bitmap, label, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
                Canvas(Modifier.matchParentSize()) {
                    marks.forEach { drawAnnotation(it.kind, it.points) }
                    draft.previewKind()?.let { kind -> drawAnnotation(kind, draft.points) }
                }
            }
        }
        error?.let {
            Text(it, color = MiuixTheme.colorScheme.error, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun TextbookNoteEditor(target: NoteEditor, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var note by remember(target) { mutableStateOf(target.existing?.text.orEmpty()) }
    OverlayDialog(show = true, title = "点位批注", onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(note, { note = it.take(JIAOCAI_MAX_NOTE_LENGTH) }, label = "批注内容",
                maxLines = 5, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton("取消", onDismiss, modifier = Modifier.weight(1f))
                TextButton("保存", { onSave(note.trim()) }, modifier = Modifier.weight(1f), enabled = note.isNotBlank())
            }
        }
    }
}

private class TextbookStrokeDraft {
    val points = mutableStateListOf<Offset>()
    private var activeTool by mutableStateOf<TextbookPenTool?>(null)

    fun begin(tool: TextbookPenTool) { activeTool = tool }

    fun add(point: Offset) {
        val previous = points.lastOrNull()
        if (previous != null && (point - previous).getDistanceSquared() <= 0.000001f) return
        if (points.size == JIAOCAI_MAX_STROKE_POINTS) {
            val sampled = points.filterIndexed { index, _ -> index % 2 == 0 }
            points.clear()
            points.addAll(sampled)
        }
        points.add(point)
    }

    fun previewKind(): Jiaocai1AnnotationKind? {
        if (points.isEmpty()) return null
        return when (activeTool) {
            TextbookPenTool.Ink -> Jiaocai1AnnotationKind.Ink
            TextbookPenTool.Highlight -> Jiaocai1AnnotationKind.Highlight
            else -> null
        }
    }

    fun finish(point: Offset, action: (TextbookPenTool, List<Offset>) -> Unit) {
        val tool = activeTool ?: return
        val tapRequired = tool == TextbookPenTool.Note || tool == TextbookPenTool.Erase
        if (!tapRequired || (point - points.first()).getDistance() < 0.025f) action(tool, points.toList())
    }

    fun clear() {
        activeTool = null
        points.clear()
    }
}

private fun Modifier.textbookPenInput(
    draft: TextbookStrokeDraft,
    tool: TextbookPenTool?,
    acceptPen: () -> Boolean,
    finishPen: (TextbookPenTool, List<Offset>) -> Unit,
): Modifier = pointerInput(draft, tool) {
    val penMode = tool ?: return@pointerInput
    awaitEachGesture {
        var pen: PointerId? = null
        try {
            do {
                val event = awaitPointerEvent()
                val activePen = pen
                val change = when {
                    activePen != null -> event.changes.firstOrNull { it.id == activePen }
                    acceptPen() -> event.changes.firstOrNull { it.startsTextbookStroke(size) }
                    else -> null
                }
                if (change != null) {
                    if (activePen == null) {
                        pen = change.id
                        draft.begin(if (change.type == PointerType.Eraser) TextbookPenTool.Erase else penMode)
                    }
                    // The zoom container only receives unconsumed gestures.
                    event.changes.forEach { it.consume() }
                    val point = normalizedPagePoint(change.position, size)
                    draft.add(point)
                    if (!change.pressed) {
                        draft.finish(point, finishPen)
                        break
                    }
                }
            } while (event.changes.any { it.pressed })
        } finally {
            draft.clear()
        }
    }
}

private fun PointerInputChange.startsTextbookStroke(size: IntSize): Boolean =
    (type == PointerType.Stylus || type == PointerType.Eraser) &&
        !isConsumed && changedToDownIgnoreConsumed() &&
        position.x in 0f..size.width.toFloat() && position.y in 0f..size.height.toFloat()

private fun DrawScope.drawAnnotation(kind: Jiaocai1AnnotationKind, points: List<Offset>) {
    val start = renderedPagePoint(points.first(), size)
    if (kind == Jiaocai1AnnotationKind.Note) {
        val radius = (size.minDimension * 0.013f).coerceAtLeast(5.dp.toPx())
        drawCircle(Color.White, radius + 1.dp.toPx(), start)
        drawCircle(Color(0xFF265BD8), radius, start)
        drawCircle(Color.White, radius / 4, start)
        return
    }
    if (kind == Jiaocai1AnnotationKind.Highlight) {
        val end = renderedPagePoint(points.last(), size)
        val minimum = size.minDimension * 0.022f
        val width = kotlin.math.abs(end.x - start.x).coerceAtLeast(minimum)
        val height = kotlin.math.abs(end.y - start.y).coerceAtLeast(minimum)
        val center = (start + end) / 2f
        drawRect(Color(0x59FFC107), topLeft = center - Offset(width / 2f, height / 2f), size = Size(width, height))
        return
    }
    val color = Color(0xFF1943B5)
    val width = size.minDimension * 0.0045f
    if (points.size == 1) {
        drawCircle(color, width / 2, start)
        return
    }
    val path = Path().apply {
        moveTo(start.x, start.y)
        for (index in 1 until points.size) {
            val point = renderedPagePoint(points[index], size)
            lineTo(point.x, point.y)
        }
    }
    drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun Jiaocai1Annotation.isNear(point: Offset): Boolean {
    val threshold = 0.025f
    if (kind == Jiaocai1AnnotationKind.Highlight) {
        val start = points.first()
        val end = points.last()
        return point.x in (minOf(start.x, end.x) - threshold)..(maxOf(start.x, end.x) + threshold) &&
            point.y in (minOf(start.y, end.y) - threshold)..(maxOf(start.y, end.y) + threshold)
    }
    if (points.size == 1) return (point - points.first()).getDistance() < threshold
    for (index in 1 until points.size) {
        val start = points[index - 1]
        val direction = points[index] - start
        val relative = point - start
        val length = direction.getDistanceSquared()
        val progress = if (length > 0f) {
            ((relative.x * direction.x + relative.y * direction.y) / length).coerceIn(0f, 1f)
        } else 0f
        if ((relative - direction * progress).getDistance() < threshold) return true
    }
    return false
}
