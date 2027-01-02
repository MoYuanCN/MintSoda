<template>
  <el-input v-model="titles" :autosize="{minRows: 3, maxRows: 7}" type="textarea"
            :placeholder="$t('pastersstitlesoneperlinetotestrulesandtarget')"/>
  <div class="test-actions">
    <el-button bg text icon="CircleCheck" type="primary" :loading="loading" @click="runTest">
      {{ $t('testtitles') }}
    </el-button>
  </div>
  <div v-for="(result, index) in results" :key="index" class="test-result">
    <el-tag v-if="!result.groups.length" type="info" size="small">{{ $t('nomatch') }}</el-tag>
    <el-tag v-for="group in result.groups" :key="group" type="success" size="small">
      {{ $t('assignedto', {subgroup: group}) }}
    </el-tag>
    <el-text class="test-title">{{ result.title }}</el-text>
  </div>
</template>

<script setup>
import {ref, watch} from 'vue'
import {useI18n} from 'vue-i18n'
import {ElMessage} from 'element-plus'
import {testReverseMatch} from '@/js/http.js'

const props = defineProps({
  rules: {type: Array, required: true},
  includeGlobal: Boolean,
  disabledGroups: {type: Array, default: () => []}
})
const {t} = useI18n()
const titles = ref('')
const results = ref([])
const loading = ref(false)
let revision = 0
watch([titles, () => props.rules, () => props.includeGlobal, () => props.disabledGroups], () => {
  revision++
  results.value = []
}, {deep: true})

const runTest = async () => {
  if ((!props.rules.length && !props.includeGlobal) || props.rules.some(rule => !rule.pattern?.trim() || !rule.subgroup?.trim())) {
    ElMessage.warning(t('fillinaregexandtargetsubgroupforeveryrule'))
    return
  }
  const lines = titles.value.split(/\r?\n/).map(title => title.trim()).filter(Boolean)
  if (!lines.length) {
    ElMessage.info(t('entertitlestotestfirst'))
    return
  }
  const current = revision
  loading.value = true
  results.value = []
  try {
    const {data} = await testReverseMatch({
      titles: lines, rules: props.rules, includeGlobal: props.includeGlobal,
      disabledReverseMatchSubgroups: props.disabledGroups
    })
    if (current !== revision) return
    results.value = lines.map((title, index) => ({title, groups: data[index]}))
  } catch {
    // 请求错误由统一接口层提示，清除上次结果即可。
    results.value = []
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.test-actions { display: flex; justify-content: flex-end; }
.test-result { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; min-width: 0; }
.test-title { overflow-wrap: anywhere; }
</style>
