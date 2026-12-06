package com.xjtu.toolbox.attendance

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.error.SessionExpiredFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AttendanceUiState(
    val studentName: String = "",
    val terms: List<TermInfo> = emptyList(),
    val termBh: String = "",
    val records: List<AttendanceWaterRecord> = emptyList(),
    val streams: List<AttendanceStream> = emptyList(),
    val stats: List<CourseAttendanceStat> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
) {
    val hasData get() = records.isNotEmpty()
}

sealed interface AttendanceEvent {
    data object AuthExpired : AttendanceEvent
    data class Message(val text: String) : AttendanceEvent
}

/** 考勤（`kq.xjtu.edu.cn`）：姓名 / 学期 / 流水 / 打卡流水 / 统计五件事的编排。 */
class AttendanceViewModel(
    private val source: AttendanceSource,
    private val saved: SavedStateHandle,
) : ViewModel() {

    private val mutable = MutableStateFlow(AttendanceUiState(termBh = saved[TERM_KEY] ?: ""))
    val state = mutable.asStateFlow()
    private val eventChannel = Channel<AttendanceEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()
    private var loadJob: Job? = null

    init { load() }

    fun selectTerm(bh: String) {
        saved[TERM_KEY] = bh
        mutable.update { it.copy(termBh = bh) }
        load()
    }

    fun load(fromPull: Boolean = false) {
        loadJob?.cancel()
        mutable.update { if (fromPull) it.copy(refreshing = true, error = null) else it.copy(loading = true, error = null) }
        val requested = mutable.value.termBh
        loadJob = viewModelScope.launch {
            try {
                val next = fetch(requested)
                saved[TERM_KEY] = next.termBh
                mutable.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is SessionExpiredFailure) eventChannel.send(AttendanceEvent.AuthExpired)
                else mutable.update { it.copy(error = FriendlyError.of(e, "加载考勤")) }
            } finally {
                mutable.update { it.copy(loading = false, refreshing = false) }
            }
        }
    }

    private suspend fun fetch(requestedBh: String): AttendanceUiState {
        val name = source.getStudentInfo()["name"] as? String ?: ""
        val terms = source.getTermList()
        val bh = requestedBh.ifBlank { source.getTermBh() }
        val term = terms.firstOrNull { it.bh == bh }
        val records = source.getWaterRecords(bh, term?.startDate.orEmpty(), term?.endDate.orEmpty())
        // 统计按整学期记录算；首页接口只有本周，会漏掉前几周的缺勤（#134）
        val stats = source.computeCourseStatsFromRecords(records)
        // 打卡流水只是原始刷卡数据，拉不到不影响其它栏
        val streams = try {
            source.getStreams(term?.startDate.orEmpty(), term?.endDate.orEmpty())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is SessionExpiredFailure) throw e
            emptyList()
        }
        return AttendanceUiState(
            studentName = name,
            terms = terms,
            termBh = bh,
            records = records,
            streams = streams,
            stats = stats,
        )
    }

    private companion object {
        const val TERM_KEY = "termBh"
    }
}