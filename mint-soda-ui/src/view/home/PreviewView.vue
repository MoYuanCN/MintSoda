<template>
  <el-dialog append-to-body
      v-model="dialogVisible"
      center
      class="el-dialog-auto-width"
      :title="$t('preview')"
      @closed="resetPreview">
    <div class="items-content" v-loading="loading">
      <div class="items-select-container">
        <el-select v-model="selectedFilter" class="items-select" @change="clearSelection">
          <el-option
              v-for="filter in filters"
              :key="filter.label"
              :label="filter.label"
              :value="filter.label"/>
        </el-select>
        <el-input v-model="previewData.downloadPath" readonly/>
      </div>
      <div class="items-button-container">
        <el-button :disabled="!selectedItems.length" icon="Check" type="primary" @click="allowDownload">{{ $t('allowdownload') }}
        </el-button>
        <el-button :disabled="!selectedItems.length" icon="Close" @click="forbidDownload">{{ $t('forbiddownload') }}</el-button>
        <PopconfirmView :title="deleteConfirmTitle" @confirm="deleteTorrentCache">
          <template #reference>
            <el-button
                :disabled="!selectedDownloadedItems.length"
                :loading="deleteLoading"
                icon="Remove"
                type="danger">
              {{ $t('deletetorrent') }}
            </el-button>
          </template>
        </PopconfirmView>
      </div>
      <div class="items-table-container">
        <el-alert
            v-if="loadError"
            :closable="false"
            :description="loadError"
            :title="$t('previewloadfailed')"
            show-icon
            type="error"/>
        <el-table
            ref="tableRef"
            :data="visibleItems"
            :empty-text="emptyText"
            height="500"
            scrollbar-always-on
            size="small"
            stripe
            @selection-change="selectedItems = $event">
          <el-table-column type="selection" width="55" fixed/>
          <el-table-column :label="$t('episodes')" width="80" fixed>
            <template #default="{row}">
              <el-text size="small">{{ episodeText(row) }}</el-text>
            </template>
          </el-table-column>
          <el-table-column :label="$t('download-2')" min-width="100">
            <template #default="{row}">
              <el-tag v-if="isForbidden(row)" type="info">{{ $t('no') }}</el-tag>
              <el-tag v-else>{{ $t('yes') }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="$t('downloaded')" min-width="100">
            <template #default="{row}">
              <el-tag v-if="!row.hasDownloaded" type="info">{{ $t('no') }}</el-tag>
              <el-tag v-else>{{ $t('yes') }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="$t('mainrss')" min-width="80">
            <template #default="{row}">
              <el-tag v-if="!row.master" type="info">{{ $t('no') }}</el-tag>
              <el-tag v-else>{{ $t('yes') }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="$t('subgroup')" min-width="100">
            <template #default="{row}">
              <el-tag v-for="group in row.reverseMatchSubgroups || [row.subgroup]" :key="group" size="small">
                {{ group }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="$t('title')" min-width="400">
            <template #default="{row}">
              <el-text size="small">
                {{ row.title }}
              </el-text>
            </template>
          </el-table-column>
          <el-table-column :label="$t('rename')" min-width="280">
            <template #default="{row}">
              <el-text size="small">
                {{ row.reName }}
              </el-text>
            </template>
          </el-table-column>
          <el-table-column :label="$t('publishedat')" min-width="120">
            <template #default="{row}">
              <el-text size="small">
                {{ row.pubDate }}
              </el-text>
            </template>
          </el-table-column>
          <el-table-column label="InfoHash" min-width="200">
            <template #default="{row}">
              <el-text size="small">
                {{ row.infoHash }}
              </el-text>
            </template>
          </el-table-column>
          <el-table-column prop="formatSize" :label="$t('size')" width="120"/>
          <el-table-column :label="$t('torrent')" width="150">
            <template #default="{row}">
              <el-button bg size="small" text @click="copyTorrent(row.torrent)">{{ $t('copy') }}</el-button>
              <el-button bg icon="FolderOpened" size="small" text @click="showTorrentPath(row.torrentPath)">
                {{ $t('location') }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-alert
            v-if="omitAlertTitle"
            :closable="false"
            :title="omitAlertTitle"
            show-icon
            type="warning"/>
      </div>
    </div>
    <div class="flex items-footer">
      <span>{{ $t('nitems', {n: visibleItems.length}) }}</span>
      <div>
        <el-button v-if="loadError" bg icon="Refresh" text @click="loadPreview">{{ $t('retry') }}</el-button>
        <el-button bg icon="Close" text @click="dialogVisible = false">{{ $t('close') }}</el-button>
      </div>
    </div>
  </el-dialog>
</template>

<script setup>
import {useI18n} from "vue-i18n"
import {computed, ref} from "vue";
import {ElMessage, ElMessageBox} from "element-plus";
import PopconfirmView from "@/view/custom/PopconfirmView.vue";
import * as http from "@/js/http.js";
const {t} = useI18n()
const props = defineProps({
  ani: {
    type: Object,
    required: true
  }
})

const filters = [
  {
    label: t('all'),
    predicate: () => true
  },
  {
    label: t('downloaded'),
    predicate: item => item.hasDownloaded
  },
  {
    label: t('notdownloaded'),
    predicate: item => !item.hasDownloaded
  }
]

const createEmptyPreview = () => ({
  downloadPath: '',
  items: [],
  omitList: []
})

const dialogVisible = ref(false)
const loading = ref(false)
const loadError = ref('')
const deleteLoading = ref(false)
const selectedFilter = ref(filters[0].label)
const selectedItems = ref([])
const previewData = ref(createEmptyPreview())
const tableRef = ref()
let loadVersion = 0

const activeFilter = computed(() =>
    filters.find(filter => filter.label === selectedFilter.value) ?? filters[0]
)
const visibleItems = computed(() => previewData.value.items.filter(activeFilter.value.predicate))
const emptyText = computed(() => {
  if (loadError.value) {
    return ''
  }
  return previewData.value.items.length ? undefined : t('previewempty')
})
const selectedDownloadedItems = computed(() => selectedItems.value.filter(item => item.hasDownloaded))
const notDownloadEpisodes = computed(() => new Set(props.ani.notDownload ?? []))
const itemEpisodes = item => {
  const start = item.episode
  const end = item.episodeEnd
  if (end == null || end <= start) {
    return [start]
  }
  const episodes = []
  for (let episode = start; episode <= end; episode++) {
    episodes.push(episode)
  }
  return episodes
}
const episodeText = row => {
  const start = row.episode
  if (start == null) {
    return '-'
  }
  const end = row.episodeEnd
  return end != null && end > start ? `${start}-${end}` : `${start}`
}
const isForbidden = row => itemEpisodes(row).every(episode => notDownloadEpisodes.value.has(episode))
const deleteConfirmTitle = computed(() => t('deletentorrentcaches', {n: selectedDownloadedItems.value.length}))
const omitAlertTitle = computed(() => {
  const omitList = previewData.value.omitList
  return omitList.length ? t('missingepisodes', {list: omitList.slice(0, 10).join(', ')}) : ''
})

const fallbackCopy = value => {
  const input = document.createElement('input');
  input.value = value
  document.body.appendChild(input);
  input.select();
  const copied = document.execCommand('copy');
  document.body.removeChild(input);
  return copied
}

const copyTorrent = async value => {
  let copied = false
  try {
    if (!navigator.clipboard?.writeText) {
      throw new Error('Clipboard API is unavailable')
    }
    await navigator.clipboard.writeText(value)
    copied = true
  } catch {
    copied = fallbackCopy(value)
  }

  if (copied) {
    ElMessage.success(t('copied'))
  } else {
    ElMessage.error(t('copyfailed'))
  }
}

// 通过弹窗展示当前种子文件的完整路径，避免长路径挤占表格列宽。
const showTorrentPath = path => {
  ElMessageBox.alert(path || t('notorrentfiles'), t('torrentlocation'), {
    confirmButtonText: t('close'),
    center: true
  })
}

const clearSelection = () => {
  selectedItems.value = []
  tableRef.value?.clearSelection()
}

const resetPreview = () => {
  loadVersion++
  selectedFilter.value = filters[0].label
  previewData.value = createEmptyPreview()
  loadError.value = ''
  loading.value = false
  deleteLoading.value = false
  clearSelection()
}

const loadPreview = async () => {
  const currentVersion = ++loadVersion
  loading.value = true
  loadError.value = ''
  clearSelection()
  try {
    const source = props.ani
    const res = await http.previewAni(source)
    if (currentVersion !== loadVersion || source !== props.ani || !dialogVisible.value) {
      return
    }
    const data = res.data ?? {}
    if (Array.isArray(data.reverseMatchAssignments)) {
      // 预览可以展示重新选择的结果，但不能吞掉尚未保存的解除记忆操作。
      const pending = (props.ani.reverseMatchAssignments || []).filter(record => record?.infoHash === '')
      const key = record => {
        const offset = props.ani.reverseMatchSubgroupOffsets?.[record.subgroup] ?? 0
        return JSON.stringify([record.episode - (record.subgroupOffset ?? offset), record.subgroup])
      }
      const resetKeys = new Set(pending.map(key))
      const assignments = data.reverseMatchAssignments.filter(Boolean)
      props.ani.reverseMatchAssignments = pending.length
          ? [...assignments.filter(record => !resetKeys.has(key(record))), ...pending]
          : assignments
    }
    previewData.value = {
      ...createEmptyPreview(),
      ...data,
      items: data.items ?? [],
      omitList: data.omitList ?? []
    }
  } catch (error) {
    if (currentVersion === loadVersion) {
      previewData.value = createEmptyPreview()
      loadError.value = error?.message || t('previewloadfailed')
    }
  } finally {
    if (currentVersion === loadVersion) {
      loading.value = false
    }
  }
}

const show = () => {
  resetPreview()
  dialogVisible.value = true
  loadPreview()
}

const deleteTorrentCache = async () => {
  const infoHash = selectedDownloadedItems.value
      .map(item => item.infoHash)
      .filter(Boolean)
      .join(',')
  if (!infoHash) {
    return
  }

  deleteLoading.value = true
  try {
    const res = await http.deleteTorrent(props.ani.id, infoHash)
    ElMessage.success(res.message)
    if (dialogVisible.value) {
      await loadPreview()
    }
  } finally {
    deleteLoading.value = false
  }
}

const forbidDownload = () => {
  const episodes = new Set(props.ani.notDownload ?? [])
  selectedItems.value.forEach(item => itemEpisodes(item).forEach(episode => episodes.add(episode)))
  props.ani.notDownload = Array.from(episodes)
}

const allowDownload = () => {
  const selectedEpisodes = new Set(selectedItems.value.flatMap(itemEpisodes))
  props.ani.notDownload = (props.ani.notDownload ?? [])
      .filter(episode => !selectedEpisodes.has(episode))
}

defineExpose({show})
</script>

<style scoped>
.items-content {
  width: 100%;
}

.items-select-container {
  margin: 4px 0;
  display: flex;
  gap: 4px;
}

.items-select {
  flex: 0 0 120px;
}

.items-select-container :deep(.el-input) {
  min-width: 0;
}

.items-button-container {
  width: 100%;
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 8px;
  margin-bottom: 8px;
}

.items-button-container :deep(.el-button + .el-button) {
  margin-left: 0;
}

.items-table-container {
  padding: 0 12px;
}

.items-footer {
  margin-top: 12px;
  justify-content: space-between;
  align-items: center;
}
</style>
