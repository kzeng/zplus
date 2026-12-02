package com.kzeng.zplus.ui.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kzeng.zplus.R

@Composable
fun ChannelLogo(
    logoUrl: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    maxWidth: androidx.compose.ui.unit.Dp = 34.dp,
    maxHeight: androidx.compose.ui.unit.Dp = 18.dp
) {
    val placeholder = painterResource(R.drawable.channel_logo_placeholder)
    val imageModifier = modifier.heightIn(max = maxHeight).widthIn(max = maxWidth)
    if (logoUrl.isNotBlank()) {
        val context = LocalContext.current
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(logoUrl)
                .crossfade(true)
                .memoryCacheKey(logoUrl)
                .diskCacheKey(logoUrl)
                .build(),
            contentDescription = contentDescription,
            modifier = imageModifier,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            placeholder = placeholder,
            error = placeholder
        )
    } else {
        Image(
            painter = placeholder,
            contentDescription = contentDescription,
            modifier = imageModifier,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart
        )
    }
}
