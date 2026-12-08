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
const username = ref('')
const password = ref('')
const selection = ref('')
const pending = ref(false)
const errorMessage = ref('')
const scopes = computed(() => session.session?.scopes ?? [])
const returnRoute = computed(() => resolveReturnRoute(router, route.query.redirect))
const returnScope = computed(() => authorizedScope(session.session, returnRoute.value?.params.scopeId))

const notice = computed(() => {
  if (session.isAuthenticated && scopes.value.length === 0) return '当前账号没有可用的授权范围。'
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
        <div class="brand"><img :src="brand" alt="产业人才智库"><strong>产业人才智库</strong></div>
        <div class="login-intro"><p>南京工业职业技术大学 · 计算机与软件学院</p><h1>产业数据库与<br>人才需求预测系统</h1></div>
      </aside>
      <div class="login-right">
        <section class="session-card" aria-labelledby="session-heading">
          <h1 id="session-heading">{{ session.isAuthenticated ? '选择授权范围' : '登录' }}</h1>
          <p v-if="notice" class="notice" role="status">{{ notice }}</p>
          <p v-if="errorMessage" class="error" role="alert">{{ errorMessage }}</p>

          <form v-if="!session.isAuthenticated" @submit.prevent="login">
            <label for="username">用户名</label>
            <input id="username" v-model="username" name="username" autocomplete="username" required :disabled="pending">
            <label for="password">密码</label>
            <input
              id="password" v-model="password" name="password" type="password"
              autocomplete="current-password" required :disabled="pending"
            >
            <button type="submit" :disabled="pending">{{ pending ? '正在登录…' : '登录' }}</button>
          </form>

          <form v-else-if="scopes.length" @submit.prevent="enterScope">
            <label for="scope">授权范围</label>
            <select id="scope" v-model="selection" name="scopeId" required>
              <option value="" disabled>请选择</option>
              <option v-for="scope in scopes" :key="scope.id" :value="scope.id">{{ scope.label }}</option>
            </select>
            <button type="submit">进入范围</button>
          </form>
        </section>
      </div>
    </div>
  </div>
</template>

<style scoped src="./talent/talent.css"></style>
<style scoped>
.session-card {
  width: min(100%, 26rem);
  margin: clamp(2rem, 10vh, 6rem) auto;
  padding: clamp(1.25rem, 5vw, 2rem);
  border: 1px solid #dbe3ea;
  border-radius: .75rem;
  background: #fff;
}

.session-card h1 {
  margin: 0 0 1.25rem;
  font-size: 1.5rem;
}

form {
  display: grid;
  gap: .65rem;
}

label { font-weight: 600; }

input, select, button {
  min-height: 2.75rem;
  padding: .5rem .75rem;
  border: 1px solid #899bab;
  border-radius: .375rem;
  color: inherit;
  background: #fff;
  font: inherit;
}

input, select { margin-bottom: .5rem; }

button {
  border-color: #155562;
  background: #155562;
  color: #fff;
  font-weight: 600;
  cursor: pointer;
}

button:disabled { opacity: .65; cursor: wait; }
:is(input, select, button):focus-visible { outline: 2px solid #155562; outline-offset: 2px; }
.notice, .error { margin: 0 0 1rem; }
.notice { color: #3e4f60; }
.error { color: #9c2721; }
</style>
