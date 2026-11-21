<template>
  <div class="settings-stack">
    <el-tabs v-model="section" class="rules-tabs segmented-tabs">
      <el-tab-pane :label="$t('globalexclude')" name="exclude">
        <SettingsCard :title="$t('globalexclude')" :description="$t('excludeunwantedreleasesinoneplace')">
          <ExcludeView v-model:exclude="props.config.exclude" :show-text="true"/>
        </SettingsCard>
      </el-tab-pane>
      <el-tab-pane :label="$t('globalmatch')" name="match">
        <SettingsCard :title="$t('globalmatch')" :description="$t('requireeveryrsstitletomatchtheserules')">
          <el-alert :closable="false" show-icon type="info"
                    :title="$t('everyglobalmatchrulemusthitamatchtakespreced')"/>
          <ExcludeView v-model:exclude="props.config.globalMatch" :show-text="true"/>
        </SettingsCard>
      </el-tab-pane>
      <el-tab-pane :label="$t('reversematch')" name="reverse">
        <ReverseMatchSettingsView :config="props.config"/>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import {ref} from "vue"
import SettingsCard from "@/view/custom/SettingsCard.vue"
import ExcludeView from "@/view/config/ExcludeView.vue"
import ReverseMatchSettingsView from "@/view/config/ReverseMatchSettingsView.vue"

const props = defineProps({config: {type: Object, required: true}})
const section = ref('exclude')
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
