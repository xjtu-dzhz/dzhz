package com.xjtu.toolbox.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.xjtu.toolbox.platform.CodeMatrix
import io.github.dzhz.ui.media.CodeDots
import io.github.dzhz.ui.media.CodePicture

/** 把一个 [CodeMatrix] 交给组件库的 [CodePicture] 画。 */
@Composable
fun CodeMatrixView(
    matrix: CodeMatrix?,
    quietZoneModules: Int,
    modifier: Modifier,
) {
    if (matrix == null) return
    CodePicture(remember(matrix) { CodeDots(matrix.width, matrix.height) { x, y -> matrix[x, y] } }, modifier, quietZoneModules)
}
