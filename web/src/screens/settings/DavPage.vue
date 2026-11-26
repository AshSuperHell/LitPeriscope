<script setup>
import { computed, ref } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'
import Switch from '../../components/Switch.vue'

/**
 * WebDAV 配置（默认坚果云）。
 *
 * 网络请求全在原生：Web 只收集字段、发动作。视频/大文件不经过这里，
 * 但配置里**必然有密码**——所以输入框永远不回显明文，只显示"已保存"。
 */
const props = defineProps({
  data: { type: Object, required: true },
})
const emit = defineEmits(['close', 'action'])

const dav = computed(() => props.data.dav || {})
const password = ref('')

const messageTone = computed(() => (dav.value.messageOk ? 'ok' : 'bad'))

function field(name, value) {
  emit('action', `dav-${name}`, value)
}

function savePassword() {
  if (!password.value) return
  emit('action', 'dav-password', password.value)
  password.value = ''
}

function clearPassword() {
  password.value = ''
  emit('action', 'dav-password', '')
}
</script>

<template>
  <DetailPage title="WebDAV 配置" @close="$emit('close')">
    <!-- 下载只是把文件读回来；导入会换掉本机数据与偏好，所以中间必须有一次确认 -->
    <section v-if="dav.pendingImport" class="card raised">
      <div class="card-head">
        <h2 class="h3">确认导入</h2>
        <span class="badge warn">未生效</span>
      </div>
      <p class="lesson-meta" style="margin: 0">{{ dav.pendingImport.summary }}</p>
      <div class="row" style="margin-top: 14px; gap: 10px">
        <span class="grow" />
        <button v-ripple type="button" class="btn ghost" @click="$emit('action', 'dav-cancel')">取消</button>
        <button v-ripple type="button" class="btn primary" @click="$emit('action', 'dav-confirm')">覆盖并导入</button>
      </div>
    </section>

    <section class="card raised">
      <div class="card-head">
        <h2 class="h3">连接</h2>
        <button v-ripple type="button" class="chip inset-sm press" @click="$emit('action', 'dav-preset', 'Jianguoyun')">
          坚果云预设
        </button>
      </div>

      <label class="field">
        <span class="field-label">服务器地址</span>
        <input
          :value="dav.server"
          class="field-input inset-sm"
          placeholder="https://dav.jianguoyun.com/dav"
          @change="field('server', $event.target.value)"
        />
      </label>

      <div class="cols-2" style="gap: 12px; margin-top: 12px">
        <label class="field">
          <span class="field-label">远程目录</span>
          <input :value="dav.directory" class="field-input inset-sm" placeholder="/luolit" @change="field('directory', $event.target.value)" />
        </label>
        <label class="field">
          <span class="field-label">文件名</span>
          <input :value="dav.file" class="field-input inset-sm" placeholder="luolit-sync.json" disabled />
        </label>
      </div>

      <label class="field" style="margin-top: 12px">
        <span class="field-label">用户名</span>
        <input :value="dav.user" class="field-input inset-sm" placeholder="坚果云填登录邮箱" @change="field('user', $event.target.value)" />
      </label>

      <label class="field" style="margin-top: 12px">
        <div class="row between">
          <span class="field-label">应用密码</span>
          <button
            v-if="dav.hasPassword"
            v-ripple
            type="button"
            class="btn ghost press"
            style="height: 24px; padding: 0 8px; font-size: var(--t-xs); color: var(--danger)"
            @click="clearPassword"
          >
            清除密码
          </button>
        </div>
        <input
          v-model="password"
          type="password"
          class="field-input inset-sm"
          :placeholder="dav.hasPassword ? '已保存 · 留空不修改' : '坚果云「账户信息 → 应用密码」'"
          @change="savePassword"
        />
      </label>

      <div class="divider" />

      <div class="row between">
        <div class="lesson-name">刷新后自动上传</div>
        <Switch :on="!!dav.autoUpload" @toggle="$emit('action', 'dav-auto-upload', !dav.autoUpload)" />
      </div>

      <div class="divider" />

      <div class="row between">
        <div class="lesson-name">启动时自动取回</div>
        <Switch :on="!!dav.autoDownload" @toggle="$emit('action', 'dav-auto-download', !dav.autoDownload)" />
      </div>
    </section>

    <section class="card raised">
      <div class="card-head">
        <h2 class="h3">操作</h2>
        <span v-if="dav.lastAt" class="cap-3">上次 {{ new Date(dav.lastAt).toLocaleString() }}</span>
      </div>

      <div class="row" style="gap: 10px; flex-wrap: wrap">
        <button v-ripple type="button" class="btn ghost" :disabled="dav.busy" @click="$emit('action', 'dav-test')">
          <Icon name="wallet" :size="16" />
          测试连接
        </button>
        <button v-ripple type="button" class="btn ghost" :disabled="dav.busy || !dav.configured" @click="$emit('action', 'dav-upload')">
          <Icon name="download" :size="16" style="transform: rotate(180deg)" />
          上传到网盘
        </button>
        <button v-ripple type="button" class="btn ghost" :disabled="dav.busy" @click="$emit('action', 'dav-download')">
          <Icon name="download" :size="16" />
          从网盘下载
        </button>
      </div>

      <div v-if="dav.busy" class="row" style="margin-top: 14px">
        <span class="spin" />
        <span class="cap-3">{{ dav.busyLabel || '处理中…' }}</span>
      </div>

      <div v-else-if="dav.message" class="dav-msg" :class="messageTone">
        <span class="grow">{{ dav.message }}</span>
        <button v-ripple type="button" class="icon-btn" style="width: 26px; height: 26px" @click="$emit('action', 'dav-dismiss')">
          <Icon name="chevron-right" :size="14" style="transform: rotate(90deg)" />
        </button>
      </div>
    </section>
  </DetailPage>
</template>
