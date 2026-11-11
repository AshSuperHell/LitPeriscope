package com.luolit.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 悬浮 dock 压住内容的高度。
 *
 * 胶囊样式不再占用底栏位置（否则它背后会留下一条通栏底板），代价是内容会一直画到
 * 屏幕底部。列表要把这段高度加进自己的底部内边距，最后一张卡片才滚得出来。
 * 经典样式是通栏底栏、自己占位，这里给 0。
 */
val LocalDockSpace = staticCompositionLocalOf<Dp> { 0.dp }

/**
 * 五个页面之间的跳转执行者。
 *
 * 为什么需要它：点 dock 若只写路由、再由「路由 → 翻页」的副作用去动分页，这一跳要等
 * 一次重组加上副作用调度（实测点击后约 50ms 画面才开始动，主观上就是「点下去先愣一下」）。
 * 这里让点击直接开动画，路由只作镜像同步，同一帧就开始滑。
 *
 * [animatingTo] 同时兼作「这次翻页由程序发起」的标记：
 *  - 翻页途中的停稳回调不该被当成用户手势再写一次路由；
 *  - 路由驱动的副作用不该对同一个目标重复开一次动画。
 */
class PagerNav {
    private var animatingTo = -1

    /** 是否有程序发起的翻页动画正在跑。 */
    val programmatic: Boolean get() = animatingTo >= 0

    /** 点击入口：立即开动画，不等重组。 */
    fun launch(scope: CoroutineScope, pager: PagerState, target: Int) {
        if (begin(pager, target)) scope.launch { glide(pager, target) }
    }

    /** 副作用入口：同一目标已在滑就直接返回，不和点击抢。 */
    suspend fun run(pager: PagerState, target: Int) {
        if (begin(pager, target)) glide(pager, target)
    }

    private fun begin(pager: PagerState, target: Int): Boolean {
        if (target == pager.currentPage || target == animatingTo) return false
        animatingTo = target
        return true
    }

    /**
     * 滑到 [target]。
     *
     * **一路滑过去，不再「先瞬移到目标前一页」**。旧实现为了让跨页跳转别把中间几页
     * 连着掠过，先 `scrollToPage(target ∓ 1)` 再滑最后一段 —— 代价是点击当场画面
     * 先闪到另一页（概览点「设置」，第一帧变成「考试」），然后才往目标滑。那一下
     * 内容凭空跳位，比多看两页像卡顿得多，用户的原话就是「点了会卡一下」。
     *
     * 时长按距离递增并压住上限：一步 175ms 左右，跨四页也不超过 300ms，滑得再远
     * 也不至于让人等。缓动曲线前段快、后段收，点下去几乎立刻起步、末尾轻轻停住 ——
     * 均速的「快出慢入」在前 50ms 几乎不动，正好像点坏了。
     */
    private suspend fun glide(pager: PagerState, target: Int) {
        try {
            val distance = abs(pager.currentPage - target)
            pager.animateScrollToPage(
                page = target,
                animationSpec = tween(durationMillis = durationFor(distance), easing = GlideEasing),
            )
        } finally {
            // 连点时后一次动画会抢占前一次（同一把滚动锁），被取消的那次不能把
            // 新动画的标记清掉，否则路由侧的收集器会以为没人动、再补一次动画。
            if (animatingTo == target) animatingTo = -1
        }
    }

    private companion object {
        fun durationFor(distance: Int): Int = (175 + 40 * distance).coerceAtMost(300)

        /** 起步就有速度、末段收住，和手指甩动的手感一致。 */
        val GlideEasing = CubicBezierEasing(0.15f, 0.5f, 0.1f, 1f)
    }
}
