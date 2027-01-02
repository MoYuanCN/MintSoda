<template>
  <div class="reverse-match-settings">
    <el-alert :closable="false" show-icon type="info"
              :title="$t('priorityreversematchglobalmatchexcludearever')"/>
    <el-alert :closable="false" show-icon type="warning"
              :title="$t('thispagehastwoscopesglobalrulesabovebelongto')"/>
    <SettingsCard :title="$t('reversematchdefaultbehavior')"
                  :description="$t('appliedwhenasubscriptionusesdefaultforme')">
      <el-select v-model="props.config.reverseMatchMissBehavior" class="miss-select">
        <el-option value="SKIP" :label="$t('skipdonotdownload')"/>
        <el-option value="NORMAL" :label="$t('continuewithnormalrules')"/>
        <el-option value="ALLOW" :label="$t('allowasis')"/>
      </el-select>
    </SettingsCard>
    <SettingsCard :title="$t('globalreversematchrules')"
                  :description="$t('subscriptionsthatenableuseglobalreversematch')">
      <template #actions>
        <el-tooltip :content="$t('globalsyncrulestooltip')" placement="top">
          <el-button bg text size="small" icon="Refresh"
                     :disabled="!hasReverseRules(props.config.globalReverseMatchRules)"
                     @click="emit('sync-rules')">
            {{ $t('syncallsubscriptions') }}
          </el-button>
        </el-tooltip>
      </template>
      <GlobalReverseMatchView :config="props.config"/>
    </SettingsCard>
    <div class="reverse-match-settings-toolbar">
      <el-select v-model="selectedId" :disabled="saving" filterable :placeholder="$t('selectsubscription')" :loading="loading">
        <el-option v-for="ani in subscriptions" :key="ani.id"
                   :label="`${ani.title} · ${ani.subgroup || $t('unknownsubgroup')}`" :value="ani.id"/>
      </el-select>
      <el-button type="primary" icon="Check" :disabled="!selectedAni || loading" :loading="saving"
                 @click="save">{{ $t('savesubscriptionrules') }}</el-button>
    </div>
    <el-empty v-if="!selectedAni && !loading" :description="$t('nosubscriptions')"/>
    <ReverseMatchView v-else-if="selectedAni" v-loading="saving" :key="selectedId" :ani="selectedAni"
                      :global-rules="props.config.globalReverseMatchRules"/>
  </div>
</template>

<script setup>
import {useI18n} from "vue-i18n"
import {computed, onMounted, ref} from 'vue'
import {ElMessage} from 'element-plus'
import * as http from '@/js/http.js'
import ReverseMatchView from '@/view/config/ReverseMatchView.vue'
import GlobalReverseMatchView from '@/view/config/GlobalReverseMatchView.vue'
import SettingsCard from '@/view/custom/SettingsCard.vue'
const {t} = useI18n()
const props = defineProps({config: {type: Object, required: true}})
const emit = defineEmits(['sync-rules'])
const hasReverseRules = rules => Array.isArray(rules) && rules.some(rule => rule?.pattern?.trim() && rule?.subgroup?.trim())

const subscriptions = ref([])
const selectedId = ref('')
const loading = ref(false)
const saving = ref(false)
const selectedAni = computed(() => subscriptions.value.find(ani => ani.id === selectedId.value))

const load = async () => {
  loading.value = true
  try {
    const response = await http.listAni()
    // 只保留反匹配面板所需字段，避免长期持有整份订阅详情。
    subscriptions.value = (response.data?.weekList || []).flatMap(week => week.items || []).map(ani => ({
      id: ani.id, title: ani.title, subgroup: ani.subgroup,
      reverseMatchEnabled: ani.reverseMatchEnabled, globalReverseMatch: ani.globalReverseMatch,
      reverseMatchRules: ani.reverseMatchRules, reverseMatchAssignments: ani.reverseMatchAssignments,
      reverseMatchMissBehavior: ani.reverseMatchMissBehavior,
      reverseMatchSubgroupOffsets: ani.reverseMatchSubgroupOffsets,
      disabledReverseMatchSubgroups: ani.disabledReverseMatchSubgroups
    }))
    selectedId.value = subscriptions.value[0]?.id || ''
  } finally {
    loading.value = false
  }
}

const save = async () => {
  if (!selectedAni.value) return
  saving.value = true
  try {
    const ani = selectedAni.value
    const response = await http.setReverseMatch({
      id: ani.id,
      reverseMatchEnabled: ani.reverseMatchEnabled,
      globalReverseMatch: ani.globalReverseMatch,
      reverseMatchMissBehavior: ani.reverseMatchMissBehavior,
      reverseMatchRules: ani.reverseMatchRules,
      disabledReverseMatchSubgroups: ani.disabledReverseMatchSubgroups,
      reverseMatchSubgroupOffsets: ani.reverseMatchSubgroupOffsets,
      reverseMatchAssignments: ani.reverseMatchAssignments
    })
    if (Array.isArray(response.data)) ani.reverseMatchAssignments = response.data
    ElMessage.success(response.message || t('reversematchrulessaved'))
    window.$reLoadList?.()
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.reverse-match-settings {
  display: grid;
  gap: 16px;
}

.miss-select { max-width: 260px; }

.reverse-match-settings-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.reverse-match-settings-toolbar :deep(.el-select) {
  flex: 1 1 260px;
  max-width: 520px;
}
</style>
