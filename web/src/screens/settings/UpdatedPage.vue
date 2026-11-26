<script setup>
import { computed } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'

/**
 * 更新时间。
 *
 * "上次更新"只说**教务数据的年龄**，不说 App 安装时间，也不说偏好保存时间——
 * 用户来这里是为了判断"现在看到的课表是不是今天拉的"。
 */
const props = defineProps({
  data: { type: Object, required: true },
})
defineEmits(['close', 'action'])

const refreshing = computed(() => !!props.data.refresh?.busy)

const lastText = computed(() => {
  const ts = props.data.lastSync || 0
  if (!ts) return '还没有取到数据'
  const d = new Date(ts)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
})
</script>

<template>
  <DetailPage title="更新时间" @close="$emit('close')">
    <section class="card raised">
      <div class="card-head">
        <h2 class="h3">教务数据</h2>
      </div>

      <div class="row between">
        <div>
          <div class="lesson-name">上次更新</div>
          <div class="lesson-meta">{{ lastText }}</div>
        </div>
        <button v-ripple type="button" class="btn primary press" :disabled="refreshing" @click="$emit('action', 'refresh')">
          <Icon name="refresh" :size="16" />
          {{ refreshing ? '更新中…' : '立即刷新' }}
        </button>
      </div>
    </section>

    <section class="card raised seg-section">
      <div class="card-head">
        <h2 class="h3">刷新会做什么</h2>
      </div>
      <div class="list m3-seg-list">
        <div class="list-row m3-seg-item">
          <div class="icon-box inset-sm"><Icon name="calendar" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">课表与考试</div>
            <div class="lesson-meta">重新拉取本学期周次、课程与统考安排</div>
          </div>
        </div>
        <div class="list-row m3-seg-item">
          <div class="icon-box inset-sm"><Icon name="chart" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">成绩</div>
            <div class="lesson-meta">按学期更新成绩与统计（均分、GPA）</div>
          </div>
        </div>
        <div class="list-row m3-seg-item">
          <div class="icon-box inset-sm"><Icon name="wallet" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">校园卡</div>
            <div class="lesson-meta">已绑定统一身份时顺带更新余额</div>
          </div>
        </div>
        <div class="list-row m3-seg-item">
          <div class="icon-box inset-sm"><Icon name="home" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">寝室电费</div>
            <div class="lesson-meta">已绑定统一身份时自动续期并更新剩余电量与金额</div>
          </div>
        </div>
      </div>
      <p class="cap-3" style="margin: 12px 0 0">
        刷新失败会保留上一份快照，并在顶部说明原因；只读态下刷新会先要求登录。
      </p>
    </section>
  </DetailPage>
</template>
