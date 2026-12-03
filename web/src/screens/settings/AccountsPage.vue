<script setup>
import { computed, ref, watch } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'
import Switch from '../../components/Switch.vue'

/**
 * 账户管理。
 *
 * 两个账户是两套完全独立的登录态：
 *  - 教务账户：教务自有登录口（/new/login），验证码是图片字符，可静默自动登录；
 *  - 统一身份账户：学校统一身份认证（CAS），用于校园卡；登录可能进入
 *    企业微信动态码一步，因此**只允许用户手动登录**，不做静默重登。
 *
 * 两边互不影响：统一身份退出不会动教务凭证。
 *
 * 两组版式相近：一行主体（谁 / 学号或卡号）+ 右侧主按钮，
 * 分隔线，再一行状态 + 次要动作，最后是定时刷新。
 */
const props = defineProps({
  data: { type: Object, required: true },
})
const emit = defineEmits(['close', 'action'])

const user = computed(() => props.data.user || {})
const card = computed(() => props.data.card || {})
const eduAuto = computed(() => props.data.eduAuto || {})
const ssoAuto = computed(() => props.data.ssoAuto || {})
const eduRefresh = computed(() => props.data.eduRefresh || {})
const cardRefresh = computed(() => props.data.cardRefresh || {})

/** 可选间隔：覆盖「半小时看一眼」到「一天一次」两档使用习惯。 */
const INTERVALS = [
  { minutes: 30, label: '30 分钟' },
  { minutes: 60, label: '1 小时' },
  { minutes: 180, label: '3 小时' },
  { minutes: 360, label: '6 小时' },
  { minutes: 720, label: '12 小时' },
  { minutes: 1440, label: '24 小时' },
]

const needLogin = computed(() => !user.value.loggedIn || user.value.readOnly)
const signedIn = computed(() => user.value.loggedIn && !user.value.readOnly)

const initial = computed(() => {
  const n = user.value.realName || user.value.name || ''
  return n ? n.slice(-2) : '未'
})

const accountStatus = computed(() => {
  if (user.value.readOnly && user.value.expired) return { text: '登录已失效 · 只读浏览', cls: 'bad' }
  if (user.value.readOnly) return { text: '未登录 · 正在浏览缓存', cls: 'muted' }
  if (!user.value.loggedIn) return { text: '未登录', cls: 'muted' }
  return { text: '已登录', cls: 'ok' }
})

const cardStatus = computed(() => {
  if (card.value.bound) return { text: '已登录', cls: 'ok' }
  if (card.value.hasBalance) return { text: '登录已失效', cls: 'bad' }
  return { text: '未登录', cls: 'muted' }
})

const cardName = computed(() => card.value.holder || user.value.realName || '未登录')
const cardStudentId = computed(() => user.value.id || card.value.cardNo || '学号未获取')

/* ---------------- 教务自动登录 ---------------- */

const eduOpen = ref(false)
const eduUser = ref('')
const eduPass = ref('')

watch(
  () => eduAuto.value.enabled,
  (on) => {
    if (!on) return
    eduOpen.value = false
    eduPass.value = ''
  },
)

function submitEduAuto() {
  if (!eduUser.value.trim() || !eduPass.value) return
  emit('action', 'edu-auto-save', {
    account: eduUser.value.trim(),
    password: eduPass.value,
  })
}

function submitEduLocal() {
  if (!eduUser.value.trim() || !eduPass.value) return
  emit('action', 'edu-local-save', {
    account: eduUser.value.trim(),
    password: eduPass.value,
  })
}

function closeEdu() {
  eduOpen.value = false
  eduPass.value = ''
}

const ssoOpen = ref(false)
const ssoUser = ref('')
const ssoPass = ref('')

watch(
  () => ssoAuto.value.enabled,
  (on) => {
    if (!on) return
    ssoOpen.value = false
    ssoPass.value = ''
  },
)

function submitSsoAuto() {
  if (!ssoUser.value.trim() || !ssoPass.value) return
  emit('action', 'sso-auto-save', {
    account: ssoUser.value.trim(),
    password: ssoPass.value,
  })
}

function closeSso() {
  ssoOpen.value = false
  ssoPass.value = ''
}

const confirmFullLogout = ref(false)
function doFullLogout() {
  confirmFullLogout.value = false
  emit('action', 'full-logout')
}

/* ---------------- 统一身份认证：只保留手动登录 ---------------- */
</script>

<template>
  <DetailPage title="账户管理" @close="$emit('close')">
    <!-- ------------------------------ 教务 ------------------------------ -->
    <div class="group-label">教务账户</div>
    <section class="card raised">
      <div class="row">
        <div class="avatar raised-sm tint-blue">{{ initial }}</div>
        <div class="grow" style="min-width: 0">
          <div class="h3 ellipsis">{{ user.realName || user.name || '未登录' }}</div>
          <div class="cap-3" style="margin-top: 3px">{{ user.id || '—' }}</div>
        </div>
        <button
          v-ripple
          type="button"
          class="btn press"
          :class="needLogin ? 'primary' : 'ghost'"
          style="height: 36px"
          @click="$emit('action', 'login')"
        >
          {{ needLogin ? '登录' : '重新登录' }}
        </button>
      </div>

      <div class="divider" />

      <div class="row between">
        <span class="status-line" :class="accountStatus.cls">{{ accountStatus.text }}</span>
        <button
          v-if="signedIn || user.readOnly"
          v-ripple
          type="button"
          class="btn danger press"
          style="height: 34px"
          @click="$emit('action', 'logout')"
        >
          退出登录
        </button>
      </div>

      <!-- 教务自动登录：独立一份凭证，走教务自己的登录口 -->
      <div class="divider" />
      <div class="row between">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">自动登录</div>
          <div class="lesson-meta" style="margin-top: 3px">
            {{ eduAuto.enabled ? '已开启 · 登录教务时自动填表并识别验证码' : '存一次学号密码，登录时自动填表' }}
          </div>
        </div>
        <span v-if="eduAuto.busy" class="spin" />
        <button
          v-else-if="eduAuto.enabled"
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 34px"
          @click="$emit('action', 'edu-auto-off')"
        >
          关闭
        </button>
        <button
          v-else
          v-ripple
          type="button"
          class="btn press"
          style="height: 34px"
          @click="eduOpen = !eduOpen"
        >
          {{ eduOpen ? '收起' : '设置' }}
        </button>
      </div>

      <p class="cap-3" style="margin: 8px 0 0; line-height: 1.55">
        只用于教务账户。教务登录口有 4 位图片验证码：自动识别失败时，页面会保留已填的学号密码，
        你手动补验证码即可继续。
      </p>

      <p v-if="eduAuto.error" class="cap-3" style="margin: 8px 0 0; color: var(--danger)">
        {{ eduAuto.error }}
      </p>

      <form v-if="eduOpen && !eduAuto.enabled" style="margin-top: 12px" @submit.prevent="submitEduAuto">
        <label class="field">
          <span class="field-label">教务学号</span>
          <input
            v-model="eduUser"
            class="field-input inset-sm"
            autocomplete="username"
            placeholder="教务登录账号"
          />
        </label>
        <label class="field" style="margin-top: 10px">
          <span class="field-label">教务密码</span>
          <input
            v-model="eduPass"
            type="password"
            class="field-input inset-sm"
            autocomplete="current-password"
            placeholder="教务登录密码"
          />
        </label>
        <div class="row" style="gap: 8px; margin-top: 12px; flex-wrap: wrap">
          <button
            v-ripple
            type="button"
            class="btn primary press"
            style="height: 36px"
            :disabled="eduAuto.busy || !eduUser.trim() || !eduPass"
            @click="submitEduLocal"
          >
            仅保存（自动填写）
          </button>
          <button
            v-ripple
            type="submit"
            class="btn ghost press"
            style="height: 36px"
            :disabled="eduAuto.busy || !eduUser.trim() || !eduPass"
          >
            {{ eduAuto.busy ? '正在登录验证…' : '保存并验证登录' }}
          </button>
          <button v-ripple type="button" class="btn ghost press" style="height: 36px" @click="closeEdu">
            取消
          </button>
        </div>
        <p class="cap-3" style="margin: 8px 0 0; line-height: 1.55">
          账号密码通过 Android Keystore 加密只保存在本机，绝不上传 WebDAV 或云端；也可直接在教务登录页勾选记住密码。
        </p>
      </form>

      <!-- 定时刷新：只刷教务数据；进程被杀后不后台跑，下次打开按记录时间补刷 -->
      <div class="divider" />
      <div class="row between">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">定时刷新</div>
          <div class="lesson-meta" style="margin-top: 3px">
            按设定频率自动更新课表、考试与成绩
          </div>
        </div>
        <Switch
          :on="!!eduRefresh.enabled"
          @toggle="$emit('action', 'auto-refresh', { scope: 'edu', on: !eduRefresh.enabled })"
        />
      </div>
      <div v-if="eduRefresh.enabled" style="margin-top: 10px">
        <div class="chips-row">
          <button
            v-for="opt in INTERVALS"
            :key="opt.minutes"
            v-ripple
            type="button"
            class="chip inset-sm press"
            :class="{ on: eduRefresh.minutes === opt.minutes }"
            @click="$emit('action', 'auto-refresh-minutes', { scope: 'edu', minutes: opt.minutes })"
          >
            <Icon v-if="eduRefresh.minutes === opt.minutes" name="check" :size="13" class="chip-check" />
            {{ opt.label }}
          </button>
        </div>
        <label class="field" style="margin-top: 10px">
          <span class="field-label">自定义分钟（15–1440）</span>
          <input
            type="number"
            class="field-input inset-sm"
            min="15"
            max="1440"
            :value="eduRefresh.minutes"
            @change="$emit('action', 'auto-refresh-minutes', { scope: 'edu', minutes: Number($event.target.value) })"
          />
        </label>
      </div>
      <p class="cap-3" style="margin: 8px 0 0; line-height: 1.55">
        只在 App 进程存活时执行；进程被系统回收后不会后台唤醒，下次打开时按记录时间补刷一次。
      </p>
    </section>

    <!-- ---------------------------- 统一身份 ---------------------------- -->
    <!-- 这一路在原生侧还是 `card-bind`（桥的方法名不能改，老 APK 还要兼容） -->
    <div class="group-label">统一身份账户</div>
    <section class="card raised">
      <div class="row">
        <div class="icon-box inset-sm tint-teal"><Icon name="wallet" :size="19" /></div>
        <div class="grow" style="min-width: 0">
          <div class="lesson-name ellipsis">{{ cardName }}</div>
          <div class="lesson-meta ellipsis" style="margin-top: 3px">{{ cardStudentId }}</div>
        </div>
        <span v-if="card.busy" class="spin" />
        <button
          v-else
          v-ripple
          type="button"
          class="btn press"
          :class="card.bound ? 'ghost' : 'primary'"
          style="height: 36px"
          @click="$emit('action', 'card-bind')"
        >
          {{ card.bound ? '重新登录' : '登录' }}
        </button>
      </div>

      <p v-if="card.error" class="cap-3" style="margin: 10px 0 0; color: var(--danger)">{{ card.error }}</p>

      <!-- 有凭证就露出状态行：失效时也要能从这里退掉旧凭证，不然只剩"重新登录"一条路 -->
      <template v-if="card.bound || card.hasBalance">
        <div class="divider" />
        <div class="row between">
          <span class="status-line" :class="cardStatus.cls">{{ cardStatus.text }}</span>
          <div class="row" style="gap: 8px">
            <button
              v-if="card.bound"
              v-ripple
              type="button"
              class="btn ghost press"
              style="height: 34px"
              @click="$emit('action', 'card-refresh')"
            >
              刷新
            </button>
            <button
              v-ripple
              type="button"
              class="btn danger press"
              style="height: 34px"
              @click="$emit('action', 'card-unbind')"
            >
              退出登录
            </button>
          </div>
        </div>
      </template>

      <!-- 统一身份本地保存账号密码：只自动填写，不自动提交 -->
      <div class="divider" />
      <div class="row between">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">记住账号密码（自动填写）</div>
          <div class="lesson-meta" style="margin-top: 3px">
            {{ ssoAuto.enabled ? '已保存本机 · 打开统一身份页时自动填入（不自动提交）' : '仅存本机加密区，绝不上传' }}
          </div>
        </div>
        <button
          v-if="ssoAuto.enabled"
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 34px"
          @click="$emit('action', 'sso-auto-off')"
        >
          清除
        </button>
        <button
          v-else
          v-ripple
          type="button"
          class="btn press"
          style="height: 34px"
          @click="ssoOpen = !ssoOpen"
        >
          {{ ssoOpen ? '收起' : '设置' }}
        </button>
      </div>

      <p v-if="ssoAuto.error" class="cap-3" style="margin: 8px 0 0; color: var(--danger)">
        {{ ssoAuto.error }}
      </p>

      <form v-if="ssoOpen && !ssoAuto.enabled" style="margin-top: 12px" @submit.prevent="submitSsoAuto">
        <label class="field">
          <span class="field-label">统一身份学号</span>
          <input
            v-model="ssoUser"
            class="field-input inset-sm"
            autocomplete="username"
            placeholder="统一身份认证学号/工号"
          />
        </label>
        <label class="field" style="margin-top: 10px">
          <span class="field-label">统一身份密码</span>
          <input
            v-model="ssoPass"
            type="password"
            class="field-input inset-sm"
            autocomplete="current-password"
            placeholder="统一身份认证密码"
          />
        </label>
        <div class="row" style="gap: 8px; margin-top: 12px">
          <button
            v-ripple
            type="submit"
            class="btn primary press"
            style="height: 36px"
            :disabled="!ssoUser.trim() || !ssoPass"
          >
            仅保存本机
          </button>
          <button v-ripple type="button" class="btn ghost press" style="height: 36px" @click="closeSso">
            取消
          </button>
        </div>
      </form>

      <p class="cap-3" style="margin: 8px 0 0; line-height: 1.55">
        凭证仅通过 Android Keystore 加密保存在本机，不上传任何服务器；手动打开登录页时会自动填入。
      </p>

      <!-- 掉线自动尝试过滑块重登（遇企业微信动态码停手） -->
      <div class="divider" />
      <div class="row between" style="gap: 12px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">掉线自动重登（过滑块）</div>
          <div class="lesson-meta" style="margin-top: 3px">
            TGC 失效时自动填表并尝试过滑块重登；触发企业微信动态验证码时立即停手，不反复撞风控
          </div>
        </div>
        <Switch
          :on="!!ssoAuto.autoLogin"
          @toggle="
            () => {
              if (!ssoAuto.enabled && !ssoAuto.autoLogin) ssoOpen = true
              $emit('action', 'sso-auto-login', !ssoAuto.autoLogin)
            }
          "
        />
      </div>
      <p
        v-if="ssoAuto.blockedReason === 'dynamic_code'"
        class="cap-3"
        style="margin: 8px 0 0; color: var(--danger); line-height: 1.55"
      >
        上次自动重登触发了企业微信动态验证码，已自动停手；请点击上方「重新登录」手动验证一次后恢复。
      </p>
      <p
        v-else-if="ssoAuto.blockedReason === 'bad_credentials'"
        class="cap-3"
        style="margin: 8px 0 0; color: var(--danger); line-height: 1.55"
      >
        统一身份账号或密码有误，已暂停自动重登；请清除后重新保存或手动登录。
      </p>

      <!-- 定时刷新：只刷新统一身份账户的数据，与教务那套互不影响 -->
      <div class="divider" />
      <div class="row between">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">定时刷新</div>
          <div class="lesson-meta" style="margin-top: 3px">
            按设定频率自动更新统一身份账户信息
          </div>
        </div>
        <Switch
          :on="!!cardRefresh.enabled"
          @toggle="$emit('action', 'auto-refresh', { scope: 'card', on: !cardRefresh.enabled })"
        />
      </div>
      <div v-if="cardRefresh.enabled" style="margin-top: 10px">
        <div class="chips-row">
          <button
            v-for="opt in INTERVALS"
            :key="opt.minutes"
            v-ripple
            type="button"
            class="chip inset-sm press"
            :class="{ on: cardRefresh.minutes === opt.minutes }"
            @click="$emit('action', 'auto-refresh-minutes', { scope: 'card', minutes: opt.minutes })"
          >
            <Icon v-if="cardRefresh.minutes === opt.minutes" name="check" :size="13" class="chip-check" />
            {{ opt.label }}
          </button>
        </div>
        <label class="field" style="margin-top: 10px">
          <span class="field-label">自定义分钟（15–1440）</span>
          <input
            type="number"
            class="field-input inset-sm"
            min="15"
            max="1440"
            :value="cardRefresh.minutes"
            @change="$emit('action', 'auto-refresh-minutes', { scope: 'card', minutes: Number($event.target.value) })"
          />
        </label>
      </div>
      <p class="cap-3" style="margin: 8px 0 0; line-height: 1.55">
        按设定频率自动刷新校园卡与电费会话；若未开启上方「掉线自动重登」，会话彻底失效时会提示手动登录。
        只在 App 进程存活时执行，进程被回收后下次打开按记录时间补刷一次。
      </p>
    </section>

    <!-- ---------------------------- 完全退出 ---------------------------- -->
    <div class="group-label">重置本机</div>
    <section class="card raised">
      <div class="row between" style="gap: 12px">
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">完全退出</div>
          <div class="lesson-meta" style="margin-top: 3px">
            清空本地课表成绩缓存、两个账户的登录态与自动登录密码，并清除 WebDAV 配置
          </div>
        </div>
        <button
          v-if="!confirmFullLogout"
          v-ripple
          type="button"
          class="btn danger press"
          style="height: 36px; flex: 0 0 auto"
          @click="confirmFullLogout = true"
        >
          完全退出
        </button>
      </div>

      <template v-if="confirmFullLogout">
        <div class="divider" />
        <p class="cap-3" style="margin: 0; color: var(--danger); line-height: 1.5">
          确认要完全退出吗？清空后将无法在离线只读模式下查看旧课表，界面偏好（主题、字号、排布）会保留。
        </p>
        <div class="row" style="margin-top: 12px; gap: 10px">
          <span class="grow" />
          <button v-ripple type="button" class="btn ghost press" style="height: 34px" @click="confirmFullLogout = false">
            取消
          </button>
          <button v-ripple type="button" class="btn danger press" style="height: 34px" @click="doFullLogout">
            确认完全退出
          </button>
        </div>
      </template>
    </section>
  </DetailPage>
</template>
