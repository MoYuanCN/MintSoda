<template>
  <BatchAdditionView ref="batchAdditionRef" v-model="batchAdditionDialogVisible" :items="batchAdditionItems"
                     type="mikan"
                     @done="batchDone"/>
  <el-dialog append-to-body v-model="matchDialogVisible" align-center center :title="$t('match')" width="auto" @close="cancelBatchMatch">
    <div class="match-content">
      <el-radio-group v-model="addAni.match">
        <div v-for="regexItems in regexList" class="match-item">
          <el-radio :label="JSON.stringify(regexItems)"
                    :value="JSON.stringify(regexItems.map(it => it.regex))">
            <el-tag v-if="regexItems.length" v-for="regexItem in regexItems" class="tag-margin">
              {{ regexItem.label }}
            </el-tag>
            <el-tag v-else type="success">{{ $t('all') }}</el-tag>
          </el-radio>
        </div>
      </el-radio-group>
    </div>
    <div class="dialog-footer">
      <el-button icon="Check" @click="confirmMatch" text bg>{{ $t('ok') }}
      </el-button>
    </div>
  </el-dialog>
  <el-dialog append-to-body v-model="dialogVisible" center class="rss-source-dialog" title="Mikan"
             width="min(920px, calc(100vw - 24px))">
    <el-checkbox-group v-model="rssList">
      <div class="content-wrapper">
        <div class="source-toolbar">
          <div class="search-header">
            <el-input v-model:model-value="text" clearable :placeholder="$t('enteratitletosearch')"
                      prefix-icon="Search"
                      @clear="()=>{
                        text = ''
                        search()
                      }"
                      @keyup.enter="search"/>
            <el-button :loading="searchLoading" bg icon="Search" text @click="search">{{ $t('search') }}</el-button>
          </div>
          <div class="source-actions">
            <el-select v-if="data.seasons.length" v-model:model-value="seasonSelect" class="season-select"
                       :disabled="text.length > 0 || loading"
                       @change="change">
              <el-option v-for="season in data.seasons" :key="season['seasonLabel']"
                         :label="season['seasonLabel']" :value="season['seasonLabel']"/>
            </el-select>
            <el-button :disabled="rssList.length < 1" bg icon="Plus" text @click="batchAddition">
              {{ rssList.length ? `${$t('batchadd')} (${rssList.length})` : $t('batchadd') }}
            </el-button>
            <el-segmented v-model="viewMode" :options="VIEW_MODE_OPTIONS" class="view-mode-switch"
                          @change="selectName = ''">
              <template #default="{ item }">
                <el-tooltip :content="item.label" placement="top" :show-after="300">
                  <span class="view-mode-option" :aria-label="item.label">
                    <el-icon><component :is="item.icon"/></el-icon>
                  </span>
                </el-tooltip>
              </template>
            </el-segmented>
          </div>
        </div>
        <div v-loading="loading" class="scroll-container">
          <el-tabs v-model="activeName" class="week-tabs">
            <el-tab-pane v-for="week in data.weeks" :key="week.weekLabel"
                         :label="week.weekLabel" :name="week.weekLabel" lazy>
              <el-scrollbar class="week-pane-scrollbar">
                <RssSourcePosterGridView v-if="viewMode === 'grid'"
                                         :items="posterItems(week.items)"
                                         :selected="selectName"
                                         :loading="loading"
                                         v-slot="{ item }"
                                         @toggle="togglePoster"
                                         @open="open">
                  <RssSourceGroupList :groups="groups[item.id]" :loading="groupLoading === item.id"
                                      name-key="label"
                                      :group-date="group => group['updateDay'] || ''"
                                      :item-date="ti => ti['createdAt'] || ''"
                                      @add="callback"
                                      @check="batchGroupChange"
                                      @copy="copy"
                                      @open="openUrl"/>
                </RssSourcePosterGridView>
                <div v-else class="collapse-content">
                  <el-collapse accordion @change="collapseChange">
                    <el-collapse-item v-for="it in week.items" :key="it.url" :name="it.url" class="anime-row">
                      <template #title>
                        <div class="anime-row-title">
                          <img v-if="it['cover']" :src="proxyImage(it['cover'])" class="cover"
                               loading="lazy" @click.stop="open(it.url)"/>
                          <div class="anime-row-main">
                            <span class="title-text" :title="it.title">{{ it.title }}</span>
                          </div>
                          <div class="anime-row-badges">
                            <span v-if="it['score'] > 0" class="score-pill">★ {{ Number(it['score']).toFixed(1) }}</span>
                            <span v-if="it['exists']" class="exists-pill">{{ $t('subscribed') }}</span>
                          </div>
                        </div>
                      </template>
                      <RssSourceGroupList v-if="selectName === it.url" :groups="groups[it.url]"
                                          :loading="groupLoading === it.url"
                                          name-key="label"
                                          :group-date="group => group['updateDay'] || ''"
                                          :item-date="ti => ti['createdAt'] || ''"
                                          @add="callback"
                                          @check="batchGroupChange"
                                          @copy="copy"
                                          @open="openUrl"/>
                    </el-collapse-item>
                  </el-collapse>
                </div>
              </el-scrollbar>
            </el-tab-pane>
          </el-tabs>
        </div>
      </div>
    </el-checkbox-group>
  </el-dialog>
</template>

<script setup>
import {useI18n} from "vue-i18n"
import {ref} from "vue";
import {ElMessage} from "element-plus";
import {Grid, List} from "@element-plus/icons-vue";
import {useLocalStorage} from "@vueuse/core";
import {proxyImage} from "@/js/global.js";
import * as http from "@/js/http.js";
import BatchAdditionView from './BatchAdditionView.vue'
import RssSourceGroupList from './RssSourceGroupList.vue'
import RssSourcePosterGridView from './RssSourcePosterGridView.vue'
const {t} = useI18n()
// 回填模式由编辑订阅和备用 RSS 场景显式启用，默认保持新增订阅流程。
const props = defineProps({
  fillMode: {type: Boolean, default: false}
})

const VIEW_MODE_OPTIONS = [
  {value: 'list', label: t('listmode'), icon: List},
  {value: 'grid', label: t('posterwallmode'), icon: Grid}
]
const viewMode = useLocalStorage('rss-source-view-mode', 'list')

// 批量添加订阅
let rssList = ref([]);
let batchAdditionItems = ref([])

let groupLoading = ref('')
let activeName = ref("")
let dialogVisible = ref(false)
let loading = ref(false)
let data = ref({
  'seasons': [],
  'items': [],
  'weeks': []
})

let seasonSelect = ref('')

let show = (ani) => {
  seasonSelect.value = ''
  dialogVisible.value = true
  text.value = ''
  selectName.value = ''
  groups.value = {}
  data.value = {
    'seasons': [],
    'items': [],
    'weeks': []
  }
  rssList.value = []
  batchMatchMap.value = {}
  searchAni(ani)
  list(text.value)
}

let searchAni = ani => {
  if (!ani) {
    return
  }

  if (ani.url) {
    let url = new URL(ani.url);
    let searchParams = url.searchParams;
    let mikanId = searchParams.get("bangumiId");
    if (mikanId) {
      text.value = `id: ${mikanId}`
      return
    }
  }

  let title = ani.mikanTitle ? ani.mikanTitle : ani.title
  title = title.replace(/ ?\((19|20)\d{2}\)/g, "").trim()
  title = title.replace(/ ?\[tmdbid=(\d+)]/g, "").trim()
  if (title.length > 2) {
    text.value = title
  }
}

let text = ref('')

let searchLoading = ref(false)
let search = () => {
  if (text.value.length === 1) {
    ElMessage.error(t("searchrequiresatleasttwocharacters"))
    return
  }
  searchLoading.value = true
  list(text.value).finally(() => {
    searchLoading.value = false
  })
}

let list = async (text, body) => {
  loading.value = true
  text = text ? text : ''
  body = body || data.value.seasons.find(item => item.seasonLabel === seasonSelect.value) || {}
  return http.mikan(text, body)
      .then(res => {
        let {seasons, weeks, totalItem} = res.data;

        if (totalItem < 1) {
          ElMessage.warning(t("noresults"))
        }

        if (seasons.length) {
          data.value.seasons = seasons
        }
        data.value.weeks = weeks
        selectName.value = ''
        if (weeks.length) {
          activeName.value = weeks[0].weekLabel
        }
        for (let season of data.value.seasons) {
          if (season['select'] && !seasonSelect.value) {
            seasonSelect.value = season['seasonLabel']
            return
          }
        }
      })
      .finally(() => {
        loading.value = false
      });
}

let change = (v) => {
  let body = data.value.seasons.filter(item => item['seasonLabel'] === v)
  if (body.length) {
    list('', body[0])
  }
}

let selectName = ref('')
let groups = ref({})

let loadGroups = id => {
  if (!id || groups.value[id]) {
    return
  }
  groupLoading.value = id
  http.mikanGroup(id)
      .then(res => {
        groups.value[id] = res.data || []
      })
      .finally(() => {
        if (groupLoading.value === id) {
          groupLoading.value = ''
        }
      })
}

let collapseChange = (v) => {
  if (!v) {
    return
  }
  selectName.value = v
  loadGroups(v)
}

let togglePoster = id => {
  if (selectName.value === id) {
    selectName.value = ''
    return
  }
  selectName.value = id
  loadGroups(id)
}

let posterItems = items => (items || []).map(it => ({
  id: it.url,
  title: it.title,
  cover: it.cover,
  exists: it.exists,
  score: it['score'] || 0,
  url: it.url
}))


let matchDialogVisible = ref(false)

let addAni = ref({
  'url': '',
  'match': '',
  'group': ''
})

let regexList = ref([])
let batchMatchGroup = ref(null)
let batchMatchMap = ref({})
let selectedMatchGroup = ref(null)

let callback = v => {
  let {rss, bgmUrl, label} = v
  regexList.value = JSON.parse(JSON.stringify(v.groupRegex.regexList))

  addAni.value.url = rss
  addAni.value.bgmUrl = bgmUrl
  addAni.value.subgroup = label
  addAni.value.match = '[]'

  regexList.value.push([])
  selectedMatchGroup.value = v
  batchMatchGroup.value = null
  matchDialogVisible.value = true
}

// 批量勾选字幕组时先选择匹配规则，规则确认后随该字幕组一起提交。
let batchGroupChange = (checked, group) => {
  if (!checked) {
    delete batchMatchMap.value[group.rss]
    return
  }
  callback(group)
  batchMatchGroup.value = group
}

let confirmMatch = () => {
  if (batchMatchGroup.value) {
    batchMatchMap.value[batchMatchGroup.value.rss] = JSON.parse(addAni.value.match)
  } else if (props.fillMode) {
    // 编辑场景将选中的 RSS、字幕组和规则回填给父组件。
    emit('callback', addAni.value)
    dialogVisible.value = false
  } else {
    // 新增场景继续进入统一添加弹窗，保留正常的订阅确认流程。
    const source = {...selectedMatchGroup.value, match: JSON.parse(addAni.value.match)}
    batchAdditionItems.value = [JSON.stringify(source)]
    batchAdditionDialogVisible.value = true
    batchAdditionRef.value?.open(batchAdditionItems.value)
  }
  batchMatchGroup.value = null
  matchDialogVisible.value = false
}

let cancelBatchMatch = () => {
  if (!batchMatchGroup.value) return
  const value = JSON.stringify(batchMatchGroup.value)
  rssList.value = rssList.value.filter(item => item !== value)
  delete batchMatchMap.value[batchMatchGroup.value.rss]
  batchMatchGroup.value = null
}

let open = url => {
  window.open(url);
}

defineExpose({show})

let emit = defineEmits(['callback'])


let batchAdditionNum = ref(0)
let batchAdditionDialogVisible = ref(false)
let batchAdditionRef = ref()

let batchAddition = async () => {
  batchAdditionItems.value = rssList.value.map(value => {
    const source = JSON.parse(value)
    source.match = batchMatchMap.value[source.rss] || []
    return JSON.stringify(source)
  })
  batchAdditionDialogVisible.value = true
  await batchAdditionRef.value?.open(batchAdditionItems.value)
}

let batchDone = () => {
  window.$reLoadList?.()
}

let copy = (v) => {
  const input = document.createElement('input');
  input.value = v;
  document.body.appendChild(input);
  input.select();
  document.execCommand('copy');
  document.body.removeChild(input);
  ElMessage.success(t('copied'))
}

let openUrl = (url) => window.open(url)

</script>

<style scoped>
.match-item {
  margin-right: 12px;
  display: inline;
}

.tag-margin {
  margin-right: 4px;
}

.dialog-footer {
  display: flex;
  width: 100%;
  justify-content: end;
}

.content-wrapper {
  min-height: 300px;
}

.source-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  margin: 4px 4px 10px;
}

.search-header {
  flex: 1 1 220px;
  min-width: 0;
  display: flex;
  gap: 8px;
}

.source-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.source-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.season-select {
  width: 124px;
}

.view-mode-switch {
  flex-shrink: 0;
  height: 32px;
  padding: 2px;
  border-radius: 8px;
  border: 1px solid var(--el-border-color-lighter);
  background: var(--el-bg-color);
  --el-segmented-bg-color: var(--el-bg-color);
  --el-segmented-item-selected-bg-color: color-mix(in srgb, var(--el-color-primary) 16%, transparent);
  --el-segmented-item-selected-color: var(--el-color-primary);
  --el-segmented-item-hover-bg-color: var(--el-fill-color-light);
  --el-segmented-item-active-bg-color: var(--el-fill-color);
  --el-border-radius-base: 6px;
}

.view-mode-switch :deep(.el-segmented__item) {
  padding: 0;
  min-height: 26px;
}

.view-mode-switch :deep(.el-segmented__item-selected) {
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--el-color-primary) 38%, transparent);
}

.view-mode-option {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 26px;
  font-size: 15px;
}

.scroll-container {
  margin: 4px 0 0;
  height: clamp(320px, calc(100vh - 260px), 600px);
}

.week-tabs {
  margin: 0 4px;
}

.week-tabs :deep(.el-tabs__header) {
  margin-bottom: 10px;
}

.week-tabs :deep(.el-tabs__nav-wrap::after),
.week-tabs :deep(.el-tabs__active-bar) {
  display: none;
}

.week-tabs :deep(.el-tabs__nav-wrap) {
  padding: 3px;
  border-radius: 10px;
  border: 1px solid var(--el-border-color-lighter);
  background: color-mix(in srgb, var(--el-fill-color-lighter) 80%, transparent);
}

.week-tabs :deep(.el-tabs__nav) {
  display: flex;
  gap: 4px;
}

.week-tabs :deep(.el-tabs__item) {
  height: 30px;
  padding: 0 12px !important;
  border-radius: 7px;
  border: 1px solid transparent;
  font-size: 12px;
  font-weight: 550;
  color: var(--el-text-color-regular);
  transition: background-color .16s ease, color .16s ease, border-color .16s ease;
}

.week-tabs :deep(.el-tabs__item:hover) {
  color: var(--el-text-color-primary);
  background: var(--el-fill-color-light);
}

.week-tabs :deep(.el-tabs__item.is-active) {
  color: var(--el-color-primary);
  font-weight: 650;
  background: color-mix(in srgb, var(--el-color-primary) 14%, transparent);
  border-color: color-mix(in srgb, var(--el-color-primary) 26%, transparent);
}

.collapse-content {
  padding: 2px 6px 8px 2px;
}

.anime-row :deep(> .el-collapse-item__header) {
  height: 80px;
  padding: 8px 12px;
  margin-bottom: 8px;
  border-radius: calc(var(--app-corner-radius) * .85);
  border: 1px solid var(--el-border-color-lighter);
  background: color-mix(in srgb, var(--el-fill-color-lighter) 75%, transparent);
  overflow: hidden;
  transition: border-color .16s ease, background-color .16s ease;
}

.anime-row :deep(> .el-collapse-item__header > .el-collapse-item__title) {
  min-width: 0;
  flex: 1;
  display: flex;
  align-items: center;
  overflow: hidden;
}

.anime-row :deep(> .el-collapse-item__header:hover) {
  border-color: var(--el-border-color);
  background: var(--el-fill-color-light);
}

.anime-row :deep(> .el-collapse-item__wrap) {
  border-bottom: none;
}

.anime-row :deep(> .el-collapse-item__wrap > .el-collapse-item__content) {
  margin-bottom: 8px;
  padding: 10px 12px;
}

.anime-row-title {
  width: 100%;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 12px;
  padding-right: 10px;
}

.cover {
  border-radius: 8px;
  border: 1px solid var(--el-border-color-lighter);
  cursor: pointer;
  width: 44px;
  height: 62px;
  object-fit: cover;
  flex-shrink: 0;
  box-shadow: 0 2px 8px rgba(0, 0, 0, .16);
  transition: transform .18s ease, box-shadow .18s ease;
}

.cover:hover {
  transform: scale(1.05);
  box-shadow: 0 4px 12px rgba(0, 0, 0, .24);
}

.anime-row-main {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
}

.title-text {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  text-align: left;
}

.anime-row-badges {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.score-pill,
.exists-pill {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: 999px;
  font-size: 11px;
  line-height: 1;
}

.score-pill {
  gap: 3px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  color: #fbbf24;
  background: rgba(251, 191, 36, .13);
  border: 1px solid rgba(251, 191, 36, .24);
}

.exists-pill {
  font-weight: 600;
  color: #34d399;
  background: rgba(52, 211, 153, .14);
  border: 1px solid rgba(52, 211, 153, .28);
}

.match-content {
  max-width: 500px;
  min-width: 200px;
  margin-bottom: 4px;
}

@media (max-width: 600px) {
  .scroll-container {
    height: clamp(280px, calc(100vh - 220px), 520px);
  }

  .season-select {
    width: 104px;
  }
}
</style>