package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.net.Uri
import android.os.SystemClock
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayCircle
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.IOException

internal class GrowthLearningViewModel(val api: GrowthLearningApi, private val courseId: String) : GrowthPageViewModel("学校课程服务暂不可用") {
    var course by mutableStateOf<GrowthClassroomCourse?>(null); private set
    var video by mutableStateOf<GrowthClassroomVideo?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null)
    var uncertain by mutableStateOf(false); private set
    var attachments by mutableStateOf<List<GrowthAttachment>>(emptyList()); private set
    private var recording: Job? = null
    private var recorded = 0.0
    private var pendingSeconds = 0.0
    /** 本章已上报或待上报的最大进度。播放器重建（改字号、重进子页）时从这里接着算，不退回进入章节时的值。 */
    val watchedSeconds get() = maxOf(recorded, pendingSeconds)
    /** 最近一次播放到的位置（秒），重建后续播用。 */
    var position = 0.0
    init { load() }
    fun load() {
        if (busy) return
        viewModelScope.launch { busy = true; error = null
            try { course = api.course(courseId); attachments = api.files.attachments(checkNotNull(course).details["XXZL"].growthText()); uncertain = false }
            catch (e: Exception) { error = failure(e) }
            finally { busy = false }
        }
    }
    fun play(id: String) {
        if (busy || uncertain) return
        val current = course ?: return
        viewModelScope.launch { busy = true; error = null
            try {
                video = api.chapter(current, id)
                recorded = checkNotNull(video).maximumWatchedSeconds
                pendingSeconds = recorded; position = recorded
            }
            catch (e: Exception) { error = failure(e) }
            finally { busy = false }
        }
    }
    fun progress(current: GrowthClassroomVideo, seconds: Double) {
        if (busy || video != current || uncertain || !current.record || seconds <= maxOf(recorded, pendingSeconds)) return
        // 保留当前视频的最大待提交进度，避免进行中的请求丢弃后台结算（ON_STOP）进度；同一时间只跑一个请求。
        pendingSeconds = seconds
        if (recording?.isActive == true) return
        recording = viewModelScope.launch {
            while (!uncertain && video == current && pendingSeconds > recorded) {
                val target = pendingSeconds
                try {
                    api.record(current, target)
                    if (video == current) recorded = maxOf(recorded, target)
                } catch (e: Exception) {
                    uncertain = true
                    notice = "学校尚未确认学习进度，已暂停播放。请返回课程刷新核实后继续。${failure(e)}"
                    break
                }
            }
        }
    }
    fun closeVideo(seconds: Double) {
        val current = video ?: return
        if (busy) return
        viewModelScope.launch { busy = true
            try {
                recording?.join()
                if (!uncertain && current.record && seconds > recorded) { api.record(current, seconds); recorded = seconds }
            } catch (e: Exception) { uncertain = true; notice = "最后一段学习进度未确认，请刷新课程核实。${failure(e)}" }
            finally { video = null; busy = false }
            if (!uncertain) load()
        }
    }
}

private fun learningText(value: String) = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthLearningScreen(api: GrowthLearningApi, item: GrowthBusinessItem, instanceKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit, onExamination: () -> Unit) {
    val vm: GrowthLearningViewModel = viewModel(key = "learning_$instanceKey") { GrowthLearningViewModel(api, item.raw["KCDM"].growthText()) }
    GrowthAuthWatch(vm, onBack)
    val current = vm.video
    if (current != null) {
        GrowthClassroomPlayer(api, current, vm.watchedSeconds, vm.position, vm.uncertain || vm.busy, vm.notice, vm::progress, { vm.position = it }, vm::closeVideo)
        return
    }
    GrowthListPage(learningText(item.title), onBack, vm.busy && vm.course != null, vm::load) {
        vm.error?.let { item { GrowthErrorCard(it, vm::load) } }
        if (vm.uncertain) item { GrowthActionGroup {
            GrowthStatus("学习进度待核实", vm.notice ?: "学校尚未确认上次的学习进度，刷新核实后才能继续学习。", true)
            TextButton(text = "刷新核实", onClick = vm::load, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
        } } else vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
        if (vm.busy && vm.course == null) item { SkeletonList(rows = 3, rowHeight = 100.dp) }
        vm.course?.let { course ->
            item { GrowthSection("课程信息") {
                GrowthFields(listOf("KCMC" to "课程名称", "XXJD_DISPLAY" to "学习状态", "KSSJ" to "开始时间", "JSSJ" to "结束时间", "KCJS" to "课程介绍", "XSXZ" to "学生须知")
                    .mapNotNull { (key, label) -> course.details[key].growthText().takeIf(String::isNotBlank)?.let { label to learningText(it) } } +
                    listOfNotNull(("进度说明" to "课程未开始或已结束时，学校不再记录新的学习进度。").takeIf { course.details["KCZT"].growthText() in setOf("0", "2") }))
            } }
            if (vm.attachments.isNotEmpty()) item { GrowthSection("学习资料") { vm.attachments.forEach { file -> ArrowPreference(title = file.name, onClick = { onOpenWeb(file.url) }) } } }
            items(course.chapters, key = { it["ZJDM"].growthText() }) { chapter ->
                SecondaryEntry(Icons.Outlined.PlayCircle, MiuixTheme.colorScheme.primary, learningText(chapter["ZJMC"].growthText()).ifBlank { "课程章节" },
                    listOf("WCSC" to "已学", "SC" to "共").mapNotNull { (key, caption) -> chapter[key].growthText().takeIf(String::isNotBlank)?.let { "$caption $it 分钟" } }.joinToString(" · "),
                    status = chapter["XXJD_DISPLAY"].growthText().ifBlank { null },
                    onClick = { if (!vm.busy && !vm.uncertain) vm.play(chapter["ZJDM"].growthText()) })
            }
            item { TextButton(text = "进入在线考试服务", onClick = onExamination, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
        }
    }
}

/** 视频按 Range 流式读取，凭据留在成长系统会话内，不写入播放器 URL、日志或外部请求头。 */
@androidx.annotation.OptIn(UnstableApi::class)
private class GrowthVideoDataSource(private val api: GrowthLearningApi, private val video: GrowthClassroomVideo) : BaseDataSource(true) {
    private var source: GrowthMediaInput? = null
    private var opened = false
    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        require(dataSpec.uri.toString() == "growth://current-video")
        source = runBlocking { api.open(video, dataSpec.position, dataSpec.length) }
        opened = true; transferStarted(dataSpec)
        return checkNotNull(source).length.takeIf { it >= 0 } ?: C.LENGTH_UNSET.toLong()
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val count = source?.stream?.read(buffer, offset, length) ?: throw IOException("视频连接已关闭")
        if (count > 0) bytesTransferred(count)
        return count
    }
    override fun getUri(): Uri? = if (opened) Uri.parse("growth://current-video") else null
    override fun close() { try { source?.close() } finally { source = null; if (opened) { opened = false; transferEnded() } } }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun GrowthClassroomPlayer(api: GrowthLearningApi, video: GrowthClassroomVideo, resume: Double, start: Double, blocked: Boolean, notice: String?,
    onProgress: (GrowthClassroomVideo, Double) -> Unit, onPosition: (Double) -> Unit, onBack: (Double) -> Unit) {
    val context = LocalContext.current; val lifecycle = LocalLifecycleOwner.current
    // 已看进度和续播位置都从 ViewModel 取：播放器重建后不回退，看过的部分也不会被防快进挡住
    var watched by remember(video) { mutableDoubleStateOf(maxOf(resume, video.maximumWatchedSeconds)) }
    var playbackError by remember(video) { mutableStateOf<String?>(null) }
    val progress = remember(video) { GrowthPlaybackProgress(watched, video.totalSeconds) }
    val latestProgress by rememberUpdatedState(onProgress)
    val latestPosition by rememberUpdatedState(onPosition)
    val latestBlocked by rememberUpdatedState(blocked)
    val player = remember(video) { ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { GrowthVideoDataSource(api, video) })).build().apply {
        setMediaItem(MediaItem.fromUri("growth://current-video")); prepare(); seekTo((start.coerceIn(0.0, watched) * 1000).toLong()); playWhenReady = false
    } }
    fun settle() { watched = progress.sample(player.currentPosition, SystemClock.elapsedRealtime(), player.isPlaying); latestPosition(player.currentPosition / 1000.0) }
    fun back() { settle(); player.pause(); onBack(watched.coerceAtMost(video.totalSeconds)) }
    BackHandler { back() }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val now = SystemClock.elapsedRealtime()
                if (isPlaying) progress.resume(player.currentPosition, now)
                else watched = progress.sample(player.currentPosition, now, false)
                if (isPlaying && latestBlocked) player.pause()
            }
            override fun onPlayerError(error: PlaybackException) { playbackError = "视频播放失败，请返回课程刷新后重试。" }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                progress.discontinuity(oldPosition.positionMs, newPosition.positionMs, SystemClock.elapsedRealtime(), player.isPlaying)
                if (video.record && reason == Player.DISCONTINUITY_REASON_SEEK && newPosition.positionMs > (watched * 1000).toLong()) player.seekTo((watched * 1000).toLong())
            }
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                if (video.record && playbackParameters.speed != 1f) player.setPlaybackSpeed(1f)
            }
        }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) { settle(); player.pause(); latestProgress(video, watched.coerceAtMost(video.totalSeconds)) } }
        player.addListener(listener); lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer); player.removeListener(listener); player.release() }
    }
    LaunchedEffect(blocked) { if (blocked) player.pause() }
    LaunchedEffect(player) {
        var saved = watched
        while (true) {
            delay(500)
            if (video.record) {
                settle()
                if (watched - saved >= 5 || player.playbackState == Player.STATE_ENDED) { latestProgress(video, watched); saved = watched }
            }
        }
    }
    val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior()
    AppPageScaffold(topBar = { GlassTopAppBar("在线学习", glass, scroll, ::back) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AndroidView(factory = { PlayerView(it).apply { this.player = player; setShowFastForwardButton(!video.record); setShowNextButton(false); setShowPreviousButton(false) } },
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f), update = { it.player = player; it.useController = !blocked })
            GrowthStatus(if (video.record) "按实际播放保存学习进度" else "当前观看不记录新进度", if (video.record) "点击播放开始学习。可回看已观看部分，不能跳过尚未观看的内容。离开或切到后台会暂停。" else "该章节已完成，或课程尚未开始/已经结束。")
            (playbackError ?: notice)?.let { GrowthStatus("播放提示", it, true) }
            TextButton(text = "暂停并返回课程", onClick = ::back, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
        }
    }
}
