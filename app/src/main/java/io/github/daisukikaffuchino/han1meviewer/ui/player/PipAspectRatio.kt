package io.github.daisukikaffuchino.han1meviewer.ui.player

/**
 * 将视频宽高比钳制到 Android PiP 允许的合法区间（`[1/2.39, 2.39/1]`）内，
 * 避免超宽或超长竖屏视频触发 `PictureInPictureParams.Builder.setAspectRatio` 抛出 `IllegalArgumentException`。
 */
internal fun computePipAspectRatio(videoWidth: Int, videoHeight: Int): Pair<Int, Int> {
    if (videoWidth <= 0 || videoHeight <= 0) {
        return DEFAULT_PIP_WIDTH to DEFAULT_PIP_HEIGHT
    }
    val ratio = videoWidth.toDouble() / videoHeight.toDouble()
    return when {
        ratio < MIN_PIP_RATIO -> MIN_PIP_NUMERATOR to MIN_PIP_DENOMINATOR
        ratio > MAX_PIP_RATIO -> MAX_PIP_NUMERATOR to MAX_PIP_DENOMINATOR
        else -> videoWidth to videoHeight
    }
}

private const val DEFAULT_PIP_WIDTH = 16
private const val DEFAULT_PIP_HEIGHT = 9
private const val MIN_PIP_NUMERATOR = 100
private const val MIN_PIP_DENOMINATOR = 238
private const val MAX_PIP_NUMERATOR = 238
private const val MAX_PIP_DENOMINATOR = 100
private const val MIN_PIP_RATIO = MIN_PIP_NUMERATOR.toDouble() / MIN_PIP_DENOMINATOR.toDouble()
private const val MAX_PIP_RATIO = MAX_PIP_NUMERATOR.toDouble() / MAX_PIP_DENOMINATOR.toDouble()
