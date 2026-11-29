<script setup>
import { computed, onMounted } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'
import Switch from '../../components/Switch.vue'

/**
 * 提醒与后台保活：
 *  - 课前 15 分钟提醒（课程名 + 上课时间 + 地点）
 *  - 寝室电费低于 10 度通知提醒
 *  - 统一身份定期后台保活探针（JobScheduler 每 15 分钟探活，维持 30 分钟子站窗口）
 *  - 系统权限与后台运行机制自检（通知、忽略电池优化、精确闹钟、调度状态）
 */
const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
})
const emit = defineEmits(['close', 'action'])

const notify = computed(() => props.data.notify || {})

function formatAt(ts) {
  if (!ts) return '尚未执行'
  const d = new Date(ts)
  const p = (n) => String(n).padStart(2, '0')
  return `${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

const probeTimeText = computed(() => formatAt(notify.value.keepAliveLastAt))

onMounted(() => emit('action', 'health-refresh'))
</script>

<template>
  <DetailPage title="提醒与后台保活" @close="$emit('close')">
    <!-- 通知提醒 -->
    <div class="group-label">本地通知提醒</div>
    <section class="card raised">
      <div class="row between" style="gap: 12px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">课前 15 分钟提醒</div>
          <div class="lesson-meta" style="margin-top: 3px">
            按当前课表在每节课开始前 15 分钟推送课程名称与地点
          </div>
        </div>
        <Switch
          :on="!!notify.classReminderOn"
          @toggle="$emit('action', 'class-reminder', !notify.classReminderOn)"
        />
      </div>

      <div class="divider" />

      <div class="row between" style="gap: 12px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">电费低于 10 度提醒</div>
          <div class="lesson-meta" style="margin-top: 3px">
            电量低于 10 度时概览电费卡片变红并推送充值提醒（12 小时内不重复刷屏）
          </div>
        </div>
        <Switch
          :on="!!notify.powerLowAlertOn"
          @toggle="$emit('action', 'power-low-alert', !notify.powerLowAlertOn)"
        />
      </div>
    </section>

    <!-- 统一身份后台保活探针 -->
    <div class="group-label">统一身份后台保活探针（实验）</div>
    <section class="card raised">
      <div class="row between" style="gap: 12px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">定期后台保活探针</div>
          <div class="lesson-meta" style="margin-top: 3px">
            每 15 分钟轻量探活校园卡与电费会话，尽量延长 30 分钟子站窗口；TGC 有效期内自动无感续签
          </div>
        </div>
        <Switch
          :on="!!notify.keepAliveOn"
          @toggle="$emit('action', 'keep-alive', !notify.keepAliveOn)"
        />
      </div>

      <div class="divider" />

      <div class="row between status-row">
        <span class="lesson-name">系统调度队列</span>
        <span class="status-line" :class="notify.keepAliveScheduled ? 'ok' : 'muted'">
          {{ notify.keepAliveScheduled ? '已排程（约 15 分钟/次）' : notify.keepAliveOn ? '未检测到排程' : '未开启' }}
        </span>
      </div>

      <div class="row between status-row">
        <span class="lesson-name">最近探针时间</span>
        <span class="cap-3">{{ probeTimeText }}</span>
      </div>

      <div v-if="notify.keepAliveLastSummary" class="cap-3" style="margin-top: 4px; line-height: 1.5">
        最近结果：{{ notify.keepAliveLastSummary }}
      </div>

      <div class="row" style="margin-top: 12px; gap: 10px; flex-wrap: wrap">
        <button
          v-ripple
          type="button"
          class="btn primary press"
          style="height: 34px"
          :disabled="!!notify.probeBusy"
          @click="$emit('action', 'keep-alive-now')"
        >
          <Icon name="refresh" :size="15" :class="{ spin: !!notify.probeBusy }" />
          {{ notify.probeBusy ? '正在探测…' : '立即探测一次' }}
        </button>
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 34px"
          @click="$emit('action', 'health-refresh')"
        >
          刷新检查状态
        </button>
      </div>
    </section>

    <!-- 权限与后台机制自检 -->
    <div class="group-label">权限与后台机制检查</div>
    <section class="card raised">
      <div class="row between" style="gap: 10px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">通知权限</div>
          <div class="lesson-meta" style="margin-top: 2px">课前提醒与电费告警需要通知权限</div>
        </div>
        <span class="status-line" :class="notify.notificationsAllowed ? 'ok' : 'bad'">
          {{ notify.notificationsAllowed ? '已开启' : '未开启' }}
        </span>
        <button
          v-if="!notify.notificationsAllowed"
          v-ripple
          type="button"
          class="btn primary press"
          style="height: 30px; padding: 0 12px; font-size: var(--t-xs)"
          @click="$emit('action', 'req-notify-perm')"
        >
          去开启
        </button>
      </div>

      <div class="divider" />

      <div class="row between" style="gap: 10px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">忽略电池优化</div>
          <div class="lesson-meta" style="margin-top: 2px">防止熄屏休眠时冻结后台探针与定时任务</div>
        </div>
        <span class="status-line" :class="notify.ignoringBatteryOptimizations ? 'ok' : 'bad'">
          {{ notify.ignoringBatteryOptimizations ? '已忽略' : '受限制' }}
        </span>
        <button
          v-if="!notify.ignoringBatteryOptimizations"
          v-ripple
          type="button"
          class="btn primary press"
          style="height: 30px; padding: 0 12px; font-size: var(--t-xs)"
          @click="$emit('action', 'req-battery-opt')"
        >
          一键申请
        </button>
      </div>

      <div class="divider" />

      <div class="row between" style="gap: 10px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">精确闹钟权限</div>
          <div class="lesson-meta" style="margin-top: 2px">保证课前 15 分钟通知按时送达</div>
        </div>
        <span class="status-line" :class="notify.exactAlarmAllowed ? 'ok' : 'bad'">
          {{ notify.exactAlarmAllowed ? '已允许' : '未允许' }}
        </span>
        <button
          v-if="!notify.exactAlarmAllowed"
          v-ripple
          type="button"
          class="btn primary press"
          style="height: 30px; padding: 0 12px; font-size: var(--t-xs)"
          @click="$emit('action', 'req-exact-alarm')"
        >
          去允许
        </button>
      </div>

      <div class="divider" />

      <p class="cap-3" style="margin: 0; line-height: 1.6">
        国产系统（ColorOS / HyperOS / OriginOS）除了以上系统权限外，还会单独拦截后台唤醒与自启动，且该项没有通用系统授权弹窗。若发现熄屏后探针停跑，请点击下方按钮进入「应用详情 → 耗电管理 / 自启动」开启<strong>允许完全后台行为</strong>与<strong>允许自启动</strong>，并在最近任务界面锁定应用。
      </p>
      <div class="row" style="margin-top: 10px">
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 34px"
          @click="$emit('action', 'open-app-settings')"
        >
          打开应用详情设置
        </button>
      </div>
    </section>
  </DetailPage>
</template>
