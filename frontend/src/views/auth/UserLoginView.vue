<template>
  <AuthShell
    brand-mark="星"
    brand-name="星轨纪元"
    brand-sub="BUG FEEDBACK TERMINAL"
    status-text="SYSTEM ONLINE"
    switch-label="管理员入口"
    switch-to="/admin/login"
    eyebrow="PLAYER SUPPORT / C-SIDE"
    description="不用研究复杂的 Bug 分类。把遇到的问题告诉我们，系统会结合历史工单与分类知识，帮运营更快定位问题。"
    node-label="01 / PLAYER"
    rail-left="SECURE FEEDBACK CHANNEL"
    rail-right="RAG / CLASSIFY / CONFIRM"
    footer-left="© 星轨纪元运营组"
    footer-right="FEEDBACK TERMINAL / V0.4"
    :stats="[
      { value: '24h', label: '平均首次响应' },
      { value: '93%', label: '反馈已归档' },
      { value: '1 次', label: '只需提交一次' }
    ]"
  >
    <template #title>
      <h1>你的反馈，<br class="auth-break" />值得被<em>正确</em>分类。</h1>
    </template>

    <h2>进入反馈中心</h2>
    <p class="sub">使用你的游戏通行证登录。提交后可在游戏内客服记录中查看处理进度。</p>

    <el-form
      ref="formRef"
      :model="form"
      :rules="rules"
      label-position="top"
      class="login-form"
      @keyup.enter="onSubmit"
    >
      <el-form-item label="玩家账号" prop="username">
        <el-input
          id="login-user"
          v-model="form.username"
          size="large"
          placeholder="请输入玩家账号"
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
        {{ submitting ? '登录中…' : '进入反馈中心' }}
        <el-icon v-if="!submitting"><ArrowRight /></el-icon>
      </el-button>
    </el-form>

    <button class="demo-account" type="button" @click="fillDemo">
      <span class="demo-badge">DEMO</span>
      <span class="demo-creds">player01 / 123456</span>
      <span class="demo-fill">点击填入</span>
    </button>

    <div class="auth-note">
      <span class="diamond">◇</span>
      <span>账号与游戏通行证同步。若忘记密码，请前往游戏内客服中心找回。</span>
    </div>
  </AuthShell>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { ArrowRight } from '@element-plus/icons-vue'
import AuthShell from '@/components/AuthShell.vue'
import { loginPlayer } from '@/api/auth'
import { errorMessage } from '@/api/http'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()
const formRef = ref<FormInstance>()
const submitting = ref(false)

const form = reactive({
  username: 'player01',
  password: '123456'
})

const rules: FormRules = {
  username: [{ required: true, message: '请输入玩家账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

function fillDemo() {
  form.username = 'player01'
  form.password = '123456'
  formRef.value?.clearValidate()
  ElMessage.success('已填入演示账号')
}

async function onSubmit() {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    const token = await loginPlayer(form.username, form.password)
    authStore.setLogin('player', token, form.username)
    ElMessage.success('登录成功')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/feedback'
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
