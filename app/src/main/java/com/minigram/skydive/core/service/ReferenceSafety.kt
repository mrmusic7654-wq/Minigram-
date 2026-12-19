package com.minigram.skydive.core.service

/** Conservative check against the snapshot the model actually saw, not a prior refresh. */
internal object ReferenceSafety {
    fun matches(
        oldLabel: String,
        freshLabel: String?,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        freshCenterX: Int,
        freshCenterY: Int,
    ): Boolean = freshLabel != null && oldLabel == freshLabel &&
        freshCenterX in left until right && freshCenterY in top until bottom

    fun validCoordinate(value: Float): Boolean = value.isFinite() && value in 0f..1f
}
