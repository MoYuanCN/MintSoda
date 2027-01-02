<template>
  <div class="global-reverse-match">
    <div class="reverse-rule-list">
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
      <el-empty v-if="!rules.length" :description="$t('noglobalreversematchrulesyet')"/>
      <el-button class="add-rule" bg text type="primary" icon="Plus" @click="addRule">{{ $t('addglobalrule') }}</el-button>
    </div>
    <ReverseMatchTest :rules="rules"/>
  </div>
</template>

<script setup>
import {computed} from 'vue'
import ReverseMatchTest from './ReverseMatchTest.vue'

const props = defineProps({config: {type: Object, required: true}})
if (!Array.isArray(props.config.globalReverseMatchRules)) props.config.globalReverseMatchRules = []
const rules = computed(() => props.config.globalReverseMatchRules)

const addRule = () => {
  rules.value.push({
    id: globalThis.crypto?.randomUUID?.() || `global-reverse-${Date.now()}-${Math.random().toString(16).slice(2)}`,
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
.global-reverse-match { display: grid; gap: 8px; }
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
