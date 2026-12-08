package com.openless.app

import android.view.View
import android.view.ViewGroup

/** Explicit panel/header identities, independent of speech draft and raised-host wrappers. */
internal class ImePanelMotion(private val panel: View, private val header: View?) {
    fun targets(): List<View> {
        fun collect(view: View): List<View> {
            if (view === header) return emptyList()
            if (header != null && view is ViewGroup) {
                val children = (0 until view.childCount).map(view::getChildAt)
                if (children.any { contains(it, header) }) return children.flatMap(::collect)
            }
            return listOf(view)
        }
        return collect(panel)
    }
    private fun contains(view: View, target: View): Boolean = view === target ||
        view is ViewGroup && (0 until view.childCount).any { contains(view.getChildAt(it), target) }
    fun slide(offset: Float) {
        targets().forEach { child ->
            child.animate().cancel()
            child.translationX = if (android.animation.ValueAnimator.areAnimatorsEnabled()) offset else 0f
            if (child.translationX != 0f) child.animate().translationX(0f).setDuration(180L)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }
}
