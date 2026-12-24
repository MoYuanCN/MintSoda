<template>
  <el-dialog append-to-body v-model="visible" align-center center
             :title="$t('globalsyncrulestitle')" width="min(480px, calc(100vw - 24px))"
             :close-on-click-modal="false">
    <div class="global-sync-dialog">
      <el-alert :closable="false" show-icon type="info" :title="$t('globalsyncrulesdescription')"/>
      <div class="global-sync-section">
        <div class="global-sync-label">{{ $t('syncrulescope') }}</div>
        <el-checkbox-group v-model="selected" class="global-sync-checks">
          <el-checkbox v-if="changed.exclude" value="exclude" :label="$t('globalexclude')"/>
          <el-checkbox v-if="changed.match" value="match" :label="$t('globalmatch')"/>
          <el-checkbox v-if="changed.reverseMatch" value="reverseMatch" :label="$t('globalreversematch')"/>
        </el-checkbox-group>
      </div>
      <div class="global-sync-section">
        <div class="global-sync-label">{{ $t('syncrulesmode') }}</div>
        <el-radio-group v-model="mode" class="global-sync-modes">
          <el-radio value="REFERENCE" :label="t('syncmodereference')"/>
          <el-radio value="IMPORT" :label="t('syncmodeimport')"/>
        </el-radio-group>
        <el-text size="small" type="info">
          {{ mode === 'REFERENCE' ? $t('syncmodereferencehint') : $t('syncmodeimporthint') }}
        </el-text>
      </div>
    </div>
    <template #footer>
      <div class="global-sync-footer">
        <el-button bg text @click="visible = false">{{ $t('synclater') }}</el-button>
        <el-button bg text type="primary" :loading="syncing" :disabled="!selected.length" @click="sync">
          {{ $t('syncnow') }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import {useI18n} from "vue-i18n"
import {computed, ref} from "vue"
import {ElMessage} from "element-plus"
import * as http from "@/js/http.js"

const {t} = useI18n()
const visible = ref(false)
const syncing = ref(false)
const selected = ref([])
const mode = ref('REFERENCE')
const changed = ref({exclude: false, match: false, reverseMatch: false})

const open = keys => {
  const list = Array.isArray(keys) ? keys : []
  changed.value = {
    exclude: list.includes('exclude'),
    match: list.includes('globalMatch'),
    reverseMatch: list.includes('globalReverseMatchRules')
  }
  selected.value = ['exclude', 'match', 'reverseMatch'].filter(it => changed.value[it])
  mode.value = 'REFERENCE'
  if (selected.value.length) {
    visible.value = true
  }
}

const sync = () => {
  if (!selected.value.length || syncing.value) return
  syncing.value = true
  http.syncGlobalRules({
    exclude: selected.value.includes('exclude'),
    match: selected.value.includes('match'),
    reverseMatch: selected.value.includes('reverseMatch'),
    mode: mode.value
  }).then(res => {
    const updated = Number(res.data?.updated ?? 0)
    const total = Number(res.data?.total ?? 0)
    if (updated > 0) {
      ElMessage.success(t('syncrulesupdated', {n: updated, total}))
    } else {
      ElMessage.info(t('syncrulesnone'))
    }
    window.$reLoadList?.()
    visible.value = false
  }).finally(() => {
    syncing.value = false
  })
}

defineExpose({open})
</script>

<style scoped>
.global-sync-dialog {
  display: grid;
  gap: 14px;
}

.global-sync-section {
  display: grid;
  gap: 8px;
}

.global-sync-label {
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}

.global-sync-checks,
.global-sync-modes {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 16px;
}

.global-sync-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>