package com.xjtu.toolbox.growth

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.AppCardColor
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 与移动交大保持同样的卡片、宫格尺寸和文字层级。 */
@Composable
internal fun GrowthServiceSection(title: String, count: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(AppCardColor)
        .padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 6.dp)) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text("$count", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
internal fun GrowthServiceGrid(
    applications: List<GrowthApplication>, favorites: Set<String>,
    onOpen: (GrowthApplication) -> Unit, onFavorite: (GrowthApplication) -> Unit,
    favoriteEnabled: Boolean = true,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / 84.dp).toInt().coerceIn(4, 8)
        Column {
            applications.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { app ->
                        GrowthServiceTile(app, app.id in favorites, Modifier.weight(1f), { onOpen(app) }, { onFavorite(app) }, favoriteEnabled)
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GrowthServiceTile(
    app: GrowthApplication, favorite: Boolean, modifier: Modifier, onOpen: () -> Unit, onFavorite: () -> Unit,
    favoriteEnabled: Boolean,
) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).combinedClickable(onClickLabel = "打开${app.title}",
        onLongClickLabel = if (favorite) "取消收藏${app.title}" else "收藏${app.title}",
        onLongClick = onFavorite.takeIf { favoriteEnabled }, onClick = onOpen).padding(horizontal = 2.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            GrowthServiceIcon(app)
            if (favorite) {
                Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(18.dp).clip(CircleShape)
                    .background(MiuixTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Star, "已收藏", Modifier.size(12.dp), tint = MiuixTheme.colorScheme.onPrimary)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(app.title, style = MiuixTheme.textStyles.footnote1, textAlign = TextAlign.Center, minLines = 2, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun GrowthServiceIcon(app: GrowthApplication) {
    val color = when (growthServiceCategory(app.serviceKey)) {
        GrowthServiceCategory.AFFAIRS -> Color(0xFF346CC5)
        GrowthServiceCategory.SUPPORT -> Color(0xFFB87C25)
        GrowthServiceCategory.LEARNING -> Color(0xFF288577)
        GrowthServiceCategory.GROWTH -> Color(0xFF7860B4)
        GrowthServiceCategory.WELLBEING -> Color(0xFFBE6081)
        GrowthServiceCategory.OTHER -> Color(0xFF66788F)
    }
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(growthServiceIcon(app.serviceKey), null, Modifier.size(27.dp), tint = color)
    }
}

private fun growthServiceIcon(key: String?): ImageVector = when (key) {
    "jbxxapp" -> Icons.Outlined.Badge
    "jjrlfxapp" -> Icons.Outlined.CalendarMonth
    "xwzsappxjtu" -> Icons.Outlined.MeetingRoom
    "publicspace" -> Icons.Outlined.Apartment
    "jxjapp" -> Icons.Outlined.EmojiEvents
    "rychapp" -> Icons.Outlined.WorkspacePremium
    "zxj" -> Icons.Outlined.School
    "knsapp" -> Icons.Outlined.VolunteerActivism
    "knbzapp" -> Icons.Outlined.Support
    "zxdkapp" -> Icons.Outlined.AccountBalance
    "qgzxapp" -> Icons.Outlined.WorkOutline
    "lstdapp" -> Icons.AutoMirrored.Outlined.Login
    "zzffglappxjtu" -> Icons.Outlined.Payments
    "xgdslxapp" -> Icons.Outlined.SupervisorAccount
    "kwxfappxjtu" -> Icons.Outlined.AutoStories
    "zxktappxjtu" -> Icons.Outlined.PlayCircleOutline
    "zxksappxjtu" -> Icons.Outlined.Quiz
    "sjcjyqapp" -> Icons.Outlined.AutoAwesome
    "xsczdaappxjtu" -> Icons.Outlined.FolderOpen
    "xgwjdcapp" -> Icons.AutoMirrored.Outlined.Assignment
    "fdykhapp" -> Icons.Outlined.RateReview
    "xlzxapp" -> Icons.Outlined.Psychology
    "xlpcapp" -> Icons.Outlined.FavoriteBorder
    else -> Icons.Outlined.Apps
}
