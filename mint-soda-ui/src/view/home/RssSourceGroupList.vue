<template>
  <div class="group-list">
    <el-skeleton v-if="loading" animated class="group-skeleton">
      <template #template>
        <div v-for="idx in 3" :key="idx" class="group-skeleton-row">
          <el-skeleton-item variant="rect" class="sk-checkbox"/>
          <div class="sk-main">
            <el-skeleton-item variant="text" class="sk-name"/>
            <el-skeleton-item variant="text" class="sk-date"/>
          </div>
          <el-skeleton-item variant="button" class="sk-action"/>
        </div>
      </template>
    </el-skeleton>
    <template v-else-if="groups && groups.length">
      <el-collapse v-model="expanded" accordion class="group-collapse">
        <el-collapse-item v-for="group in groups" :key="group.rss" :name="group.rss" class="group-item">
          <template #title>
            <div class="group-title-row">
              <span class="group-check" @click.stop>
                <el-checkbox :value="group.rss" @click.stop
                             @change="checked => emit('check', checked, group)"/>
              </span>
              <span class="group-label">
                <span class="group-name" :title="groupName(group)">{{ groupName(group) }}</span>
                <span v-if="groupDate(group)" class="group-date">{{ groupDate(group) }}</span>
              </span>
              <span v-if="tagsOf(group).length" class="group-tags">
                <span v-for="tag in tagsOf(group)" :key="tag" class="group-tag">{{ tag }}</span>
              </span>
              <span class="group-action">
                <el-button size="small" type="primary" plain icon="Plus" @click.stop="emit('add', group)">
                  {{ $t('add') }}
                </el-button>
              </span>
            </div>
          </template>
          <div v-if="expanded === group.rss" class="torrent-list">
            <div v-for="(ti, idx) in group.items || []" :key="idx" class="torrent-card">
              <div class="torrent-title">{{ ti.title }}</div>
              <div class="torrent-meta-row">
                <span class="torrent-meta">
                  <span v-if="ti.formatSize">{{ ti.formatSize }}</span>
                  <template v-if="ti.formatSize && itemDate(ti)"> · </template>
                  <span v-if="itemDate(ti)">{{ itemDate(ti) }}</span>
                </span>
                <span class="torrent-actions">
                  <el-tooltip :content="$t('copymagnet')" placement="top">
                    <el-button size="small" :icon="DocumentCopy" text bg
                               :aria-label="$t('copymagnet')" @click="emit('copy', ti.magnet)"/>
                  </el-tooltip>
                  <el-tooltip v-if="ti.torrent" :content="$t('downloadtorrent')" placement="top">
                    <el-button size="small" :icon="DownloadIcon" text bg
                               :aria-label="$t('downloadtorrent')" @click="emit('open', ti.torrent)"/>
                  </el-tooltip>
                </span>
              </div>
            </div>
            <div v-if="!(group.items && group.items.length)" class="group-empty">{{ $t('noresults') }}</div>
          </div>
        </el-collapse-item>
      </el-collapse>
    </template>
    <div v-else class="group-empty">{{ $t('noresults') }}</div>
  </div>
</template>

<script setup>
import {ref} from "vue"
import {DocumentCopy, Download as DownloadIcon} from "@element-plus/icons-vue";

const expanded = ref('')
const props = defineProps({
  groups: {type: Array, default: () => []},
  loading: {type: Boolean, default: false},
  nameKey: {type: String, default: 'label'},
  groupDate: {type: Function, default: () => ''},
  itemDate: {type: Function, default: () => ''}
})

const emit = defineEmits(['add', 'check', 'copy', 'open'])

const groupName = group => group?.[props.nameKey] || ''

const tagsOf = group => {
  const tags = group?.groupRegex?.tags
  return Array.isArray(tags) ? tags : []
}
</script>

<style scoped>
.group-list {
  min-height: 44px;
}

.group-collapse {
  --el-collapse-header-height: 48px;
  --el-collapse-header-bg-color: transparent;
  --el-collapse-content-bg-color: transparent;
}

.group-item :deep(.el-collapse-item__header) {
  border-bottom: none;
  border-radius: 9px;
  padding: 0 10px;
  background: color-mix(in srgb, var(--el-fill-color-light) 55%, transparent);
  transition: background-color 0.16s ease;
}

.group-item :deep(.el-collapse-item__header:hover) {
  background: var(--el-fill-color-light);
}

.group-item :deep(.el-collapse-item__header > .el-collapse-item__title) {
  min-width: 0;
  flex: 1;
  display: flex;
  align-items: center;
  overflow: hidden;
}

.group-item :deep(.el-collapse-item__wrap) {
  border-bottom: none;
}

.group-item :deep(.el-collapse-item__content) {
  padding: 10px 4px 12px;
}

.group-title-row {
  width: 100%;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  padding-right: 10px;
}

.group-check {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
}

.group-label {
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 1;
  text-align: start;
}

.group-name {
  max-width: 200px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.group-date {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}

.group-tags {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
  flex-shrink: 0;
}

.group-tag {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 7px;
  border-radius: 6px;
  font-size: 11px;
  font-weight: 550;
  color: var(--el-color-primary);
  background: color-mix(in srgb, var(--el-color-primary) 12%, transparent);
}

.group-action {
  display: flex;
  align-items: center;
  flex-shrink: 0;
}

.torrent-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.torrent-card {
  padding: 10px 12px;
  border-radius: 9px;
  border: 1px solid var(--el-border-color-lighter);
  background: color-mix(in srgb, var(--el-fill-color-light) 40%, transparent);
}

.torrent-title {
  font-size: 12.5px;
  font-weight: 550;
  line-height: 1.45;
  color: var(--el-text-color-primary);
  overflow-wrap: anywhere;
}

.torrent-meta-row {
  margin-top: 6px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.torrent-meta {
  font-family: "SFMono-Regular", "JetBrains Mono", Consolas, monospace;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-secondary);
}

.torrent-actions {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.group-empty {
  padding: 12px;
  text-align: center;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.group-skeleton {
  padding: 4px 0;
}

.group-skeleton-row {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 48px;
  margin-bottom: 8px;
  padding: 0 12px;
  border-radius: 9px;
  border: 1px solid var(--el-border-color-lighter);
  background: color-mix(in srgb, var(--el-fill-color-light) 45%, transparent);
}

.sk-checkbox {
  width: 15px;
  height: 15px;
  border-radius: 4px;
  flex-shrink: 0;
}

.sk-main {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 10px;
}

.sk-name {
  width: 110px;
  height: 14px;
}

.sk-date {
  width: 68px;
  height: 12px;
}

.sk-action {
  width: 56px;
  height: 24px;
  border-radius: 6px;
  flex-shrink: 0;
}

@media (max-width: 900px) {
  .group-tags {
    display: none;
  }
}
</style>