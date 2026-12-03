<script setup>
import { computed, onMounted } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Switch from '../../components/Switch.vue'

/**
 * 本地通知提醒：
 *  - 课前 15 分钟提醒（课程名 + 上课时间 + 地点）
 *  - 寝室电费低于 10 度通知提醒
 *  - 晚间查寝提醒（20:35）
 */
const props = defineProps({
  data: { type: Object, required: true },
})
const emit = defineEmits(['close', 'action'])

const notify = computed(() => props.data.notify || {})

onMounted(() => emit('action', 'health-refresh'))
</script>

<template>
  <DetailPage title="本地通知提醒" @close="$emit('close')">
    <section
      v-if="!notify.notificationsAllowed"
      class="card raised"
      style="margin-bottom: 12px; border: 1.5px solid color-mix(in srgb, var(--danger) 45%, transparent)"
    >
      <div class="row between" style="gap: 10px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name" style="color: var(--danger)">尚未授予系统通知权限</div>
          <div class="lesson-meta" style="margin-top: 2px">开启后以下提醒才能在系统通知栏正常弹出</div>
        </div>
        <button
          v-ripple
          type="button"
          class="btn primary press"
          style="height: 32px; padding: 0 12px; font-size: var(--t-xs)"
          @click="$emit('action', 'req-notify-perm')"
        >
          去开启
        </button>
      </div>
    </section>

    <div class="group-label">定时与触发提醒</div>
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

      <div class="divider" />

      <div class="row between" style="gap: 12px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">晚间查寝提醒（20:35）</div>
          <div class="lesson-meta" style="margin-top: 3px">
            每天 20:35 静默检查考勤状态，仅在今晚需要签到且未签时推送提醒
          </div>
        </div>
        <Switch
          :on="!!notify.checkinReminderOn"
          @toggle="$emit('action', 'checkin-reminder', !notify.checkinReminderOn)"
        />
      </div>
    </section>
  </DetailPage>
</template>
