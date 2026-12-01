<template>
  <div class="player-page">
    <div class="player-grid-bg" aria-hidden="true"></div>

    <header class="player-topbar">
      <BrandMark mark="星" name="星轨纪元" sub="BUG FEEDBACK" small />
      <span class="service-chip">客服中心</span>
      <div class="topbar-spacer"></div>
      <span class="topbar-note">工单会在 24 小时内处理</span>
      <el-dropdown trigger="click" @command="onCommand">
        <button class="account-btn" type="button">
          <el-avatar :size="28" class="player-avatar">{{ avatarText }}</el-avatar>
          <span>{{ displayName }}</span>
          <el-icon><ArrowDown /></el-icon>
        </button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="logout">
              <el-icon><SwitchButton /></el-icon>
              退出登录
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </header>

    <main class="feedback-shell">
      <section class="feedback-heading gbt-rise">
        <div class="gbt-eyebrow">REPORT A BUG / 01</div>
        <h1>提交 Bug 反馈</h1>
        <p>尽量描述清楚「在什么场景、做了什么、发生了什么」。截图和视频会帮我们更快定位问题。</p>
      </section>

      <div class="feedback-layout">
        <el-card class="form-card gbt-rise" shadow="never">
          <el-form
            ref="formRef"
            :model="form"
            :rules="rules"
            label-position="top"
            class="feedback-form"
            @submit.prevent
          >
            <section class="form-section first">
              <h2 class="form-section-title"><span>01</span> 问题信息</h2>

              <el-form-item label="Bug 标题" prop="title">
                <el-input
                  id="bug-title"
                  v-model="form.title"
                  size="large"
                  maxlength="80"
                  placeholder="一句话描述问题"
                />
              </el-form-item>

              <el-form-item label="问题描述" prop="content">
                <el-input
                  id="bug-content"
                  v-model="form.content"
                  type="textarea"
                  :rows="5"
                  maxlength="500"
                  show-word-limit
                  resize="none"
                  placeholder="在什么场景、做了什么、发生了什么？"
                />
              </el-form-item>

              <div class="form-two">
                <el-form-item label="平台" prop="platform">
                  <el-radio-group v-model="form.platform" class="platform-group">
                    <el-radio-button value="Android">Android</el-radio-button>
                    <el-radio-button value="iOS">iOS</el-radio-button>
                    <el-radio-button value="PC">PC</el-radio-button>
                  </el-radio-group>
                </el-form-item>
                <el-form-item label="客户端版本" prop="appVersion">
                  <el-input id="bug-version" v-model="form.appVersion" placeholder="例如 1.8.3" />
                </el-form-item>
              </div>
            </section>

            <section class="form-section">
              <h2 class="form-section-title"><span>02</span> 问题分类</h2>
              <el-form-item prop="playerCategoryCode" class="category-form-item">
                <div v-loading="categoriesLoading" class="category-grid">
                  <el-radio-group v-model="form.playerCategoryCode" class="category-radio-group">
                    <el-radio
                      v-for="item in categories"
                      :key="item.code"
                      :value="item.code"
                      class="category-radio"
                    >
                      <span class="category-radio-name">{{ item.name }}</span>
                    </el-radio>
                  </el-radio-group>
                </div>
              </el-form-item>
              <div class="form-tip">
                <span class="tip-icon">◆</span>
                <span>分类拿不准？选一个最接近的即可。系统会根据描述帮你校正，运营最终确认。</span>
              </div>
            </section>

            <section class="form-section">
              <h2 class="form-section-title">
                <span>03</span> 截图 / 视频
                <em class="upload-count">{{ files.length }} / 9</em>
              </h2>

              <el-upload
                ref="uploadRef"
                drag
                multiple
                :auto-upload="false"
                :show-file-list="false"
                :limit="9"
                accept="image/jpeg,image/png,image/webp,image/gif,video/mp4,video/quicktime"
                class="feedback-upload"
                :on-change="onFileChange"
                :on-exceed="onExceed"
              >
                <div class="upload-inner">
                  <div class="upload-icon"><el-icon><UploadFilled /></el-icon></div>
                  <strong>拖拽截图或视频到这里，或点击上传</strong>
                  <small>支持 JPG / PNG / WEBP / GIF / MP4 / MOV，最多 9 个文件，单个不超过 50MB</small>
                </div>
              </el-upload>

              <div v-if="files.length" class="local-file-grid">
                <div v-for="(item, index) in files" :key="item.key" class="local-file">
                  <video v-if="item.type === 'video'" :src="item.url" muted playsinline preload="metadata"></video>
                  <img v-else :src="item.url" :alt="item.name" />
                  <div class="local-file-name">{{ item.name }}</div>
                  <button class="local-file-remove" type="button" @click="removeFile(index)">
                    <el-icon><Close /></el-icon>
                  </button>
                </div>
              </div>
            </section>

            <div class="form-actions">
              <div class="submit-hint">提交后将自动进入 <b>AI 预分诊</b>，运营会尽快确认。</div>
              <el-button
                type="primary"
                size="large"
                :loading="submitting"
                class="submit-btn"
                @click="submit"
              >
                {{ submitting ? 'AI 分诊中，请稍候…' : '提交反馈' }}
              </el-button>
            </div>
          </el-form>
        </el-card>

        <aside class="feedback-side">
          <el-card class="side-card gbt-rise" shadow="never">
            <h3>提交后会发生什么</h3>
            <div class="step-list">
              <div class="step-item">
                <span class="step-num">1</span>
                <div><strong>收到工单</strong><p>系统生成唯一工单号，进入分诊队列。</p></div>
              </div>
              <div class="step-item">
                <span class="step-num">2</span>
                <div><strong>AI 预分诊</strong><p>结合历史工单和分类知识，给出建议分类。</p></div>
              </div>
              <div class="step-item">
                <span class="step-num">3</span>
                <div><strong>运营确认</strong><p>管理员确认或纠正分类，问题进入处理流程。</p></div>
              </div>
            </div>
          </el-card>

          <el-card class="side-card tip-card gbt-rise" shadow="never">
            <h3>提交小贴士</h3>
            <div class="tip-box">
              <strong>截图和视频放一起上传即可。</strong><br />
              视频建议控制在 30 秒内，能看清复现步骤最有帮助。
            </div>
          </el-card>
        </aside>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules, type UploadFile } from 'element-plus'
import { ArrowDown, Close, SwitchButton, UploadFilled } from '@element-plus/icons-vue'
import BrandMark from '@/components/BrandMark.vue'
import { getPlayerCategories } from '@/api/categories'
import { getPlayerInfo, logoutPlayer } from '@/api/auth'
import { http, errorMessage } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import type { BugCategory } from '@/api/types'

interface LocalFile {
  key: string
  name: string
  type: 'image' | 'video'
  size: number
  file: File
  url: string
}

const router = useRouter()
const authStore = useAuthStore()
const formRef = ref<FormInstance>()
const uploadRef = ref()
const categories = ref<BugCategory[]>([])
const categoriesLoading = ref(false)
const files = ref<LocalFile[]>([])
const submitting = ref(false)
const displayName = ref(authStore.playerName || 'player01')

const form = reactive({
  title: '',
  content: '',
  platform: 'Android',
  appVersion: '1.8.3',
  playerCategoryCode: ''
})

const rules: FormRules = {
  title: [{ required: true, message: '请填写 Bug 标题', trigger: 'blur' }],
  content: [{ required: true, message: '请填写问题描述', trigger: 'blur' }],
  platform: [{ required: true, message: '请选择平台', trigger: 'change' }],
  appVersion: [{ required: true, message: '请填写客户端版本', trigger: 'blur' }],
  playerCategoryCode: [{ required: true, message: '请选择一个最接近的问题分类', trigger: 'change' }]
}

const avatarText = computed(() => {
  const name = displayName.value || 'P'
  const last = /\d$/.test(name) ? name.slice(-1) : ''
  return `${name.slice(0, 1).toUpperCase()}${last}`
})

onMounted(async () => {
  categoriesLoading.value = true
  try {
    categories.value = await getPlayerCategories()
    if (!form.playerCategoryCode && categories.value.length) {
      form.playerCategoryCode = categories.value[0].code
    }
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    categoriesLoading.value = false
  }

  try {
    const info = await getPlayerInfo()
    displayName.value = info.nickname || info.username
    localStorage.setItem('gbt_user_name', displayName.value)
  } catch {
    // 用户信息接口失败不阻断提单
  }
})

onBeforeUnmount(() => {
  files.value.forEach((item) => URL.revokeObjectURL(item.url))
})

function isImageType(type: string) {
  return type.startsWith('image/')
}

function onFileChange(uploadFile: UploadFile) {
  const raw = uploadFile.raw
  if (!raw) return
  if (files.value.length >= 9) {
    ElMessage.warning('最多上传 9 个文件')
    uploadRef.value?.clearFiles()
    return
  }
  const isImage = isImageType(raw.type) || /\.(jpe?g|png|webp|gif)$/i.test(raw.name)
  const isVideo = raw.type === 'video/mp4' || raw.type === 'video/quicktime' || /\.(mp4|mov)$/i.test(raw.name)
  if (!isImage && !isVideo) {
    ElMessage.warning(`${raw.name} 不是支持的图片或视频格式`)
    uploadRef.value?.clearFiles()
    return
  }
  if (raw.size > 50 * 1024 * 1024) {
    ElMessage.warning(`${raw.name} 超过 50MB，已跳过`)
    uploadRef.value?.clearFiles()
    return
  }
  if (files.value.some((item) => item.name === raw.name && item.size === raw.size)) {
    ElMessage.warning(`${raw.name} 已添加`)
    uploadRef.value?.clearFiles()
    return
  }
  const type: 'image' | 'video' = isVideo ? 'video' : 'image'
  files.value.push({
    key: `${raw.name}-${raw.size}-${Date.now()}`,
    name: raw.name,
    type,
    size: raw.size,
    file: raw,
    url: URL.createObjectURL(raw)
  })
  uploadRef.value?.clearFiles()
  ElMessage.success(`已添加 ${raw.name}`)
}

function onExceed() {
  ElMessage.warning('最多上传 9 个文件')
}

function removeFile(index: number) {
  const item = files.value[index]
  if (item) URL.revokeObjectURL(item.url)
  files.value.splice(index, 1)
}

async function submit() {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    const payload = new FormData()
    payload.append('title', form.title)
    payload.append('content', form.content)
    payload.append('platform', form.platform)
    payload.append('appVersion', form.appVersion)
    payload.append('playerCategoryCode', form.playerCategoryCode)
    files.value.forEach((item) => payload.append('attachments', item.file, item.name))

    const result = await http.post<{ ticketNo: string; status: string }>(
      '/user/feedback',
      payload,
      { timeout: 180000 }
    )
    ElMessage.success('反馈已提交，AI 正在分诊')
    await router.push({
      name: 'feedback-success',
      query: {
        ticketNo: result.ticketNo,
        category: form.playerCategoryCode
      }
    })
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    submitting.value = false
  }
}

async function onCommand(command: string) {
  if (command !== 'logout') return
  try {
    await ElMessageBox.confirm('退出后需要重新登录，确定退出吗？', '退出登录', {
      confirmButtonText: '退出',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await logoutPlayer()
  } catch {
    // 本地登出继续
  } finally {
    authStore.logout('player')
    await router.replace('/login')
  }
}
</script>

<style scoped>
.player-page {
  position: relative;
  min-height: 100vh;
  overflow-x: hidden;
}
.player-grid-bg {
  position: fixed;
  inset: 0;
  pointer-events: none;
  z-index: 0;
  background-image:
    linear-gradient(rgba(14, 124, 134, 0.04) 1px, transparent 1px),
    linear-gradient(90deg, rgba(14, 124, 134, 0.04) 1px, transparent 1px);
  background-size: 64px 64px;
  mask-image: radial-gradient(ellipse at 50% 0%, black 0%, transparent 72%);
}
.player-topbar {
  position: sticky;
  top: 0;
  z-index: 20;
  height: 72px;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 0 clamp(20px, 4vw, 54px);
  border-bottom: 1px solid rgba(220, 228, 238, 0.85);
  background: rgba(255, 255, 255, 0.78);
  backdrop-filter: blur(16px);
}
.service-chip {
  padding: 4px 9px;
  border: 1px solid rgba(14, 124, 134, 0.22);
  border-radius: 999px;
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.05);
  font-size: 10px;
}
.topbar-spacer {
  flex: 1;
}
.topbar-note {
  color: var(--gbt-faint);
  font-size: 10.5px;
}
.account-btn {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 4px 0;
  border: 0;
  background: transparent;
  color: var(--gbt-text);
  font-size: 11px;
}
.account-btn .el-icon {
  color: var(--gbt-faint);
  font-size: 11px;
}
.player-avatar {
  background: linear-gradient(135deg, #0e7c86, #19a0a8);
  color: #fff;
  font-size: 10px;
}

.feedback-shell {
  position: relative;
  z-index: 1;
  width: min(1120px, calc(100vw - 48px));
  margin: 0 auto;
  padding: 44px 0 64px;
}
.feedback-heading {
  margin-bottom: 28px;
}
.feedback-heading h1 {
  margin: 9px 0 10px;
  font-family: var(--gbt-font-display);
  font-size: clamp(34px, 3.6vw, 46px);
  line-height: 1.12;
  letter-spacing: -0.03em;
}
.feedback-heading p {
  margin: 0;
  color: var(--gbt-muted);
  font-size: 13px;
  line-height: 1.8;
}
.feedback-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: 20px;
  align-items: start;
}
.form-card {
  border-radius: var(--gbt-radius-lg);
}
.form-card :deep(.el-card__body) {
  padding: 28px 30px;
}
.feedback-form {
  margin: 0;
}
.form-section {
  padding: 24px 0 4px;
  border-top: 1px solid var(--gbt-line-soft);
}
.form-section.first {
  padding-top: 0;
  border-top: 0;
}
.form-section-title {
  display: flex;
  align-items: center;
  gap: 9px;
  margin: 0 0 18px;
  font-family: var(--gbt-font-display);
  font-size: 16px;
  letter-spacing: 0.01em;
}
.form-section-title > span {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border-radius: 7px;
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.08);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
}
.upload-count {
  margin-left: auto;
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
  font-style: normal;
  font-weight: 400;
}
.form-two {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px;
}
.platform-group :deep(.el-radio-button__inner) {
  min-width: 92px;
  border-color: var(--gbt-line);
  color: var(--gbt-muted);
  background: #fff;
}
.platform-group :deep(.el-radio-button__original-radio:checked + .el-radio-button__inner) {
  color: var(--gbt-brand);
  border-color: rgba(14, 124, 134, 0.34);
  background: rgba(14, 124, 134, 0.06);
  box-shadow: -1px 0 0 0 rgba(14, 124, 134, 0.34);
}
.category-form-item :deep(.el-form-item__content) {
  display: block;
}
.category-grid {
  min-height: 132px;
}
.category-radio-group {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  width: 100%;
}
.category-radio {
  width: 100%;
  height: 38px;
  margin: 0 !important;
  padding: 0 10px;
  border: 1px solid var(--gbt-line);
  border-radius: 8px;
  background: #fff;
  transition: border-color 0.16s ease, background 0.16s ease;
}
.category-radio:hover {
  border-color: rgba(14, 124, 134, 0.34);
  background: rgba(14, 124, 134, 0.025);
}
.category-radio :deep(.el-radio__input) {
  display: none;
}
.category-radio :deep(.el-radio__label) {
  padding: 0;
  color: var(--gbt-muted);
  font-size: 11px;
  line-height: 36px;
}
.category-radio.is-checked {
  border-color: rgba(14, 124, 134, 0.42);
  background: rgba(14, 124, 134, 0.06);
}
.category-radio.is-checked :deep(.el-radio__label) {
  color: var(--gbt-brand);
  font-weight: 600;
}
.form-tip {
  display: flex;
  gap: 7px;
  margin-top: 12px;
  color: var(--gbt-faint);
  font-size: 10.5px;
  line-height: 1.7;
}
.tip-icon {
  color: var(--gbt-brand);
}
.feedback-upload {
  width: 100%;
}
.feedback-upload :deep(.el-upload) {
  width: 100%;
}
.feedback-upload :deep(.el-upload-dragger) {
  width: 100%;
  padding: 26px 20px;
  border: 1px dashed rgba(14, 124, 134, 0.26);
  border-radius: 12px;
  background: rgba(14, 124, 134, 0.025);
  transition: border-color 0.18s ease, background 0.18s ease;
}
.feedback-upload :deep(.el-upload-dragger:hover) {
  border-color: rgba(14, 124, 134, 0.5);
  background: rgba(14, 124, 134, 0.05);
}
.upload-inner {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}
.upload-icon {
  color: var(--gbt-brand);
  font-size: 24px;
}
.upload-inner strong {
  color: var(--gbt-text);
  font-size: 12px;
  font-weight: 500;
}
.upload-inner small {
  color: var(--gbt-faint);
  font-size: 9.5px;
}
.local-file-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin-top: 12px;
}
.local-file {
  position: relative;
  aspect-ratio: 4 / 3;
  overflow: hidden;
  border: 1px solid var(--gbt-line);
  border-radius: 9px;
  background: #f4f8fb;
}
.local-file img,
.local-file video {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.local-file-name {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 14px 6px 5px;
  overflow: hidden;
  color: #fff;
  background: linear-gradient(transparent, rgba(6, 12, 20, 0.62));
  font-size: 8px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.local-file-remove {
  position: absolute;
  top: 5px;
  right: 5px;
  width: 20px;
  height: 20px;
  display: grid;
  place-items: center;
  padding: 0;
  border: 0;
  border-radius: 50%;
  color: #fff;
  background: rgba(6, 12, 20, 0.52);
  font-size: 10px;
}
.form-actions {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-top: 26px;
  padding-top: 20px;
  border-top: 1px solid var(--gbt-line-soft);
}
.submit-hint {
  flex: 1;
  color: var(--gbt-faint);
  font-size: 10.5px;
}
.submit-hint b {
  color: var(--gbt-orange);
  font-weight: 500;
}
.submit-btn {
  min-width: 144px;
}
.feedback-side {
  display: grid;
  gap: 18px;
}
.side-card {
  border-radius: var(--gbt-radius-lg);
}
.side-card :deep(.el-card__body) {
  padding: 22px 22px 20px;
}
.side-card h3 {
  margin: 0 0 18px;
  font-family: var(--gbt-font-display);
  font-size: 15px;
}
.step-list {
  display: grid;
  gap: 15px;
}
.step-item {
  display: flex;
  gap: 10px;
}
.step-num {
  width: 20px;
  height: 20px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 50%;
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.09);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
}
.step-item strong {
  display: block;
  color: var(--gbt-text);
  font-size: 11.5px;
  font-weight: 600;
}
.step-item p {
  margin: 4px 0 0;
  color: var(--gbt-faint);
  font-size: 10px;
  line-height: 1.65;
}
.tip-box {
  padding: 14px 15px;
  border: 1px solid rgba(217, 119, 6, 0.16);
  border-radius: 9px;
  color: #8a5a13;
  background: rgba(217, 119, 6, 0.05);
  font-size: 10.5px;
  line-height: 1.75;
}
.tip-box strong {
  color: var(--gbt-orange);
  font-weight: 600;
}
@media (max-width: 1000px) {
  .feedback-layout {
    grid-template-columns: 1fr;
  }
  .feedback-side {
    display: none;
  }
}
@media (max-width: 720px) {
  .feedback-shell {
    width: calc(100vw - 32px);
    padding-top: 28px;
  }
  .player-topbar {
    height: 62px;
    gap: 8px;
    padding: 0 16px;
  }
  .topbar-note,
  .service-chip {
    display: none;
  }
  .form-card :deep(.el-card__body) {
    padding: 20px 18px;
  }
  .form-two {
    grid-template-columns: 1fr;
    gap: 0;
  }
  .category-radio-group {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .local-file-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .form-actions {
    flex-direction: column;
    align-items: stretch;
  }
  .submit-btn {
    width: 100%;
  }
}
</style>
