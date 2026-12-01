<template>
  <div v-if="attachments.length" class="attachment-grid">
    <template v-for="(item, index) in attachments" :key="item.url">
      <el-image
        v-if="item.type !== 'video'"
        class="attachment-item"
        :src="item.url"
        :preview-src-list="imageUrls"
        :initial-index="imageIndex(index)"
        fit="cover"
        preview-teleported
      >
        <template #error>
          <div class="attachment-fallback">图片加载失败</div>
        </template>
      </el-image>
      <button
        v-else
        class="attachment-item video-item"
        type="button"
        @click="openVideo(item.url)"
      >
        <video :src="item.url" muted playsinline preload="metadata"></video>
        <span class="play-mask"><el-icon><VideoPlay /></el-icon></span>
        <span class="file-name">{{ item.name }}</span>
      </button>
    </template>
  </div>
  <div v-else class="attachment-empty">{{ emptyText }}</div>

  <el-dialog v-model="videoVisible" width="min(780px, 90vw)" top="8vh" destroy-on-close>
    <video v-if="activeVideo" class="video-preview" :src="activeVideo" controls autoplay></video>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { VideoPlay } from '@element-plus/icons-vue'
import type { TicketAttachment } from '@/api/types'

const props = withDefaults(
  defineProps<{
    attachments: TicketAttachment[]
    emptyText?: string
  }>(),
  { emptyText: '暂无附件' }
)

const imageUrls = computed(() =>
  props.attachments.filter((item) => item.type !== 'video').map((item) => item.url)
)

function imageIndex(index: number): number {
  return props.attachments.slice(0, index).filter((item) => item.type !== 'video').length
}

const videoVisible = ref(false)
const activeVideo = ref('')

function openVideo(url: string) {
  activeVideo.value = url
  videoVisible.value = true
}
</script>

<style scoped>
.attachment-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}
.attachment-item {
  position: relative;
  display: block;
  width: 100%;
  aspect-ratio: 4 / 3;
  overflow: hidden;
  padding: 0;
  border: 1px solid var(--gbt-line);
  border-radius: 9px;
  background: #f4f8fb;
  cursor: zoom-in;
}
.attachment-item :deep(img) {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.video-item {
  cursor: pointer;
}
.video-item video {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.play-mask {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  color: #fff;
  font-size: 26px;
  background: rgba(6, 12, 20, 0.28);
  opacity: 0;
  transition: opacity 0.18s ease;
}
.video-item:hover .play-mask {
  opacity: 1;
}
.file-name {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 14px 6px 5px;
  overflow: hidden;
  color: #fff;
  background: linear-gradient(transparent, rgba(6, 12, 20, 0.62));
  font-size: 8px;
  text-align: left;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.attachment-fallback {
  display: grid;
  place-items: center;
  width: 100%;
  height: 100%;
  color: var(--gbt-faint);
  font-size: 10px;
}
.attachment-empty {
  padding: 24px 0;
  border: 1px dashed var(--gbt-line);
  border-radius: 9px;
  color: var(--gbt-faint);
  font-size: 11px;
  text-align: center;
}
.video-preview {
  display: block;
  width: 100%;
  max-height: 70vh;
  background: #07111a;
  border-radius: 10px;
}
</style>
