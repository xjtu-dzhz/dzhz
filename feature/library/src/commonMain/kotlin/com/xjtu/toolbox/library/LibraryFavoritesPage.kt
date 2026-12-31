package com.xjtu.toolbox.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.library.l10n.LibraryStrings
import com.xjtu.toolbox.library.l10n.LibraryStringsTable
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.AppChipTabRow
import io.github.dzhz.ui.controls.AppIconButton
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.controls.TextLink
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.glass.GlassIconMenu
import io.github.dzhz.ui.glass.GlassToolbarActionButton
import io.github.dzhz.ui.glass.PageScaffold
import io.github.dzhz.ui.glass.tabContentBottomPadding
import io.github.dzhz.ui.input.LocalInputProfile
import io.github.dzhz.ui.input.detectReorderDragGestures
import io.github.dzhz.ui.lists.ListRow
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog
import io.github.dzhz.ui.overlay.RoundSheet
import io.github.dzhz.ui.page.LocalPageVisible
import io.github.dzhz.ui.platform.BackHandler
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme

@Composable
private fun LibraryShortcutRow(
    vm: LibraryViewModel,
    onEdit: () -> Unit,
    onPick: (FavoriteSeat) -> Unit,
) {
    val shortcuts = vm.savedFavorites.shortcuts
    val strings = LibraryStrings.current
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(strings.shortcutSeats, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
            TextLink(strings.editShortcutSeats, onEdit)
        }
        if (shortcuts.isEmpty()) {
            Text(strings.noShortcutSeats, Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = DzhzTheme.type.small, color = DzhzTheme.colors.muted)
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val tileWidth = ((maxWidth - 40.dp) / 2).coerceIn(112.dp, 220.dp)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(shortcuts, key = { it.key }) { seat ->
                        SolidCard(
                            Modifier.width(tileWidth),
                            onClick = { onPick(seat) },
                            onClickLabel = strings.locateFavoriteSeat,
                            padding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PushPin, null, Modifier.size(16.dp), tint = DzhzTheme.colors.accent)
                                Column {
                                    Text(strings.favoriteSeatNumber(seat.seatId), style = DzhzTheme.type.body,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(vm.favoriteNote(seat, strings, includeCurrentCampus = false),
                                        style = DzhzTheme.type.note, color = DzhzTheme.colors.muted, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class FavoriteFilter(val name: String?) // null = 全部，空串 = 未分类
private data class CategoryEdit(val oldName: String?)
private data class LegacyLink(val seat: FavoriteSeat, val areaCode: String, val location: FavoriteLocation)

@Composable
internal fun LibraryFavoritesPage(
    vm: LibraryViewModel,
    onBack: () -> Unit,
    onPick: (FavoriteSeat) -> Unit,
) {
    val strings = LibraryStrings.current
    val common = CommonStrings.current
    val visible = LocalPageVisible.current.value
    val saved = vm.savedFavorites
    val categories = saved.arrangement.categories
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val active = filter?.takeIf { it.isEmpty() || it in categories }
    var editCategories by remember { mutableStateOf(false) }
    var editCategory by remember { mutableStateOf<CategoryEdit?>(null) }
    var deleteCategory by remember { mutableStateOf<String?>(null) }
    var removeSeat by remember { mutableStateOf<FavoriteSeat?>(null) }
    var linkSeat by remember { mutableStateOf<LegacyLink?>(null) }
    var shortlist by remember { mutableStateOf<List<String>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val shown = remember(saved, active) {
        saved.seats.filter { active == null || saved.category(it).orEmpty() == active }
    }
    var availability by remember(shown, refresh, vm.campus, visible) { mutableStateOf(emptyMap<String, Boolean>()) }
    LaunchedEffect(shown, refresh, vm.campus, visible, vm.campusSwitching) {
        if (visible && !vm.campusSwitching) vm.readFavoriteAvailability(shown) { availability = availability + it }
    }

    PageScaffold(
        title = strings.favoriteSeatsTitle,
        onBack = onBack,
        actions = {
            GlassToolbarActionButton(onClick = { refresh++ }) {
                Icon(Icons.Default.Refresh, contentDescription = common.refresh)
            }
            GlassToolbarActionButton(onClick = { editCategories = true }) {
                Icon(Icons.Default.Edit, contentDescription = strings.editFavoriteCategories)
            }
        },
    ) { page ->
        Column(Modifier.fillMaxSize().padding(top = page.top).tabContentBottomPadding().navigationBarsPadding()) {
            LibraryShortcutRow(vm, { shortlist = saved.shortcuts.map { it.key } }, onPick)
            AppChipTabRow(
                options = (listOf(null) + categories + "").map(::FavoriteFilter),
                selected = FavoriteFilter(active),
                onSelect = { filter = it.name },
                label = { when (val name = it.name) { null -> common.all; "" -> strings.uncategorizedSeats; else -> name } },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (shown.isEmpty()) item {
                    Text(
                        if (saved.keys.isEmpty()) strings.noFavoriteSeats else strings.noSeatsInCategory,
                        Modifier.padding(vertical = 20.dp), color = DzhzTheme.colors.muted,
                    )
                }
                items(shown, key = { it.key }) { seat ->
                    val legacy = seat.areaCode == null
                    val link = {
                        if (vm.canLinkLegacy(seat)) linkSeat = LegacyLink(seat, vm.selectedAreaCode, vm.currentFavoriteLocation())
                        else showBriefMessage(strings.linkLegacySeatHint)
                    }
                    SolidCard(Modifier.fillMaxWidth()) {
                        ListRow(
                            title = strings.favoriteSeatNumber(seat.seatId),
                            note = vm.favoriteNote(seat, strings),
                            onClick = if (legacy) link else { { onPick(seat) } },
                            onClickLabel = if (legacy) strings.linkLegacySeat else strings.locateFavoriteSeat,
                            trailing = {
                                val available = availability[seat.key]
                                Text(
                                    when (available) {
                                        true -> strings.listSeatFree
                                        false -> strings.listSeatUnavailable
                                        null -> strings.favoriteStatusUnknown
                                    },
                                    style = DzhzTheme.type.note,
                                    color = if (available == true) DzhzTheme.colors.accent else DzhzTheme.colors.muted,
                                )
                                FavoriteSeatMenu(
                                    categories = categories,
                                    selected = saved.category(seat),
                                    onCategory = { category ->
                                        vm.updateFavorites { current ->
                                            val arrangement = current.arrangement
                                            if (seat.key !in current.keys) arrangement
                                            else arrangement.copy(categoryBySeat = when {
                                                category == null -> arrangement.categoryBySeat - seat.key
                                                category in arrangement.categories -> arrangement.categoryBySeat + (seat.key to category)
                                                else -> arrangement.categoryBySeat
                                            })
                                        }
                                    },
                                    onLink = link.takeIf { legacy },
                                    onRemove = { removeSeat = seat },
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    FavoriteCategoriesSheet(
        show = visible && editCategories,
        categories = categories,
        onDismiss = { editCategories = false },
        onEdit = { editCategory = CategoryEdit(it) },
        onDelete = { deleteCategory = it },
    )
    FavoriteCategoryDialog(editCategory.takeIf { visible }, categories, onDismiss = { editCategory = null }) { old, name ->
        vm.updateFavorites { it.arrangement.saveCategory(old, name) }
        filter = name
        editCategory = null
    }
    RoundDialog(deleteCategory.takeIf { visible }, { deleteCategory = null },
        title = { strings.deleteFavoriteCategory }, summary = { strings.deleteFavoriteCategoryMessage(it) }, zIndex = 10f,
    ) { name ->
        DialogButtons(common.delete, {
            vm.updateFavorites { it.arrangement.deleteCategory(name) }
            if (filter == name) filter = ""
            deleteCategory = null
        }, cancel = common.cancel, onCancel = { deleteCategory = null }, danger = true)
    }
    RoundDialog(removeSeat.takeIf { visible }, { removeSeat = null },
        title = { strings.unfavoriteSeatDesc }, summary = { strings.removeFavoriteSeatMessage(it.seatId) },
    ) { seat ->
        DialogButtons(strings.unfavoriteSeatDesc, { vm.removeFavorite(seat); removeSeat = null },
            cancel = common.cancel, onCancel = { removeSeat = null }, danger = true)
    }
    RoundDialog(linkSeat.takeIf { visible }, { linkSeat = null },
        title = { strings.linkLegacySeat },
        summary = { strings.linkLegacySeatMessage(it.seat.seatId, it.location.label(strings)) },
    ) { link ->
        val sameArea = vm.selectedAreaCode == link.areaCode
        DialogButtons(common.confirm, {
            if (vm.selectedAreaCode == link.areaCode) vm.linkLegacy(link.seat)
            linkSeat = null
        }, cancel = common.cancel, onCancel = { linkSeat = null }, enabled = sameArea && vm.canLinkLegacy(link.seat))
    }
    ShortcutEditor(
        draft = shortlist.takeIf { visible },
        vm = vm,
        onDraft = { shortlist = it },
        onDismiss = { shortlist = null },
        onDone = { draft ->
            vm.updateFavorites { current ->
                current.arrangement.copy(shortcuts = draft.filter { it in current.keys && FavoriteSeat(it).areaCode != null })
            }
            shortlist = null
        },
    )
}

@Composable
private fun FavoriteSeatMenu(
    categories: List<String>,
    selected: String?,
    onCategory: (String?) -> Unit,
    onLink: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    val strings = LibraryStrings.current
    var expanded by remember { mutableStateOf(false) }
    GlassIconMenu(expanded, { expanded = it }, icon = {
        Icon(Icons.Default.MoreHoriz, strings.favoriteSeatActions)
    }) {
        if (onLink != null) option(strings.linkLegacySeat, onClick = onLink)
        if (categories.isNotEmpty()) submenu(strings.moveFavoriteSeat, summary = selected ?: strings.uncategorizedSeats) {
            option(strings.uncategorizedSeats, selected = selected == null) { onCategory(null) }
            categories.forEach { name -> option(name, selected = name == selected) { onCategory(name) } }
        }
        option(strings.unfavoriteSeatDesc, onClick = onRemove)
    }
}

@Composable
private fun FavoriteCategoriesSheet(
    show: Boolean,
    categories: List<String>,
    onDismiss: () -> Unit,
    onEdit: (String?) -> Unit,
    onDelete: (String) -> Unit,
) {
    val strings = LibraryStrings.current
    val common = CommonStrings.current
    RoundSheet(show, onDismiss, title = strings.editFavoriteCategories, halfFirst = false) {
        LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            item {
                ListRow(strings.newFavoriteCategory, leading = { Icon(Icons.Default.Add, null) }, onClick = { onEdit(null) })
            }
            items(categories, key = { it }) { name ->
                ListRow(name, trailing = {
                    AppIconButton(onClick = { onEdit(name) }) { Icon(Icons.Default.Edit, strings.renameFavoriteCategory) }
                    AppIconButton(onClick = { onDelete(name) }, danger = true) { Icon(Icons.Default.DeleteOutline, common.delete) }
                })
            }
        }
    }
}

@Composable
private fun FavoriteCategoryDialog(
    edit: CategoryEdit?,
    categories: List<String>,
    onDismiss: () -> Unit,
    onSave: (String?, String) -> Unit,
) {
    val strings = LibraryStrings.current
    val common = CommonStrings.current
    RoundDialog(edit, onDismiss,
        title = { if (it.oldName == null) strings.newFavoriteCategory else strings.renameFavoriteCategory },
        zIndex = 10f,
    ) { item ->
        var input by remember(item) { mutableStateOf(item.oldName.orEmpty()) }
        val name = input.trim()
        val duplicate = name != item.oldName && (name in categories || name == common.all || name == strings.uncategorizedSeats)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                value = input, onValueChange = { input = it }, modifier = Modifier.fillMaxWidth(),
                label = strings.favoriteCategoryName, singleLine = true,
                error = strings.favoriteCategoryExists.takeIf { duplicate },
            )
            DialogButtons(common.save, { onSave(item.oldName, name) }, cancel = common.cancel, onCancel = onDismiss,
                enabled = name.isNotEmpty() && !duplicate)
        }
    }
}

@Composable
private fun ShortcutEditor(
    draft: List<String>?,
    vm: LibraryViewModel,
    onDraft: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    onDone: (List<String>) -> Unit,
) {
    val strings = LibraryStrings.current
    val visible = LocalPageVisible.current.value
    var adding by remember(draft != null) { mutableStateOf(false) }
    val close = { if (adding) adding = false else onDismiss() }
    BackHandler(enabled = visible && draft != null && adding) { adding = false }
    RoundSheet(
        show = draft != null,
        onDismissRequest = close,
        title = if (adding) strings.addFavoriteShortcut else strings.editShortcutSeats,
        halfFirst = false,
    ) {
        val order = draft.orEmpty()
        val availableSeats = if (adding) {
            vm.savedFavorites.seats.filter { it.areaCode != null && it.key !in order }
        } else order.map(::FavoriteSeat)
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(availableSeats, key = { it.key }) { seat ->
                    val note = vm.favoriteNote(seat, strings)
                    if (adding) {
                        ListRow(strings.favoriteSeatNumber(seat.seatId), note = note, leading = { Icon(Icons.Default.Add, null) },
                            onClick = { onDraft(order + seat.key); adding = false })
                    } else {
                        val index = order.indexOf(seat.key)
                        ShortcutSortRow(
                            seat, note,
                            canMoveUp = index > 0,
                            canMoveDown = index < order.lastIndex,
                            onMove = { delta ->
                                val next = (index + delta).coerceIn(0, order.lastIndex)
                                if (next != index) onDraft(order.toMutableList().apply { add(next, removeAt(index)) })
                            },
                            onRemove = { onDraft(order - seat.key) },
                        )
                    }
                }
                if (adding && availableSeats.isEmpty()) item {
                    Text(strings.noSeatsForShortcut, Modifier.padding(16.dp), color = DzhzTheme.colors.muted)
                }
                if (!adding) item {
                    ListRow(strings.addFavoriteShortcut, leading = { Icon(Icons.Default.Add, null) }, onClick = { adding = true })
                }
            }
            if (!adding) PillButton(strings.finishShortcutEditing, { onDone(order) }, Modifier.fillMaxWidth(), primary = true)
            else TextLink(CommonStrings.current.cancel, { adding = false }, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun ShortcutSortRow(
    seat: FavoriteSeat,
    note: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    val strings = LibraryStrings.current
    val pointer = LocalInputProfile.current.isPointer
    var height by remember { mutableIntStateOf(0) }
    val move by rememberUpdatedState(onMove)
    val moveUp by rememberUpdatedState(canMoveUp)
    val moveDown by rememberUpdatedState(canMoveDown)
    ListRow(
        strings.favoriteSeatNumber(seat.seatId),
        modifier = Modifier.onSizeChanged { height = it.height },
        note = note,
        leading = {
            Box(
                Modifier.size(44.dp).semantics {
                    customActions = buildList {
                        if (canMoveUp) add(CustomAccessibilityAction(strings.moveShortcutUp) { onMove(-1); true })
                        if (canMoveDown) add(CustomAccessibilityAction(strings.moveShortcutDown) { onMove(1); true })
                    }
                }.pointerInput(pointer, seat.key) {
                    var distance = 0f
                    detectReorderDragGestures(
                        pointer = pointer,
                        onDragStart = { distance = 0f },
                        onDragEnd = { distance = 0f },
                        onDragCancel = { distance = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            if (height > 0) {
                                distance += amount.y
                                val step = height * 0.65f
                                if (distance >= step && moveDown) {
                                    move(1)
                                    distance -= step
                                } else if (distance <= -step && moveUp) {
                                    move(-1)
                                    distance += step
                                } else if ((distance > 0 && !moveDown) || (distance < 0 && !moveUp)) {
                                    distance = 0f
                                }
                            }
                        },
                    )
                },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.DragHandle, strings.reorderShortcuts) }
        },
        trailing = {
            AppIconButton(onRemove) { Icon(Icons.Default.RemoveCircleOutline, strings.removeFavoriteShortcut) }
        },
    )
}

@Composable
internal fun FavoriteCampusDialog(
    seat: FavoriteSeat?,
    vm: LibraryViewModel,
    onDismiss: () -> Unit,
    onConfirm: (FavoriteSeat) -> Unit,
) {
    val strings = LibraryStrings.current
    val common = CommonStrings.current
    RoundDialog(seat, onDismiss,
        title = { strings.switchCampusForFavorite },
        summary = { strings.switchCampusForFavoriteMessage(vm.favoriteNote(it, strings)) },
    ) { shown ->
        DialogButtons(common.confirm, { onConfirm(shown) }, cancel = common.cancel, onCancel = onDismiss)
    }
}

private fun LibraryViewModel.favoriteNote(
    seat: FavoriteSeat,
    strings: LibraryStringsTable,
    includeCurrentCampus: Boolean = true,
): String {
    val location = favoriteLocation(seat) ?: return strings.legacyFavoriteLocation
    val campus = LibraryCampus.byId(location.campusId)
    return location.label(strings, includeCampus = includeCurrentCampus || campus != this.campus)
}

private fun FavoriteLocation.label(strings: LibraryStringsTable, includeCampus: Boolean = true): String {
    val campus = LibraryCampus.byId(campusId)
    val floor = floorCode.takeIf { it.isNotEmpty() }?.let { campus?.localizedFloorLabel(it, strings) }
    return listOfNotNull(campus?.localizedName(strings)?.takeIf { includeCampus }, floor?.takeIf { it != areaName }, areaName)
        .joinToString(" · ")
}
