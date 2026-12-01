<template>
  <AuthShell
    brand-mark="GT"
    brand-name="GAMEBUG-TRIAGE"
    brand-sub="TRIAGE OPERATIONS"
    status-text="TRIAGE LINK ACTIVE"
    switch-label="玩家入口"
    switch-to="/login"
    eyebrow="ADMIN CONSOLE / B-SIDE"
    description="玩家自报分类只是线索。系统会结合分类体系与历史工单，给出建议分类、置信度和相似案例证据，由你最终确认。"
    node-label="05 / ADMIN"
    rail-left="TRIAGE OPERATIONS / INTERNAL"
    rail-right="RETRIEVE / SUGGEST / CONFIRM"
    footer-left="TRIAGE OPS / INTERNAL USE ONLY"
    footer-right="ADMIN TERMINAL / V0.4"
    :stats="[
      { value: '27', label: '叶子分类' },
      { value: '5', label: '相似案例证据' },
      { value: '1-click', label: '采纳建议' }
    ]"
  >
    <template #title>
      <h1>让每一条反馈，<br class="auth-break" />找到<em>正确</em>的分类。</h1>
    </template>

    <h2>进入分诊工作台</h2>
    <p class="sub">仅限运营与客服管理员。所有确认 / 纠正操作会记录审计信息。</p>

    <el-form
      ref="formRef"
      :model="form"
      :rules="rules"
      label-position="top"
      class="login-form"
      @keyup.enter="onSubmit"
    >
      <el-form-item label="管理员账号" prop="username">
        <el-input
          id="login-user"
          v-model="form.username"
          size="large"
          placeholder="请输入管理员账号"
          autocomplete="username"
        />
      </el-form-item>
      <el-form-item label="密码" prop="password">
        <el-input
          id="login-pass"
          v-model="form.password"
          size="large"
          type="password"
          show-password
          placeholder="请输入密码"
          autocomplete="current-password"
        />
      </el-form-item>
      <el-button
        id="btn-login"
        class="auth-submit"
        type="primary"
        native-type="button"
        :loading="submitting"
        @click="onSubmit"
      >
        {{ submitting ? '登录中…' : '进入工作台' }}
        <el-icon v-if="!submitting"><ArrowRight /></el-icon>
      </el-button>
    </el-form>

    <button class="demo-account" type="button" @click="fillDemo">
      <span class="demo-badge">DEMO</span>
      <span class="demo-creds">admin / admin123</span>
      <span class="demo-fill">点击填入</span>
    </button>

    <div class="auth-note">
      <span class="diamond">◇</span>
      <span>系统会记录每一次分类确认与纠正，用于后续效果评估与案例回流。</span>
    </div>
  </AuthShell>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { ArrowRight } from '@element-plus/icons-vue'
import AuthShell from '@/components/AuthShell.vue'
import { loginAdmin } from '@/api/auth'
import { errorMessage } from '@/api/http'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()
const formRef = ref<FormInstance>()
const submitting = ref(false)

const DEMO_PASSWORD = 'admin123'

const form = reactive({
  username: 'admin',
  password: DEMO_PASSWORD
})

const rules: FormRules = {
  username: [{ required: true, message: '请输入管理员账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

function fillDemo() {
  form.username = 'admin'
  form.password = DEMO_PASSWORD
  formRef.value?.clearValidate()
  ElMessage.success('已填入演示管理员账号')
}

async function onSubmit() {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    const token = await loginAdmin(form.username, form.password)
    authStore.setLogin('admin', token, form.username)
    ElMessage.success('登录成功')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/admin/tickets'
    await router.replace(redirect)
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.login-form {
  margin-top: 0;
}
</style>
