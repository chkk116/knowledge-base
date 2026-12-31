<script setup>
/**
 * 移动端「编辑个人资料」页（/m/profile/edit）
 * - 支持更换头像（上传图片 / 选择默认头像 / 重置默认）+ 待审头像持久提示
 * - 支持修改显示昵称、个人简介、性别，保存后实时更新 auth.user
 * - 支持修改登录密码
 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../../store/auth'
import { me, updateProfile, emailStatus, sendEmailCode, verifyEmailCode, unbindEmailApi } from '../../api/auth'
import { uploadFile } from '../../api/file'
import { changePassword } from '../../api/kb'
import { DEFAULT_AVATARS } from '../../utils/defaultAvatars'
import { resolveUrl } from '../../utils/runtimeBase'
import { errMsg } from '../../utils/errMsg'

const router = useRouter()
const auth = useAuthStore()

const displayName = ref('')
const bio = ref('')
const gender = ref('')
const avatar = ref('')
const avatarAtLoad = ref('')
const avatarPending = ref('')
const localPreview = ref('')
const showDefaultPicker = ref(false)
const fileInput = ref(null)

const uploading = ref(false)
const saving = ref(false)
const tip = ref('')
const tipErr = ref(false)

// 安全邮箱绑定与邮件通知
const emailAddr = ref('')
const emailVerified = ref(false)
const emailNotify = ref(false)
const mailConfigured = ref(true)
const emailCode = ref('')
const emailCodeSent = ref(false)
const sendingCode = ref(false)
const verifyingCode = ref(false)
const unbindingEmail = ref(false)

async function loadEmail() {
  try {
    const { data } = await emailStatus()
    emailAddr.value = data.email || ''
    emailVerified.value = !!data.verified
    emailNotify.value = !!data.notifyEnabled
    mailConfigured.value = data.mailConfigured !== false
  } catch { /* ignore */ }
}

const EMAIL_RE = /^[A-Za-z0-9_%+-]+(?:\.[A-Za-z0-9_%+-]+)*@(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\.)+(?:[A-Za-z]{2,63}|[Xx][Nn]--[A-Za-z0-9-]{2,59})$/
function isValidEmail(raw) {
  const s = (raw || '').trim()
  const at = s.indexOf('@')
  return s.length <= 254 && at > 0 && at <= 64 && EMAIL_RE.test(s)
}
const emailValid = computed(() => isValidEmail(emailAddr.value))
const emailInvalidHint = computed(() => !!emailAddr.value.trim() && !emailValid.value)

async function doSendEmailCode() {
  const addr = emailAddr.value.trim()
  if (sendingCode.value) return
  if (!isValidEmail(addr)) {
    tip.value = '请输入有效的邮箱地址（例如 name@example.com）'
    tipErr.value = true
    return
  }
  sendingCode.value = true
  try {
    await sendEmailCode(addr)
    emailCodeSent.value = true
    tip.value = '验证码已发送，请查收邮箱'
    tipErr.value = false
  } catch (err) {
    tip.value = errMsg(err, '发送验证码失败')
    tipErr.value = true
  } finally {
    sendingCode.value = false
  }
}

async function doVerifyEmail() {
  const addr = emailAddr.value.trim()
  const c = emailCode.value.replace(/\D/g, '').trim()
  if (verifyingCode.value) return
  if (!isValidEmail(addr) || c.length !== 6) {
    tip.value = '请输入有效邮箱与 6 位数字验证码'
    tipErr.value = true
    return
  }
  verifyingCode.value = true
  try {
    await verifyEmailCode(addr, c)
    const { data: meData } = await me()
    auth.setProfile(meData)
    emailVerified.value = true
    emailCodeSent.value = false
    emailCode.value = ''
    tip.value = '安全邮箱绑定成功'
    tipErr.value = false
  } catch (err) {
    tip.value = errMsg(err, '验证码验证失败')
    tipErr.value = true
  } finally {
    verifyingCode.value = false
  }
}

async function doUnbindEmail() {
  if (unbindingEmail.value) return
  unbindingEmail.value = true
  try {
    await unbindEmailApi()
    const { data: meData } = await me()
    auth.setProfile(meData)
    emailVerified.value = false
    emailNotify.value = false
    emailAddr.value = ''
    emailCodeSent.value = false
    emailCode.value = ''
    tip.value = '已解绑安全邮箱'
    tipErr.value = false
  } catch (err) {
    tip.value = errMsg(err, '解绑失败')
    tipErr.value = true
  } finally {
    unbindingEmail.value = false
  }
}

async function toggleEmailNotify() {
  const next = !emailNotify.value
  emailNotify.value = next
  try {
    const { data } = await updateProfile({ emailNotifyEnabled: next })
    auth.setProfile(data)
  } catch (err) {
    emailNotify.value = !next
    tip.value = errMsg(err, '设置保存失败')
    tipErr.value = true
  }
}

// 修改密码弹层
const showPwd = ref(false)
const oldPwd = ref('')
const newPwd = ref('')
const confirmPwd = ref('')
const showOldPwd = ref(false)
const showNewPwd = ref(false)
const showConfirmPwd = ref(false)
const pwdBusy = ref(false)
const pwdErr = ref('')
const pwdHasLen = computed(() => newPwd.value.length >= 8)
const pwdKinds = computed(() => {
  const s = newPwd.value
  return [/[A-Za-z]/.test(s), /\d/.test(s), /[^A-Za-z0-9]/.test(s)].filter(Boolean).length
})
const pwdHasKinds = computed(() => pwdKinds.value >= 2)
const pwdStrength = computed(() => {
  if (!newPwd.value) return 0
  if (newPwd.value.length >= 10 && pwdKinds.value >= 3) return 3
  if (pwdHasLen.value && pwdHasKinds.value) return 2
  return 1
})
const pwdStrengthLabel = computed(() => ['', '偏弱', '中', '强'][pwdStrength.value] || '')
const pwdMismatch = computed(() => confirmPwd.value.length > 0 && confirmPwd.value !== newPwd.value)
const pwdMatchOk = computed(() => confirmPwd.value.length > 0 && newPwd.value.length > 0 && confirmPwd.value === newPwd.value)

const previewUrl = computed(() => {
  if (localPreview.value) return localPreview.value
  return avatar.value ? resolveUrl(avatar.value) : ''
})
const initial = computed(() => (displayName.value || auth.user?.username || '?').charAt(0).toUpperCase())

function syncFromUser(u) {
  if (!u) return
  displayName.value = u.displayName || u.username || ''
  bio.value = u.bio || ''
  gender.value = u.gender || ''
  avatar.value = u.avatar || ''
  avatarAtLoad.value = avatar.value
  avatarPending.value = u.avatarPending || ''
}

onMounted(async () => {
  syncFromUser(auth.user)
  loadEmail()
  try {
    const { data } = await me()
    auth.setProfile(data)
    syncFromUser(data)
  } catch { /* 弱网沿用内存态 */ }
})

function pickFile() {
  fileInput.value?.click()
}

async function onFileChange(e) {
  const input = e.target
  const file = input.files && input.files[0]
  input.value = ''
  if (!file) return
  if (!file.type.startsWith('image/')) {
    tip.value = '请选择图片文件'
    tipErr.value = true
    return
  }
  if (file.size > 8 * 1024 * 1024) {
    tip.value = '图片大小不能超过 8MB'
    tipErr.value = true
    return
  }
  uploading.value = true
  tip.value = '正在上传头像…'
  tipErr.value = false
  try { localPreview.value = URL.createObjectURL(file) } catch { /* ignore */ }
  try {
    const { data } = await uploadFile(file)
    const url = data?.data?.url || data?.url || ''
    if (!url) throw new Error('未返回图片地址')
    avatar.value = url
    tip.value = '头像已上传，点击「保存修改」提交审核'
    tipErr.value = false
  } catch (err) {
    localPreview.value = ''
    tip.value = '头像上传失败：' + errMsg(err, '请重试')
    tipErr.value = true
  } finally {
    uploading.value = false
  }
}

function selectDefault(url) {
  localPreview.value = ''
  avatar.value = url
  showDefaultPicker.value = false
  tip.value = '已选择新头像，点击「保存修改」提交'
  tipErr.value = false
}

function resetAvatar() {
  localPreview.value = ''
  avatar.value = ''
  tip.value = '已恢复默认首字头像，点击「保存修改」立即生效'
  tipErr.value = false
}

async function save() {
  const dn = displayName.value.trim()
  if (!dn) {
    tip.value = '昵称不能为空'
    tipErr.value = true
    return
  }
  if (saving.value || uploading.value) return
  saving.value = true
  tip.value = ''
  tipErr.value = false
  try {
    const payload = {
      displayName: dn,
      bio: bio.value.trim().slice(0, 200),
      gender: gender.value,
    }
    if (avatar.value !== avatarAtLoad.value) {
      payload.avatar = avatar.value
    }
    const { data } = await updateProfile(payload)
    auth.setProfile(data)
    syncFromUser(data)
    if (!data.avatarPending) localPreview.value = ''
    tipErr.value = false
    tip.value = data.avatarPending
      ? '资料已保存；新头像已提交审核，通过前对外仍展示原头像，请勿重复提交'
      : '个人资料已保存并同步'
    window.__kbMsg?.success?.(data.avatarPending ? '资料已保存，头像待审' : '资料已更新')
  } catch (err) {
    tip.value = errMsg(err, '保存失败，请稍后重试')
    tipErr.value = true
  } finally {
    saving.value = false
  }
}

async function submitPwd() {
  pwdErr.value = ''
  if (!oldPwd.value) { pwdErr.value = '请输入当前密码'; return }
  if (newPwd.value.length < 8) { pwdErr.value = '新密码长度至少 8 位'; return }
  const kinds = [/[A-Za-z]/.test(newPwd.value), /\d/.test(newPwd.value), /[^A-Za-z0-9]/.test(newPwd.value)].filter(Boolean).length
  if (kinds < 2) { pwdErr.value = '新密码需包含字母、数字、符号中的至少两类'; return }
  if (newPwd.value !== confirmPwd.value) { pwdErr.value = '两次输入的新密码不一致'; return }
  pwdBusy.value = true
  try {
    // 业务失败是 HTTP 200 + { ok:false, error }（原密码错误等），不判 ok 会误报成功（N183）
    const r = await changePassword(oldPwd.value, newPwd.value)
    if (r && r.data && r.data.ok === false) throw new Error(r.data.error || '修改密码失败')
    showPwd.value = false
    oldPwd.value = ''
    newPwd.value = ''
    confirmPwd.value = ''
    // 改密后旧 token（含当前会话）已被后端作废：立即回登录页，不留死令牌
    auth.logout()
    router.replace('/login')
    window.__kbMsg?.success?.('密码已修改，请使用新密码重新登录')
  } catch (err) {
    pwdErr.value = errMsg(err, '修改密码失败')
  } finally {
    pwdBusy.value = false
  }
}

const GENDERS = [
  { value: '', label: '不填' },
  { value: '男', label: '男' },
  { value: '女', label: '女' },
  { value: '保密', label: '保密' },
]
</script>

<template>
  <div class="pe">
    <header class="pe-head">
      <button class="m-header-act" type="button" @click="router.back()">
        <el-icon :size="20"><ArrowLeft /></el-icon>
      </button>
      <div class="pe-title">个人资料</div>
      <button class="pe-save-top" type="button" :disabled="saving || uploading" @click="save">
        {{ saving ? '保存中…' : '保存' }}
      </button>
    </header>

    <div class="pe-body">
      <!-- 头像编辑卡 -->
      <section class="pe-card pe-avatar-card">
        <div class="av-wrap" @click="pickFile">
          <img v-if="previewUrl" :src="previewUrl" class="av-img" alt="" />
          <span v-else class="av-init">{{ initial }}</span>
          <span class="av-cam"><el-icon :size="14"><Camera /></el-icon></span>
        </div>
        <input ref="fileInput" type="file" accept="image/*" hidden @change="onFileChange" />

        <div class="av-btns">
          <button class="av-btn primary" type="button" :disabled="uploading || saving" @click="pickFile">
            {{ uploading ? '上传中…' : '上传头像' }}
          </button>
          <button class="av-btn" type="button" :disabled="uploading || saving" @click="showDefaultPicker = !showDefaultPicker">
            {{ showDefaultPicker ? '收起默认' : '默认头像' }}
          </button>
          <button v-if="avatar || localPreview" class="av-btn" type="button" :disabled="uploading || saving" @click="resetAvatar">
            重置
          </button>
        </div>

        <div v-if="showDefaultPicker" class="av-grid">
          <button
            v-for="a in DEFAULT_AVATARS"
            :key="a.url"
            type="button"
            class="av-opt"
            :class="{ on: avatar === a.url }"
            :title="a.label"
            @click="selectDefault(a.url)"
          >
            <img :src="a.url" alt="" />
          </button>
        </div>

        <div v-if="avatarPending" class="pe-pending">
          新头像正在审核中，通过前对外仍展示当前头像，审核结果会通过站内通知告知您，无需重复上传。
        </div>
      </section>

      <!-- 基本信息表单 -->
      <section class="pe-card pe-form">
        <div class="f-row ro">
          <span class="f-lb">登录账号</span>
          <span class="f-ro">@{{ auth.user?.username }}</span>
        </div>

        <label class="f-field">
          <span class="f-lb">显示昵称</span>
          <input v-model="displayName" class="f-inp" type="text" maxlength="32" placeholder="输入显示名称" />
        </label>

        <label class="f-field">
          <div class="f-lb-row">
            <span class="f-lb">个人简介</span>
            <span class="f-cnt">{{ bio.length }}/200</span>
          </div>
          <textarea v-model="bio" class="f-ta" rows="3" maxlength="200" placeholder="一句话介绍自己…" />
        </label>

        <div class="f-field">
          <span class="f-lb">性别</span>
          <div class="f-seg">
            <button
              v-for="g in GENDERS"
              :key="g.value"
              type="button"
              class="seg-btn"
              :class="{ on: gender === g.value }"
              @click="gender = g.value"
            >
              {{ g.label }}
            </button>
          </div>
        </div>
      </section>

      <div v-if="tip" class="pe-tip" :class="{ err: tipErr }">{{ tip }}</div>

      <button class="pe-submit" type="button" :disabled="saving || uploading" @click="save">
        {{ saving ? '保存中…' : '保存修改' }}
      </button>

      <!-- 安全邮箱与邮件通知 -->
      <section class="pe-card pe-form">
        <div class="f-lb-row">
          <span class="f-ro">安全邮箱与邮件通知</span>
          <span class="f-cnt">{{ emailVerified ? '已绑定' : '未绑定' }}</span>
        </div>
        <template v-if="emailVerified">
          <div class="f-lb-row">
            <span class="f-ro">{{ emailAddr }}</span>
            <button class="av-btn" type="button" :disabled="unbindingEmail" @click="doUnbindEmail">
              {{ unbindingEmail ? '解绑中…' : '解绑' }}
            </button>
          </div>
          <div class="f-lb-row">
            <span class="f-lb">站内通知同步发邮件</span>
            <button class="av-btn" :class="{ primary: emailNotify }" type="button" @click="toggleEmailNotify">
              {{ emailNotify ? '已开启' : '未开启' }}
            </button>
          </div>
        </template>
        <template v-else-if="!mailConfigured">
          <span class="f-cnt">管理员尚未配置邮件服务，暂无法绑定邮箱</span>
        </template>
        <template v-else>
          <div style="display:flex;gap:8px">
            <input
              v-model="emailAddr"
              class="f-inp"
              style="flex:1"
              type="email"
              placeholder="输入邮箱（如 name@example.com）"
              @input="() => { if (emailCodeSent) { emailCodeSent = false; emailCode = '' } }"
            />
            <button class="av-btn" type="button" :disabled="!emailValid || sendingCode" @click="doSendEmailCode">
              {{ sendingCode ? '发送中' : (emailCodeSent ? '重发' : '发验证码') }}
            </button>
          </div>
          <span v-if="emailInvalidHint" class="f-cnt" style="color:#dc2626">请输入有效的邮箱地址（例如 name@example.com）</span>
          <div v-if="emailCodeSent" style="display:flex;gap:8px">
            <input
              v-model="emailCode"
              class="f-inp"
              style="flex:1"
              maxlength="6"
              inputmode="numeric"
              placeholder="输入 6 位数字验证码"
              @input="emailCode = emailCode.replace(/\D/g, '').slice(0, 6)"
            />
            <button class="av-btn primary" type="button" :disabled="!emailValid || emailCode.length !== 6 || verifyingCode" @click="doVerifyEmail">
              {{ verifyingCode ? '验证中' : '绑定' }}
            </button>
          </div>
        </template>
      </section>

      <section class="pe-card">
        <button class="pe-pwd-row" type="button" @click="pwdErr = ''; showPwd = true">
          <span>修改登录密码</span>
          <el-icon><Right /></el-icon>
        </button>
      </section>
    </div>

    <!-- 修改密码弹层 -->
    <div v-if="showPwd" class="pe-mask" @click.self="!pwdBusy && (showPwd = false)">
      <div class="pe-modal">
        <div class="pe-modal-title">修改登录密码</div>
        <div class="pe-modal-sub">改密后全部设备需使用新密码重新登录</div>
        <div class="pe-pwd-wrap">
          <input v-model="oldPwd" class="f-inp pe-pwd-inp" :type="showOldPwd ? 'text' : 'password'" placeholder="当前密码" autocomplete="current-password" />
          <button type="button" class="pe-pwd-eye" @click="showOldPwd = !showOldPwd">{{ showOldPwd ? '隐藏' : '显示' }}</button>
        </div>
        <div class="pe-pwd-wrap">
          <input v-model="newPwd" class="f-inp pe-pwd-inp" :type="showNewPwd ? 'text' : 'password'" placeholder="新密码（至少 8 位，含两类字符）" autocomplete="new-password" @input="pwdErr = ''" />
          <button type="button" class="pe-pwd-eye" @click="showNewPwd = !showNewPwd">{{ showNewPwd ? '隐藏' : '显示' }}</button>
        </div>
        <div v-if="newPwd" class="pe-strength" :class="'lv-' + pwdStrength">
          <span v-for="i in 3" :key="i" class="ps-bar" :class="{ on: i <= pwdStrength }" />
          <span class="ps-label">{{ pwdStrengthLabel }}</span>
        </div>
        <div class="pe-rules">
          <span :class="{ ok: pwdHasLen }">{{ pwdHasLen ? '✓' : '·' }} 至少 8 位</span>
          <span :class="{ ok: pwdHasKinds }">{{ pwdHasKinds ? '✓' : '·' }} 字母/数字/符号至少两类</span>
        </div>
        <div class="pe-pwd-wrap">
          <input v-model="confirmPwd" class="f-inp pe-pwd-inp" :class="{ 'is-err': pwdMismatch }" :type="showConfirmPwd ? 'text' : 'password'" placeholder="确认新密码" autocomplete="new-password" @input="pwdErr = ''" />
          <button type="button" class="pe-pwd-eye" @click="showConfirmPwd = !showConfirmPwd">{{ showConfirmPwd ? '隐藏' : '显示' }}</button>
        </div>
        <div v-if="pwdMismatch" class="pe-match bad">两次输入的新密码不一致</div>
        <div v-else-if="pwdMatchOk" class="pe-match good">✓ 两次输入一致</div>
        <div v-if="pwdErr" class="pe-tip err">{{ pwdErr }}</div>
        <div class="pe-modal-acts">
          <button class="av-btn" type="button" :disabled="pwdBusy" @click="showPwd = false">取消</button>
          <button class="av-btn primary" type="button" :disabled="pwdBusy" @click="submitPwd">
            {{ pwdBusy ? '提交中…' : '确认修改' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.pe { min-height: 100vh; background: var(--m-bg); padding-bottom: 32px; }
.pe-head {
  position: sticky; top: 0; z-index: 10;
  display: flex; align-items: center; justify-content: space-between;
  padding: calc(env(safe-area-inset-top, 0px) + 8px) 12px 10px;
  background: var(--m-card); border-bottom: 1px solid var(--m-border);
}
.pe-title { font-size: 16px; font-weight: 600; color: var(--m-text); }
.pe-save-top {
  border: none; background: transparent; color: var(--m-primary);
  font-size: 14.5px; font-weight: 600; padding: 6px 8px;
}
.pe-save-top:disabled { opacity: .45; }
.pe-body { padding: 14px 16px; display: flex; flex-direction: column; gap: 14px; }
.pe-card {
  background: var(--m-card); border: 1px solid var(--m-border);
  border-radius: 14px; padding: 16px;
}
.pe-avatar-card { display: flex; flex-direction: column; align-items: center; gap: 12px; }
.av-wrap {
  position: relative; width: 82px; height: 82px; border-radius: 50%;
  background: color-mix(in srgb, var(--m-primary) 12%, transparent);
  display: flex; align-items: center; justify-content: center;
  cursor: pointer; border: 1px solid var(--m-border);
}
.av-img { width: 100%; height: 100%; border-radius: 50%; object-fit: cover; }
.av-init { font-size: 30px; font-weight: 700; color: var(--m-primary); }
.av-cam {
  position: absolute; right: 0; bottom: 0; width: 26px; height: 26px; border-radius: 50%;
  background: var(--m-primary); color: #fff; border: 2px solid var(--m-card);
  display: flex; align-items: center; justify-content: center;
}
.av-btns { display: flex; gap: 8px; flex-wrap: wrap; justify-content: center; }
.av-btn {
  border: 1px solid var(--m-border); background: var(--m-card-2); color: var(--m-text);
  border-radius: 9px; padding: 7px 14px; font-size: 13px; font-weight: 500;
}
.av-btn.primary { background: var(--m-primary); color: #fff; border-color: var(--m-primary); }
.av-btn:disabled { opacity: .5; }
.av-grid {
  width: 100%; display: grid; grid-template-columns: repeat(5, 1fr); gap: 8px;
  padding-top: 6px;
}
.av-opt {
  aspect-ratio: 1; border-radius: 50%; padding: 2px;
  border: 2px solid transparent; background: var(--m-card-2); overflow: hidden;
}
.av-opt.on { border-color: var(--m-primary); }
.av-opt img { width: 100%; height: 100%; border-radius: 50%; object-fit: cover; display: block; }
.pe-pending {
  width: 100%; box-sizing: border-box;
  background: #fffbeb; border: 1px solid #fde68a; color: #b45309;
  border-radius: 10px; padding: 9px 12px; font-size: 12px; line-height: 1.5;
}
.pe-form { display: flex; flex-direction: column; gap: 14px; }
.f-row.ro {
  display: flex; justify-content: space-between; align-items: center;
  padding-bottom: 12px; border-bottom: 1px solid var(--m-border);
}
.f-ro { font-size: 13.5px; font-weight: 500; color: var(--m-text); }
.f-field { display: flex; flex-direction: column; gap: 6px; }
.f-lb-row { display: flex; justify-content: space-between; align-items: center; }
.f-lb { font-size: 13px; color: var(--m-text-sub); font-weight: 500; }
.f-cnt { font-size: 11.5px; color: var(--m-text-dim); }
.f-inp, .f-ta {
  width: 100%; box-sizing: border-box;
  border: 1px solid var(--m-border); border-radius: 10px;
  background: var(--m-card-2); color: var(--m-text);
  padding: 10px 12px; font-size: 14px; outline: none; font-family: inherit;
}
.f-inp:focus, .f-ta:focus { border-color: var(--m-primary); background: var(--m-card); }
.f-seg { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
.seg-btn {
  border: 1px solid var(--m-border); background: var(--m-card-2); color: var(--m-text-sub);
  border-radius: 999px; padding: 7px 0; font-size: 13px;
}
.seg-btn.on {
  border-color: var(--m-primary); color: var(--m-primary); font-weight: 600;
  background: color-mix(in srgb, var(--m-primary) 12%, transparent);
}
.pe-tip {
  border-radius: 10px; padding: 10px 12px; font-size: 12.5px; line-height: 1.5;
  background: #ecfdf5; color: #047857;
}
.pe-tip.err { background: #fef2f2; color: #dc2626; }
.pe-submit {
  width: 100%; border: none; border-radius: 12px; padding: 13px;
  background: var(--m-primary); color: #fff; font-size: 15px; font-weight: 600;
}
.pe-submit:disabled { opacity: .55; }
.pe-pwd-row {
  width: 100%; border: none; background: transparent; padding: 0;
  display: flex; align-items: center; justify-content: space-between;
  font-size: 14px; font-weight: 500; color: var(--m-text);
}
.pe-mask {
  position: fixed; inset: 0; z-index: 60; background: rgba(0, 0, 0, .45);
  display: flex; align-items: center; justify-content: center; padding: 20px;
}
.pe-modal {
  width: 100%; max-width: 360px; background: var(--m-card); border-radius: 16px;
  padding: 18px; display: flex; flex-direction: column; gap: 10px;
}
.pe-modal-title { font-size: 16px; font-weight: 600; color: var(--m-text); }
.pe-modal-sub { font-size: 12px; color: var(--m-text-dim); margin: -6px 0 4px; }
.pe-pwd-wrap { position: relative; }
.pe-pwd-inp { padding-right: 52px; }
.pe-pwd-inp.is-err { border-color: #dc2626; }
.pe-pwd-eye {
  position: absolute; right: 8px; top: 50%; transform: translateY(-50%);
  border: none; background: transparent; padding: 4px 6px;
  font-size: 12px; color: var(--m-text-sub);
}
.pe-strength { display: flex; align-items: center; gap: 6px; margin-top: -2px; }
.ps-bar { flex: 1; height: 4px; border-radius: 999px; background: var(--m-border); }
.ps-label { width: 26px; text-align: right; font-size: 11px; font-weight: 500; }
.pe-strength.lv-1 .ps-bar.on { background: #d97706; }
.pe-strength.lv-1 .ps-label { color: #d97706; }
.pe-strength.lv-2 .ps-bar.on { background: var(--m-primary); }
.pe-strength.lv-2 .ps-label { color: var(--m-primary); }
.pe-strength.lv-3 .ps-bar.on { background: #059669; }
.pe-strength.lv-3 .ps-label { color: #059669; }
.pe-rules { display: flex; flex-wrap: wrap; gap: 10px; font-size: 11.5px; color: var(--m-text-dim); margin-top: -4px; }
.pe-rules .ok, .pe-match.good { color: #059669; }
.pe-match { font-size: 11.5px; margin-top: -4px; }
.pe-match.bad { color: #dc2626; }
.pe-modal-acts { display: flex; justify-content: flex-end; gap: 8px; margin-top: 6px; }
</style>
