<template>
  <GlobalRuleSyncDialog ref="syncDialogRef"/>
  <div class="settings-stack">
    <el-tabs v-model="section" class="rules-tabs segmented-tabs">
      <el-tab-pane :label="$t('globalexclude')" name="exclude">
        <SettingsCard :title="$t('globalexclude')" :description="$t('excludeunwantedreleasesinoneplace')">
          <template #actions>
            <el-tooltip :content="$t('globalsyncrulestooltip')" placement="top">
              <el-button bg text size="small" icon="Refresh" :disabled="!hasRules(props.config.exclude)"
                         @click="syncDialogRef?.open(['exclude'])">
                {{ $t('syncallsubscriptions') }}
              </el-button>
            </el-tooltip>
          </template>
          <ExcludeView v-model:exclude="props.config.exclude" :show-text="true"/>
        </SettingsCard>
      </el-tab-pane>
      <el-tab-pane :label="$t('globalmatch')" name="match">
        <SettingsCard :title="$t('globalmatch')" :description="$t('requireeveryrsstitletomatchtheserules')">
          <template #actions>
            <el-tooltip :content="$t('globalsyncrulestooltip')" placement="top">
              <el-button bg text size="small" icon="Refresh" :disabled="!hasRules(props.config.globalMatch)"
                         @click="syncDialogRef?.open(['globalMatch'])">
                {{ $t('syncallsubscriptions') }}
              </el-button>
            </el-tooltip>
          </template>
          <el-alert :closable="false" show-icon type="info"
                    :title="$t('everyglobalmatchrulemusthitamatchtakespreced')"/>
          <ExcludeView v-model:exclude="props.config.globalMatch" :show-text="true"/>
        </SettingsCard>
      </el-tab-pane>
      <el-tab-pane :label="$t('reversematch')" name="reverse" lazy>
        <ReverseMatchSettingsView :config="props.config"
                                  @sync-rules="syncDialogRef?.open(['globalReverseMatchRules'])"/>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import {ref} from "vue"
import SettingsCard from "@/view/custom/SettingsCard.vue"
import ExcludeView from "@/view/config/ExcludeView.vue"
import ReverseMatchSettingsView from "@/view/config/ReverseMatchSettingsView.vue"
import GlobalRuleSyncDialog from "@/view/config/GlobalRuleSyncDialog.vue"

const props = defineProps({config: {type: Object, required: true}})
const section = ref('exclude')
const syncDialogRef = ref()

const hasRules = list => Array.isArray(list) && list.length > 0
</script>

<style scoped>
.rules-tabs {
  width: 100%;
}

/* 标签页本身不再叠一层半透明底，卡片是唯一的容器，圆角与留白才一致。 */
.rules-tabs :deep(.el-tabs__content) {
  overflow: visible;
  background: none;
  backdrop-filter: none;
}

.rules-tabs :deep(.el-tab-pane) {
  padding-top: 4px;
}
</style>
