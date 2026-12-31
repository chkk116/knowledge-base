<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { resetPwdCheck, resetPwd } from '../api/auth'

/**
 * 重置密码（公开页）。
 * 管理员生成或用户通过已验证邮箱申请的一次性链接（30 分钟有效），用户打开本页自己设置新密码。
 */
const route = useRoute()
const router = useRouter()

const token = String(route.query.token || '')
const loading = ref(true)
const valid = ref(false)
const username = ref('')
const pwd = ref('')
const pwd2 = ref('')
const pwd2El = ref(null)
const showPwd = ref(false)
const showPwd2 = ref(false)
const err = ref('')
const submitting = ref(false)
const done = ref(false)

const hasLen = computed(() => pwd.value.length >= 8)
const charKinds = computed(() => {
  const s = pwd.value
  return [/[A-Za-z]/.test(s), /\d/.test(s), /[^A-Za-z0-9]/.test(s)].filter(Boolean).length
})
const hasKinds = computed(() => charKinds.value >= 2)
const strengthLevel = computed(() => {
  if (!pwd.value) return 0
  if (pwd.value.length >= 10 && charKinds.value >= 3) return 3
  if (hasLen.value && hasKinds.value) return 2
  return 1
})
const strengthLabel = computed(() => ['', '偏弱', '中', '强'][strengthLevel.value] || '')
const confirmMismatch = computed(() => pwd2.value.length > 0 && pwd2.value !== pwd.value)
const confirmOk = computed(() => pwd2.value.length > 0 && pwd.value.length > 0 && pwd2.value === pwd.value)

onMounted(async () => {
  if (!token) { loading.value = false; valid.value = false; return }
  try {
    const { data } = await resetPwdCheck(token)
    valid.value = !!data?.valid
    username.value = data?.username || ''
  } catch (e) {
    valid.value = false
  } finally {
    loading.value = false
  }
})

async function submit() {
  err.value = ''
  if (!hasLen.value) { err.value = '新密码长度至少 8 位'; return }
  if (!hasKinds.value) { err.value = '新密码需包含字母、数字、符号中的至少两类'; return }
  if (pwd.value !== pwd2.value) { err.value = '两次输入的新密码不一致'; return }
  submitting.value = true
  try {
    await resetPwd(token, pwd.value)
    done.value = true
    setTimeout(() => router.push('/login'), 1800)
  } catch (e) {
    err.value = e.response?.data?.error || '重置失败，请重新获取链接'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="rp-page">
    <div class="rp-card">
      <h1>重置密码</h1>

      <p v-if="loading" class="hint">正在校验链接…</p>

      <template v-else-if="!valid">
        <p class="err">链接已失效或已使用。</p>
        <p class="hint">请返回登录页通过已验证邮箱重新申请，或联系管理员在「用户管理」中重新生成一次性链接（30 分钟内有效）。</p>
        <button class="btn" type="button" @click="router.push('/login')">返回登录</button>
      </template>

      <template v-else-if="done">
        <p class="ok">密码已重置，即将跳转登录…</p>
        <button class="btn" type="button" @click="router.push('/login')">立即登录</button>
      </template>

      <template v-else>
        <p class="hint">正在为 <b>{{ username }}</b> 设置新密码</p>
        <div class="ipt-wrap">
          <input v-model="pwd" class="ipt" :type="showPwd ? 'text' : 'password'"
                 placeholder="新密码（至少 8 位，含两类字符）" autocomplete="new-password"
                 @input="err = ''"
                 @keyup.enter="pwd2El?.focus()" />
          <button type="button" class="pwd-toggle" @click="showPwd = !showPwd">
            {{ showPwd ? '隐藏' : '显示' }}
          </button>
        </div>
        <div v-if="pwd" class="strength-row" :class="'lv-' + strengthLevel">
          <span v-for="i in 3" :key="i" class="s-bar" :class="{ on: i <= strengthLevel }" />
          <span class="s-label">{{ strengthLabel }}</span>
        </div>
        <div class="rule-row">
          <span :class="{ ok: hasLen }">{{ hasLen ? '✓' : '·' }} 至少 8 位</span>
          <span :class="{ ok: hasKinds }">{{ hasKinds ? '✓' : '·' }} 字母/数字/符号至少两类</span>
        </div>
        <div class="ipt-wrap">
          <input ref="pwd2El" v-model="pwd2" class="ipt" :class="{ 'is-error': confirmMismatch }"
                 :type="showPwd2 ? 'text' : 'password'"
                 placeholder="确认新密码" autocomplete="new-password"
                 @input="err = ''"
                 @keyup.enter="submit" />
          <button type="button" class="pwd-toggle" @click="showPwd2 = !showPwd2">
            {{ showPwd2 ? '隐藏' : '显示' }}
          </button>
        </div>
        <p v-if="confirmMismatch" class="match-hint bad">两次输入的新密码不一致</p>
        <p v-else-if="confirmOk" class="match-hint good">✓ 两次输入一致</p>
        <p v-if="err" class="err-box">{{ err }}</p>
        <button class="btn" type="button" :disabled="submitting" @click="submit">
          {{ submitting ? '提交中…' : '确认重置' }}
        </button>
        <p class="hint small">重置后该账号的所有登录状态会立即失效。</p>
      </template>
    </div>
  </div>
</template>

<style scoped>
.rp-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: linear-gradient(160deg, #eef4ff 0%, #f7faff 45%, #ffffff 100%);
}
.rp-card {
  width: 100%;
  max-width: 416px;
  background: #fff;
  border: 1px solid #e8eef7;
  border-radius: 16px;
  padding: 28px 26px;
  box-shadow: 0 18px 40px rgba(30, 64, 175, .10);
}
.rp-card h1 { margin: 0 0 14px; font-size: 22px; color: #1e293b; }
.hint { font-size: 13.5px; color: #64748b; line-height: 1.7; margin: 0 0 12px; }
.hint.small { font-size: 12px; color: #94a3b8; margin-top: 10px; margin-bottom: 0; }
.hint b { color: #1e293b; }
.ipt-wrap { position: relative; margin-bottom: 8px; }
.ipt {
  width: 100%;
  height: 44px;
  box-sizing: border-box;
  padding: 0 54px 0 14px;
  border: 1px solid #dce3ef;
  border-radius: 10px;
  font-size: 14px;
  outline: none;
  background: #f6f8fc;
  color: #1e293b;
  transition: background-color .2s, border-color .2s, box-shadow .2s;
}
.ipt:hover { border-color: #c5d0e3; background: #f9fbff; }
.ipt:focus {
  background: #fff;
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--el-color-primary) 12%, transparent);
}
.ipt.is-error { border-color: #dc2626; }
.ipt.is-error:focus { box-shadow: 0 0 0 3px rgba(220, 38, 38, .12); }
.pwd-toggle {
  position: absolute; right: 10px; top: 50%; transform: translateY(-50%);
  border: none; background: transparent; padding: 4px 6px; border-radius: 6px;
  font-size: 12px; color: #64748b; cursor: pointer;
}
.pwd-toggle:hover { color: var(--el-color-primary); background: rgba(79, 70, 229, .06); }
.strength-row { display: flex; align-items: center; gap: 6px; margin: 2px 0 6px; }
.s-bar { flex: 1; height: 4px; border-radius: 999px; background: #e2e8f0; transition: background-color .2s; }
.s-label { width: 26px; text-align: right; font-size: 11.5px; font-weight: 500; }
.strength-row.lv-1 .s-bar.on { background: #d97706; }
.strength-row.lv-1 .s-label { color: #d97706; }
.strength-row.lv-2 .s-bar.on { background: var(--el-color-primary); }
.strength-row.lv-2 .s-label { color: var(--el-color-primary); }
.strength-row.lv-3 .s-bar.on { background: #059669; }
.strength-row.lv-3 .s-label { color: #059669; }
.rule-row { display: flex; flex-wrap: wrap; gap: 12px; font-size: 12px; color: #64748b; margin: 0 0 12px; }
.rule-row .ok { color: #059669; }
.match-hint { font-size: 12px; margin: -2px 0 10px; }
.match-hint.bad { color: #dc2626; }
.match-hint.good { color: #059669; }
.btn {
  width: 100%;
  height: 44px;
  padding: 0;
  margin-top: 4px;
  border: 0;
  border-radius: 10px;
  background: var(--el-color-primary);
  color: #fff;
  font-size: 14.5px;
  font-weight: 500;
  cursor: pointer;
  transition: filter .15s;
}
.btn:hover { filter: brightness(1.06); }
.btn:disabled { opacity: .6; cursor: default; }
.err { color: #dc2626; font-size: 13px; margin: 4px 0 10px; }
.err-box {
  color: #dc2626; font-size: 12.5px; margin: 2px 0 10px;
  padding: 8px 11px; border-radius: 8px;
  background: #fef2f2; border: 1px solid #fecaca;
}
.ok { color: #16a34a; font-size: 14px; margin: 4px 0 14px; }

html.dark .rp-page { background: #141426; }
html.dark .rp-card { background: #1b1b2e; border-color: #2c2c44; box-shadow: none; }
html.dark .rp-card h1 { color: #e5e7f0; }
html.dark .ipt { background: #23233a; border-color: #34345a; color: #e5e7f0; }
html.dark .ipt:hover { border-color: #464675; }
html.dark .ipt:focus { background: #1e1e34; border-color: var(--el-color-primary); }
html.dark .s-bar { background: #34345a; }
html.dark .rule-row { color: #94a3b8; }
html.dark .rule-row .ok, html.dark .match-hint.good { color: #34d399; }
html.dark .err-box { background: rgba(220, 38, 38, .14); border-color: rgba(248, 113, 113, .35); color: #fca5a5; }
html.dark .pwd-toggle { color: #a5a7bd; }
html.dark .pwd-toggle:hover { color: #c7d2fe; background: rgba(129, 140, 248, .14); }
html.dark .hint { color: #a5a7bd; }
html.dark .hint b { color: #e5e7f0; }
</style>
