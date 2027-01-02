package com.xjtu.toolbox.plugin

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import io.github.dzhz.ui.media.PictureBox
import io.github.dzhz.ui.media.PictureState

/** 插件给的网络图：没来时是一块呼吸的底色，没拿到是一颗断图标。 */
internal val pluginImageSource: PluginImageSource? = PluginImageSource { url, modifier ->
    var state by remember(url) { mutableStateOf(PictureState.Loading) }
    PictureBox(state, modifier) {
        AsyncImage(
            model = url,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onState = {
                state = when (it) {
                    is AsyncImagePainter.State.Success -> PictureState.Ready
                    is AsyncImagePainter.State.Error -> PictureState.Failed
                    else -> PictureState.Loading
                }
            },
        )
    }
}
