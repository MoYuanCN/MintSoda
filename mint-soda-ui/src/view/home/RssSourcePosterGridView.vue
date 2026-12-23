<template>
  <div class="poster-wall">
    <div ref="gridEl" class="poster-grid" :class="{'is-loading': loading}">
      <template v-if="loading">
        <div v-for="idx in 12" :key="idx" class="sk-card" aria-hidden="true">
          <el-skeleton-item variant="image" class="sk-cover"/>
          <el-skeleton-item variant="text" class="sk-title"/>
        </div>
      </template>
      <template v-else>
        <template v-for="item in items" :key="item.id">
          <button
              type="button"
              class="poster-card"
              :class="{'is-active': selected === item.id, 'is-subscribed': item.exists}"
              :aria-expanded="selected === item.id"
              :aria-controls="panelId(item.id)"
              :aria-label="item.title"
              @click="emit('toggle', item.id)">
            <span class="poster-cover">
              <img v-if="item.cover" :src="proxyImage(item.cover)" :alt="item.title"
                   loading="lazy" decoding="async" @error="onImageError($event)"/>
              <span v-else class="poster-placeholder" aria-hidden="true">
                <el-icon><Picture/></el-icon>
              </span>
              <span class="poster-shade" aria-hidden="true"/>
              <span v-if="item.exists" class="poster-badge is-subscribed">{{ $t('subscribed') }}</span>
              <span v-if="item.score > 0" class="poster-badge is-score">
                <span class="poster-star">★</span>
                <span>{{ item.score.toFixed(1) }}</span>
              </span>
              <span v-if="selected === item.id" class="poster-badge is-selected" aria-hidden="true">
                <el-icon><Check/></el-icon>
              </span>
              <span class="poster-caption">
                <span class="poster-title" :title="item.title">{{ item.title }}</span>
              </span>
            </span>
          </button>
          <div v-if="selected === item.id" :id="panelId(item.id)" class="poster-panel" role="region">
            <span class="poster-caret" aria-hidden="true" :style="{left: `${caretLeft}px`}"/>
            <div class="poster-panel-head">
              <div class="poster-panel-heading">
                <span class="poster-panel-title" :title="item.title">{{ item.title }}</span>
                <span v-if="item.exists" class="poster-panel-tag is-subscribed">{{ $t('subscribed') }}</span>
                <span v-if="item.score > 0" class="poster-panel-tag is-score">★ {{ item.score.toFixed(1) }}</span>
              </div>
              <div class="poster-panel-actions">
                <el-tooltip v-if="item.url" :content="$t('openpage')" placement="top">
                  <el-button size="small" text bg icon="Right"
                             :aria-label="$t('openpage')" @click="emit('open', item.url)"/>
                </el-tooltip>
                <el-button size="small" text bg @click="emit('toggle', item.id)">
                  {{ $t('close') }}
                </el-button>
              </div>
            </div>
            <div class="poster-panel-body">
              <slot :item="item"/>
            </div>
          </div>
        </template>
        <div v-if="!items.length" class="poster-empty">
          <el-empty :description="$t('noresults')" :image-size="72"/>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import {nextTick, ref, useTemplateRef, watch} from "vue"
import {useResizeObserver} from "@vueuse/core"
import {Check, Picture} from "@element-plus/icons-vue"
import {proxyImage} from "@/js/global.js"

const props = defineProps({
  items: {type: Array, default: () => []},
  selected: {type: String, default: ''},
  loading: {type: Boolean, default: false}
})
const emit = defineEmits(['toggle', 'open'])

const caretLeft = ref(16)
const gridEl = useTemplateRef('gridEl')

const panelId = id => `poster-panel-${String(id).replace(/[^a-zA-Z0-9_-]/g, '_')}`

const onImageError = event => {
  event.target.style.display = 'none'
}

const updateCaret = () => {
  const grid = gridEl.value
  if (!grid) {
    return
  }
  const card = grid.querySelector('.poster-card.is-active')
  if (!card) {
    return
  }
  const raw = card.offsetLeft + card.offsetWidth / 2
  const max = Math.max(16, grid.clientWidth - 16)
  caretLeft.value = Math.min(Math.max(raw, 16), max)
}

useResizeObserver(gridEl, updateCaret)

watch(() => props.selected, () => {
  nextTick(() => {
    updateCaret()
    const panel = gridEl.value?.querySelector('.poster-panel')
    panel?.scrollIntoView({block: 'nearest', behavior: 'smooth'})
  })
}, {flush: 'post'})
</script>

<style scoped>
.poster-wall {
  min-width: 0;
}

.poster-grid {
  --poster-gap: 16px;
  --poster-max-columns: 6;
  position: relative;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(max(128px, calc((100% - (var(--poster-max-columns) - 1) * var(--poster-gap)) / var(--poster-max-columns))), 1fr));
  grid-auto-flow: row dense;
  gap: var(--poster-gap);
  padding: 2px 4px 6px 2px;
  align-content: start;
}

.sk-card,
.poster-card {
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.sk-card {
  gap: 8px;
}

.sk-cover,
.poster-cover {
  width: 100%;
  aspect-ratio: 2 / 3;
  border-radius: calc(var(--app-corner-radius) + 2px);
}

.sk-cover {
  height: auto;
}

.sk-title {
  width: 78%;
  height: 12px;
}

.poster-card {
  padding: 0;
  border: 0;
  background: none;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
}

.poster-card:focus-visible {
  outline: none;
}

.poster-cover {
  position: relative;
  display: block;
  overflow: hidden;
  isolation: isolate;
  background: var(--el-fill-color-light);
  border: 1px solid color-mix(in srgb, var(--el-border-color) 80%, transparent);
  box-shadow: 0 2px 10px -6px rgba(15, 23, 42, .35);
  transition: transform .24s cubic-bezier(.22, 1, .36, 1), box-shadow .24s ease, border-color .2s ease;
}

.poster-cover::after {
  content: "";
  position: absolute;
  inset: 0;
  border-radius: inherit;
  pointer-events: none;
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, .06);
}

.poster-cover img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform .4s cubic-bezier(.22, 1, .36, 1), filter .3s ease;
}

.poster-placeholder {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-text-color-placeholder);
  font-size: 28px;
  background: linear-gradient(145deg, var(--el-fill-color), var(--el-fill-color-light));
}

.poster-shade {
  position: absolute;
  inset: 0;
  z-index: 1;
  pointer-events: none;
  background: linear-gradient(180deg, rgba(0, 0, 0, .18) 0%, rgba(0, 0, 0, 0) 24%, rgba(0, 0, 0, 0) 50%, rgba(0, 0, 0, .62) 78%, rgba(0, 0, 0, .9) 100%);
  opacity: .92;
  transition: opacity .24s ease;
}

.poster-card:hover .poster-cover {
  border-color: color-mix(in srgb, var(--el-color-primary) 35%, var(--el-border-color));
  box-shadow: 0 16px 30px -12px rgba(15, 23, 42, .5);
  transform: translateY(-2px);
}

.poster-card:hover .poster-cover img {
  transform: scale(1.05);
}

.poster-card:focus-visible .poster-cover {
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 2px var(--el-bg-color-overlay), 0 0 0 4px color-mix(in srgb, var(--el-color-primary) 70%, transparent);
}

.poster-card.is-active .poster-cover {
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 2px var(--el-bg-color-overlay), 0 0 0 4px color-mix(in srgb, var(--el-color-primary) 65%, transparent), 0 16px 30px -12px rgba(15, 23, 42, .45);
  transform: translateY(-2px);
}

.poster-card.is-active .poster-shade {
  opacity: 1;
}

.poster-card.is-active .poster-title {
  color: #fff;
}

.poster-card.is-active .poster-cover::after {
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--el-color-primary) 25%, transparent);
}

.poster-badge {
  position: absolute;
  z-index: 3;
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 650;
  line-height: 1;
  backdrop-filter: blur(10px) saturate(140%);
  -webkit-backdrop-filter: blur(10px) saturate(140%);
}

.poster-badge.is-subscribed {
  top: 8px;
  left: 8px;
  color: #34d399;
  background: rgba(6, 40, 30, .68);
  border: 1px solid rgba(52, 211, 153, .42);
}

.poster-badge.is-score {
  top: 8px;
  right: 8px;
  gap: 2px;
  padding: 0 7px;
  color: #fbbf24;
  font-variant-numeric: tabular-nums;
  background: rgba(12, 16, 24, .66);
  border: 1px solid rgba(255, 255, 255, .16);
}

.poster-badge.is-selected {
  right: 8px;
  bottom: 8px;
  width: 22px;
  padding: 0;
  justify-content: center;
  color: #fff;
  font-size: 12px;
  background: var(--el-color-primary);
  border: 1px solid color-mix(in srgb, #fff 35%, transparent);
}

.poster-star {
  font-size: 10px;
  line-height: 1;
}

.poster-caption {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 2;
  padding: 34px 9px 9px;
  pointer-events: none;
  box-sizing: border-box;
}

.poster-title {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  font-size: 12.5px;
  font-weight: 600;
  line-height: 1.35;
  color: #f8fafc;
  text-shadow: 0 1px 3px rgba(0, 0, 0, .75);
  overflow-wrap: anywhere;
}

.poster-panel {
  grid-column: 1 / -1;
  position: relative;
  margin-top: 2px;
  padding: 12px 14px 14px;
  border-radius: calc(var(--app-corner-radius) + 2px);
  border: 1px solid color-mix(in srgb, var(--el-border-color) 85%, transparent);
  background-color: var(--el-bg-color-overlay);
  background-image: linear-gradient(var(--el-fill-color-lighter), var(--el-fill-color-lighter));
  box-shadow: 0 14px 32px -18px rgba(15, 23, 42, .45);
  animation: poster-panel-in .18s ease-out;
}

.poster-panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}

.poster-panel-heading {
  min-width: 0;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.poster-panel-title {
  min-width: 0;
  max-width: 100%;
  font-size: 14px;
  font-weight: 650;
  color: var(--el-text-color-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.poster-panel-tag {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 7px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  line-height: 1;
  flex-shrink: 0;
}

.poster-panel-tag.is-subscribed {
  color: #34d399;
  background: rgba(52, 211, 153, .14);
  border: 1px solid rgba(52, 211, 153, .28);
}

.poster-panel-tag.is-score {
  color: #fbbf24;
  font-variant-numeric: tabular-nums;
  background: rgba(251, 191, 36, .13);
  border: 1px solid rgba(251, 191, 36, .24);
}

.poster-panel-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.poster-panel-actions .el-button {
  margin-left: 0;
}

.poster-caret {
  position: absolute;
  top: -6px;
  width: 11px;
  height: 11px;
  margin-left: -5.5px;
  background-color: var(--el-bg-color-overlay);
  background-image: linear-gradient(var(--el-fill-color-lighter), var(--el-fill-color-lighter));
  border-left: 1px solid color-mix(in srgb, var(--el-border-color) 85%, transparent);
  border-top: 1px solid color-mix(in srgb, var(--el-border-color) 85%, transparent);
  border-top-left-radius: 2px;
  transform: rotate(45deg);
  pointer-events: none;
}

.poster-panel-body {
  min-width: 0;
}

.poster-empty {
  grid-column: 1 / -1;
  padding: 24px 0;
}

@keyframes poster-panel-in {
  from {
    opacity: 0;
    transform: translateY(-4px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@media (max-width: 900px) {
  .poster-grid {
    --poster-gap: 12px;
    --poster-max-columns: 5;
  }
}

@media (max-width: 600px) {
  .poster-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 10px 9px;
    padding: 2px 2px 6px;
  }

  .sk-cover,
  .poster-cover {
    border-radius: var(--el-border-radius-base);
  }

  .poster-badge {
    height: 18px;
    padding: 0 5px;
    font-size: 10px;
  }

  .poster-badge.is-subscribed {
    top: 5px;
    left: 5px;
  }

  .poster-badge.is-score {
    top: 5px;
    right: 5px;
  }

  .poster-badge.is-selected {
    right: 5px;
    bottom: 5px;
    width: 18px;
  }

  .poster-caption {
    padding: 24px 6px 6px;
  }

  .poster-title {
    font-size: 11.5px;
  }

  .poster-panel {
    padding: 10px 10px 12px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .poster-panel,
  .poster-cover,
  .poster-cover img {
    animation: none;
    transition: none;
  }
}
</style>