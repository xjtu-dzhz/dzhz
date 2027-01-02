package com.xjtu.toolbox.web

import io.ktor.client.HttpClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.judge.CampusJudgeApi
import com.xjtu.toolbox.judge.CampusQuestionnaire
import com.xjtu.toolbox.judge.JudgeListScreen
import com.xjtu.toolbox.judge.JudgeViewModel
import com.xjtu.toolbox.web.l10n.WebStrings

/** 学生评教（Web 端入口）。 */
@Composable
fun WebJudgeScreen(client: HttpClient, onBack: () -> Unit) {
    val source = remember(client) { CampusJudgeApi(client, API_BASE) }
    val vm: JudgeViewModel<CampusQuestionnaire> = viewModel { JudgeViewModel(source) }
    val strings = WebStrings.current
    JudgeListScreen(strings.judgeTitle, vm, onBack)
}
