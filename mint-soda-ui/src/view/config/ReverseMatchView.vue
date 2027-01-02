<template>
  <div class="reverse-match full-width">
    <el-alert :closable="false" show-icon type="info"
              :title="$t('setsubgrouptoreversemarkertorouteitems')"/>
    <div v-if="!reverseMarker" class="reverse-match-toggle">
      <el-switch v-model="props.ani.reverseMatchEnabled"/>
      <el-text size="small" type="info">{{ $t('usethissubscriptionsreversematchrules') }}</el-text>
    </div>
    <div v-if="!reverseMarker" class="reverse-match-toggle">
      <el-switch v-model="props.ani.globalReverseMatch"/>
      <el-text size="small" type="info">{{ $t('alsouseglobalreversematchrulesfromsettings') }}</el-text>
    </div>
    <div v-if="reverseEnabled && succeededSubgroups.length" class="reverse-match-succeeded">
      <el-text size="small" type="info">{{ $t('subscriptiongroupcontrols') }}</el-text>
      <el-table :data="succeededSubgroups" row-key="subgroup" size="small" max-height="340">
        <el-table-column :label="$t('enable-3')" width="82">
          <template #default="{row}">
            <el-switch :model-value="!disabledGroups.has(row.subgroup)" :aria-label="row.subgroup"
                       @change="enabled => toggleGroup(row.subgroup, enabled)"/>
          </template>
        </el-table-column>
        <el-table-column type="expand">
          <template #default="{row}">
            <el-table :data="row.records" size="small" max-height="280">
              <el-table-column prop="episode" :label="$t('episodes')" width="72"/>
              <el-table-column prop="title" :label="$t('torrent')" min-width="150" show-overflow-tooltip/>
              <el-table-column :label="$t('action')" width="120">
                <template #default="{row: record}">
                  <PopconfirmView v-if="record.infoHash" :title="$t('forgettorrentselectionconfirm')"
                                  @confirm="forgetTorrent(record)">
                    <template #reference>
                      <el-button text type="warning" size="small">{{ $t('forgettorrent') }}</el-button>
                    </template>
                  </PopconfirmView>
                </template>
              </el-table-column>
            </el-table>
          </template>
        </el-table-column>
        <el-table-column prop="subgroup" :label="$t('subgroup')" min-width="110" show-overflow-tooltip/>
        <el-table-column prop="episodes" :label="$t('episodes')" min-width="120"/>
        <el-table-column :label="$t('extraepisodeoffset')" width="160">
          <template #default="{row}">
            <el-input-number size="small" :precision="0" :min="-9999" :max="9999" :aria-label="$t('extraepisodeoffset')"
                             :model-value="offsetOf(row.subgroup)"
                             @update:model-value="value => setOffset(row.subgroup, value)"/>
          </template>
        </el-table-column>
      </el-table>
      <el-text size="small" type="info">{{ $t('reversematchedsubgroupoffsethelp') }}</el-text>
    </div>
    <el-text v-if="reverseMarker" size="small" type="success">{{ $t('subgroupisreversemarker') }}</el-text>
    <div v-if="reverseEnabled" class="reverse-match-miss">
      <el-text size="small">{{ $t('whenreversematchdoesnothit') }}</el-text>
      <el-select v-model="props.ani.reverseMatchMissBehavior" size="small" class="miss-select">
        <el-option value="" :label="$t('followglobaldefault')"/>
        <el-option value="SKIP" :label="$t('skipdonotdownload')"/>
        <el-option value="NORMAL" :label="$t('continuewithnormalrules')"/>
        <el-option value="ALLOW" :label="$t('allowasis')"/>
      </el-select>
    </div>
    <template v-if="reverseEnabled">
      <el-alert :closable="false" show-icon type="info"
                :title="$t('eachrulehasaregexandatargetsubgroupwhenatitl')"/>
      <div v-if="localEnabled" class="reverse-rule-list">
        <el-card v-for="(rule, index) in rules" :key="rule.id || index" shadow="never" class="reverse-rule-card">
          <div class="reverse-rule-fields">
            <el-input v-model="rule.pattern" :placeholder="$t('titleregexeggroupashowname')"/>
            <el-input v-model="rule.subgroup" :placeholder="$t('subgroupassignedonmatch')"/>
          </div>
          <div class="reverse-rule-actions">
            <el-button text bg circle icon="Top" :disabled="index === 0" :aria-label="$t('moveruleup')"
                       @click="moveRule(index, -1)"/>
            <el-button text bg circle icon="Bottom" :disabled="index === rules.length - 1" :aria-label="$t('moveruledown')"
                       @click="moveRule(index, 1)"/>
            <el-button text bg circle type="danger" icon="Delete" :aria-label="$t('deleterule')"
                       @click="removeRule(index)"/>
          </div>
        </el-card>
        <el-empty v-if="!rules.length" :description="$t('noreversematchrulesyet')"/>
        <el-button class="add-rule" bg text type="primary" icon="Plus" @click="addRule">{{ $t('addrule') }}</el-button>
      </div>
      <ReverseMatchTest :rules="testRules" :include-global="useGlobal && !globalRules"
                        :disabled-groups="props.ani.disabledReverseMatchSubgroups"/>
    </template>
  </div>
</template>

<script setup>
import {computed, shallowRef, watch} from 'vue'
import {configSection} from '@/js/http.js'
import ReverseMatchTest from './ReverseMatchTest.vue'
import PopconfirmView from '@/view/custom/PopconfirmView.vue'

const props = defineProps({ani: {type: Object, required: true}, globalRules: Array})
if (!Array.isArray(props.ani.disabledReverseMatchSubgroups)) props.ani.disabledReverseMatchSubgroups = []
if (!Array.isArray(props.ani.reverseMatchRules)) props.ani.reverseMatchRules = []
if (props.ani.reverseMatchMissBehavior === undefined || props.ani.reverseMatchMissBehavior === null) {
  props.ani.reverseMatchMissBehavior = ''
}
if (typeof props.ani.globalReverseMatch !== 'boolean') props.ani.globalReverseMatch = false
if (!Array.isArray(props.ani.reverseMatchAssignments)) props.ani.reverseMatchAssignments = []
if (!props.ani.reverseMatchSubgroupOffsets || typeof props.ani.reverseMatchSubgroupOffsets !== 'object') {
  props.ani.reverseMatchSubgroupOffsets = {}
}

const rules = computed(() => props.ani.reverseMatchRules)

// 字幕组填成「反匹配」时同样按反匹配模式展示规则与未命中行为。
const reverseMarker = computed(() => {
  const value = String(props.ani.subgroup || '').trim()
  return value === '反匹配' || value.toUpperCase() === 'REVERSE_MATCH'
})

const reverseEnabled = computed(() => Boolean(props.ani.reverseMatchEnabled)
    || Boolean(props.ani.globalReverseMatch)
    || reverseMarker.value)

const localEnabled = computed(() => props.ani.reverseMatchEnabled || reverseMarker.value)
const useGlobal = computed(() => props.ani.globalReverseMatch || reverseMarker.value)
const savedRules = shallowRef(null)
watch(useGlobal, async enabled => {
  if (!enabled || props.globalRules || savedRules.value) return
  try {
    const {data} = await configSection('match')
    savedRules.value = data.globalReverseMatchRules || []
  } catch {
    savedRules.value = null
  }
}, {immediate: true})
const testRules = computed(() => [
  ...(localEnabled.value ? rules.value : []),
  ...(useGlobal.value ? props.globalRules || [] : [])
])
const disabledGroups = computed(() => new Set(props.ani.disabledReverseMatchSubgroups || []))
const toggleGroup = (group, enabled) => {
  const next = new Set(disabledGroups.value)
  if (enabled) next.delete(group)
  else next.add(group)
  props.ani.disabledReverseMatchSubgroups = [...next]
}

// 停用组即使暂时没有资源，也必须保留重新启用的入口。
const succeededSubgroups = computed(() => {
  const map = new Map()
  const ensure = name => {
    const group = String(name || '').trim()
    if (!group) return
    if (!map.has(group)) map.set(group, {subgroup: group, records: [], min: Infinity, max: -Infinity})
    return map.get(group)
  }
  for (const item of props.ani.reverseMatchAssignments || []) {
    const entry = ensure(item?.subgroup)
    if (!entry || item.episode == null) continue
    const offset = offsetOf(entry.subgroup)
    const episode = Number(item.episode) - (item.subgroupOffset ?? offset) + offset
    if (!Number.isFinite(episode)) continue
    entry.records.push(item.episode === episode ? item : {...item, episode})
    entry.min = Math.min(entry.min, episode)
    entry.max = Math.max(entry.max, episode)
  }
  if (localEnabled.value) for (const rule of rules.value) ensure(rule?.subgroup)
  if (useGlobal.value) for (const rule of props.globalRules || savedRules.value || []) ensure(rule?.subgroup)
  for (const group of disabledGroups.value) ensure(group)
  for (const group of Object.keys(props.ani.reverseMatchSubgroupOffsets || {})) ensure(group)
  return [...map.values()].map(entry => ({
    subgroup: entry.subgroup,
    records: entry.records,
    episodes: Number.isFinite(entry.min)
        ? (entry.min === entry.max ? String(entry.min) : `${entry.min} - ${entry.max} (${entry.records.length})`)
        : '—'
  }))
})

const forgetTorrent = record => {
  const {subgroup, infoHash} = record
  // 小合集的每一集共享一个种子，解除时一并清除该组的关联。
  for (const item of props.ani.reverseMatchAssignments) {
    if (item?.subgroup === subgroup && item.infoHash === infoHash) item.infoHash = ''
  }
}

const offsetOf = group => {
  const offsets = props.ani.reverseMatchSubgroupOffsets
  return Object.hasOwn(offsets, group) ? Number(offsets[group]) || 0 : 0
}

const setOffset = (group, value) => {
  const previous = offsetOf(group)
  for (const record of props.ani.reverseMatchAssignments) {
    if (record?.subgroup === group && record.subgroupOffset == null) record.subgroupOffset = previous
  }
  const offsets = {...props.ani.reverseMatchSubgroupOffsets, [group]: value}
  if (!Number.isInteger(value) || value === 0) delete offsets[group]
  props.ani.reverseMatchSubgroupOffsets = offsets
}

const addRule = () => {
  rules.value.push({
    id: globalThis.crypto?.randomUUID?.() || `reverse-${Date.now()}-${Math.random().toString(16).slice(2)}`,
    pattern: '',
    subgroup: ''
  })
}

const removeRule = index => {
  rules.value.splice(index, 1)
}

const moveRule = (index, offset) => {
  const target = index + offset
  if (target < 0 || target >= rules.value.length) return
  const [rule] = rules.value.splice(index, 1)
  rules.value.splice(target, 0, rule)
}

</script>

<style scoped>
.reverse-match { display: grid; grid-template-columns: minmax(0, 1fr); gap: 8px; min-width: 0; }
.reverse-match-toggle { display: flex; align-items: center; gap: 8px; }
.reverse-match-miss { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.reverse-match-succeeded { display: grid; gap: 6px; min-width: 0; grid-template-columns: minmax(0, 1fr); }
.reverse-match-succeeded :deep(.el-input-number) { width: 125px; }
.miss-select { width: min(100%, 240px); }
.reverse-rule-list { display: grid; gap: 8px; }
.reverse-rule-card :deep(.el-card__body) { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; }
.reverse-rule-fields { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
.reverse-rule-actions { display: flex; align-items: center; gap: 4px; }
.add-rule { justify-self: start; }
@media (max-width: 600px) {
  .reverse-rule-card :deep(.el-card__body) { grid-template-columns: 1fr; }
  .reverse-rule-fields { grid-template-columns: 1fr; }
  .reverse-rule-actions { justify-content: flex-end; }
}
</style>
