<script setup>
import { computed, onMounted } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'
import Switch from '../../components/Switch.vue'

/**
 * 后台保活与诊断：
 *  - 统一身份定期后台保活探针（AlarmManager 15 分钟链 + 30 分钟看门狗）
 *  - 系统权限与后台机制自检
 *  - 统一身份掉线重登自测与诊断日志入口
 */
const props = defineProps({
  data: { type: Object, required: true },
})
const emit = defineEmits(['close', 'action'])

const notify = computed(() => props.data.notify || {})
const ssoAuto = computed(() => props.data.ssoAuto || {})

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
  <DetailPage title="后台保活与诊断" @close="$emit('close')">
    <div class="group-label">统一身份后台保活探针</div>
    <section class="card raised">
      <div class="row between" style="gap: 12px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">定期后台保活探针</div>
          <div class="lesson-meta" style="margin-top: 3px">
            每 15 分钟轻量探活校园卡、电费与已启用查寝会话；附带 30 分钟看门狗自动续链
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
          {{
            notify.keepAliveScheduled && notify.watchdogScheduled
              ? '已排程（15 分钟闹钟 + 30 分钟看门狗）'
              : notify.keepAliveScheduled
                ? '已排程（15 分钟闹钟）'
                : notify.watchdogScheduled
                  ? '看门狗待复活（30 分钟）'
                  : notify.keepAliveOn
                    ? '未检测到排程'
                    : '未开启'
          }}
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

    <div class="group-label">权限与后台机制检查</div>
    <section class="card raised">
      <div class="row between" style="gap: 10px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">通知权限</div>
          <div class="lesson-meta" style="margin-top: 2px">课前提醒、电费告警与查寝提醒需要通知权限</div>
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
          <div class="lesson-meta" style="margin-top: 2px">保证课前 15 分钟通知与后台保活探针按时唤醒</div>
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
        国产系统（ColorOS / HyperOS / OriginOS）除了以上系统权限外，还会单独拦截后台唤醒与自启动。若发现熄屏后探针停跑，请在「应用详情 → 耗电管理 / 自启动」开启<strong>允许完全后台行为</strong>与<strong>允许自启动</strong>。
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

    <div class="group-label">统一身份自测与诊断日志</div>
    <section class="card raised">
      <div class="lesson-name">掉线重登自测</div>
      <div class="lesson-meta" style="margin-top: 3px; line-height: 1.5">
        验证本地保存的统一身份账号密码与自动过滑块重登是否工作正常（需先在「账户管理」保存统一身份凭证）
      </div>

      <div class="row" style="margin-top: 10px; gap: 8px; flex-wrap: wrap">
        <button
          v-ripple
          type="button"
          class="btn primary press"
          style="height: 34px"
          :disabled="!!ssoAuto.testBusy"
          @click="$emit('action', 'sso-test-auto-login')"
        >
          <Icon name="refresh" :size="15" :class="{ spin: !!ssoAuto.testBusy }" />
          {{ ssoAuto.testBusy ? '正在测试重登…' : '模拟掉线并测试重登' }}
        </button>
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 34px"
          :disabled="!!ssoAuto.testBusy"
          @click="$emit('action', 'sso-simulate-offline')"
        >
          仅模拟掉线
        </button>
      </div>

      <p
        v-if="ssoAuto.testMessage"
        class="cap-3"
        style="margin: 8px 0 0; line-height: 1.55"
        :style="{
          color:
            ssoAuto.testOk === true
              ? 'var(--success)'
              : ssoAuto.testOk === false
                ? 'var(--danger)'
                : 'var(--ink-2)',
        }"
      >
        {{ ssoAuto.testMessage }}
      </p>

      <div class="divider" />

      <button v-ripple type="button" class="list-row press" style="padding: 6px 0" @click="$emit('action', 'open-auth-log')">
        <div class="icon-box inset-sm tint-teal"><Icon name="lock" :size="18" /></div>
        <div class="grow">
          <div class="lesson-name">查看统一身份诊断日志</div>
          <div class="lesson-meta">导出或分享脱敏后的保活与换票记录</div>
        </div>
        <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
      </button>
    </section>
  </DetailPage>
</template>
