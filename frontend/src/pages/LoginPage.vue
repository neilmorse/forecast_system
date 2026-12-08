<script setup lang="ts">
import brand from './talent/assets/brand.webp'
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { HttpError } from '../api/http'
import { authorizedScope, resolveReturnRoute } from '../router'
import { useSessionStore } from '../stores/session'

const session = useSessionStore()
const route = useRoute()
const router = useRouter()
const accountKey = 'talent.remembered-account'
const username = ref(localStorage.getItem(accountKey) ?? '')
const remember = ref(!!username.value)
const showPassword = ref(false)
const showHelp = ref(false)
function forgetIfUnchecked() {
  if (!remember.value) localStorage.removeItem(accountKey)
}
const password = ref('')
const selection = ref('')
const pending = ref(false)
const errorMessage = ref('')
const scopes = computed(() => session.session?.scopes ?? [])
const returnRoute = computed(() => resolveReturnRoute(router, route.query.redirect))
const returnScope = computed(() => authorizedScope(session.session, returnRoute.value?.params.scopeId))

const notice = computed(() => {
  if (session.isAuthenticated && scopes.value.length === 0) return '当前账号没有可用的授权范围。'
  if (!session.isAuthenticated && route.query.reason === 'logout-unconfirmed') return '当前浏览器已退出登录，未能确认服务端已撤销会话。'
  if (!session.isAuthenticated && route.query.reason === 'expired') return '会话已过期或失效，请重新登录。'
  if (route.query.redirect !== undefined && returnRoute.value === undefined) return '返回地址无效，请选择授权范围。'
  if (route.query.reason === 'scope-denied'
    || (session.isAuthenticated && returnRoute.value !== undefined && returnScope.value === undefined)) {
    return '无权访问该范围，请选择其他授权范围。'
  }
  return ''
})

function showError(error: unknown) {
  if (error instanceof HttpError && error.status === 401) {
    errorMessage.value = '用户名或密码错误。'
  } else if (error instanceof HttpError && error.requestId) {
    errorMessage.value = `${error.message}（请求标识 ${error.requestId}）`
  } else {
    errorMessage.value = error instanceof Error ? error.message : '操作失败，请重试。'
  }
}

// Implements: [REQ-01] [AC-25]
async function login() {
  if (pending.value) return
  pending.value = true
  errorMessage.value = ''
  try {
    await session.login({ username: username.value, password: password.value })
    if (remember.value) localStorage.setItem(accountKey, username.value)
    const target = returnRoute.value
    if (target !== undefined && returnScope.value !== undefined) await router.replace(target.fullPath)
    else if (route.query.redirect === undefined && scopes.value.length === 1) {
      await router.replace({ name: 'dashboard', params: { scopeId: scopes.value[0].id } })
    }
  } catch (error) {
    showError(error)
  } finally {
    password.value = ''
    pending.value = false
  }
}

// Implements: [AC-25] [INV-01]
async function enterScope() {
  errorMessage.value = ''
  const scope = authorizedScope(session.session, selection.value)
  if (scope === undefined) {
    errorMessage.value = '请选择已授权的范围。'
    return
  }
  try {
    const target = returnRoute.value
    await router.replace(target !== undefined && returnScope.value?.id === scope.id
      ? target.fullPath
      : { name: 'dashboard', params: { scopeId: scope.id } })
  } catch (error) {
    showError(error)
  }
}
</script>

<template>
  <div class="talent-theme">
    <div class="login">
      <aside class="login-art">
        <div class="brand"><img :src="brand" alt="产业人才智库"><div><strong>产业人才智库</strong><small>DATA · TALENT · FORECAST</small></div></div>
        <div class="login-intro"><span class="login-school"><i class="ico" data-i="school" />南京工业职业技术大学 · 计算机与软件学院</span>
          <h1>产业数据库与<br>人才需求预测系统</h1>
          <p>聚焦长三角软件与信息技术产业，汇集招聘发布、企业信息与岗位技能。登录后可按授权范围查看人才需求，为专业建设和人才培养提供数据依据。</p>
          <div class="login-stats" aria-label="登录后可查的产业指标">
            <div v-for="[label,icon,note] in [['岗位需求','briefcase-business','去重招聘发布'],['技能标签','tags','已确认技能'],['覆盖企业','building-2','可见企业主体']]" :key="label">
              <span><i class="ico" :data-i="icon" /> {{ label }}</span><strong>—</strong><small>{{ note }}</small>
            </div>
          </div>
        </div>
        <footer>© 2026 产业人才智库</footer>
      </aside>
      <div class="login-right">
        <section class="login-form" aria-labelledby="session-heading">
          <h2 id="session-heading">{{ session.isAuthenticated ? '选择授权范围' : '欢迎登录' }}</h2>
          <p>{{ session.isAuthenticated ? '请选择本次工作使用的授权范围。' : '产业数据库与人才需求预测系统 · 请输入您的账号信息' }}</p>
          <p v-if="notice" class="notice" role="status">{{ notice }}</p>
          <p v-if="errorMessage" class="error" role="alert">{{ errorMessage }}</p>

          <form v-if="!session.isAuthenticated" @submit.prevent="login">
            <label for="username">用户名</label><div class="inputwrap"><i class="ico" data-i="users" />
            <input id="username" v-model="username" placeholder="请输入您的账号" name="username" autocomplete="username" required :disabled="pending"></div>
            <label for="password">密码</label><div class="inputwrap"><i class="ico" data-i="lock-keyhole" />
            <input id="password" v-model="password" name="password" :type="showPassword?'text':'password'" placeholder="请输入密码" autocomplete="current-password" required :disabled="pending">
            <button type="button" aria-label="显示输入内容" :aria-pressed="showPassword" @click="showPassword=!showPassword"><i class="ico" data-i="eye" /></button></div>
            <div class="login-help spread"><label><input v-model="remember" type="checkbox" @change="forgetIfUnchecked">记住账号</label><button type="button" class="help" :aria-expanded="showHelp" @click="showHelp=!showHelp">忘记密码？</button></div>
            <p v-if="showHelp" role="status">请联系校内账号管理员协助恢复访问。</p>
            <button class="btn primary" type="submit" :disabled="pending">{{ pending ? '正在登录…' : '登录' }}<i class="ico" data-i="arrow-right" /></button>
          </form>

          <form v-else-if="scopes.length" @submit.prevent="enterScope">
            <label for="scope">授权范围</label>
            <select id="scope" v-model="selection" name="scopeId" required>
              <option value="" disabled>请选择</option>
              <option v-for="scope in scopes" :key="scope.id" :value="scope.id">{{ scope.label }}</option>
            </select>
            <button class="btn primary" type="submit">进入范围</button>
          </form>
          <footer class="login-note">南京工业职业技术大学 · 计算机与软件学院<br>人工智能学院 · 产业人才智库项目组<br><RouterLink :to="{name:'talent-workspace'}">产业人才智库演示</RouterLink></footer>
        </section>
      </div>
    </div>
  </div>
</template>

<style scoped src="./talent/talent.css"></style>
<style scoped src="./talent/assets/icons.css"></style>
<style scoped>
.login-art {background:radial-gradient(ellipse at 16% 16%,#154975 0,transparent 25%),linear-gradient(150deg,#10375c,#0b345a 70%,#0e4254)}
.brand strong,.login-intro h1 {font-family:inherit;font-weight:600}
.brand strong {font-size:16px}.brand small {font-size:10px}.login-school .ico,.login-stats .ico {width:14px;height:14px}
.login-stats span {display:flex;align-items:center;gap:6px}.login-stats > div {min-height:102px}.login-intro > p {max-width:420px;font-size:14px}
.login-right {background:#f3f6fa}.login-form h2 {line-height:1.5}.login-form > p {margin-bottom:30px}
.login-help label {display:flex;align-items:center;gap:6px;margin:0}.login-help input {margin:0;min-height:0}.help {color:var(--blue);border:0}
.inputwrap:focus-within {outline:2px solid #6198bc}.inputwrap input {outline:0;margin:0;background:transparent;min-width:0}
.login-note {margin-top:14px}.login-note a {color:var(--muted)}.error {color:var(--red)}.login-intro h1 {font-size:40px;line-height:1.25}
@media(min-width:1024px){.login-art{padding:48px}.login-intro{padding:0;max-width:none}.login-school{height:27px;padding:4px 12px;border:1px solid #ffffff26}.login-intro h1{margin:24px 0 16px}.login-intro > p{min-height:84px;line-height:28px;color:#a9c5de}.login-stats{max-width:440px;gap:12px;margin-top:40px}.login-stats > div{height:103px}.login-right{padding:0 24px}}
@media(max-width:1023px){.login{display:block;min-height:100dvh;background:#f3f6fa}.login-art{display:none}.login-right{min-height:100dvh;padding:32px 24px}}
</style>
