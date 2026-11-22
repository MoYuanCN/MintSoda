<template>
  <div class="template-variables">
    <div class="template-variables-row">
      <button v-for="item in common" :key="item.key" class="template-variable" type="button"
              :title="$t(item.labelKey)" @mousedown.prevent @click="$emit('insert', item.token)">
        {{ item.token }}
      </button>
    </div>
    <button v-if="rest.length" class="template-variables-toggle" type="button"
            @click="expanded = !expanded">
      {{ expanded ? $t('hidemorevariables') : $t('showmorevariables', {n: rest.length}) }}
    </button>
    <div v-if="expanded" class="template-variables-row">
      <button v-for="item in rest" :key="item.key" class="template-variable" type="button"
              :title="$t(item.labelKey)" @mousedown.prevent @click="$emit('insert', item.token)">
        {{ item.token }}
      </button>
    </div>
  </div>
</template>

<script setup>
import {computed, ref} from "vue"
import {toTemplateVariable} from "@/js/template-variables.js"

const props = defineProps({
  variables: {
    type: Array,
    required: true
  }
})

defineEmits(['insert'])

const expanded = ref(false)
const items = computed(() => props.variables.map(toTemplateVariable))
const common = computed(() => items.value.filter(item => item.common))
const rest = computed(() => items.value.filter(item => !item.common))
</script>

<style scoped>
.template-variables {
  display: grid;
  gap: 6px;
  width: 100%;
  justify-items: start;
}

.template-variables-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.template-variable {
  padding: 2px 8px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
  color: var(--el-text-color-regular);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: calc(var(--app-font-size) - 3px);
  line-height: 1.6;
  cursor: pointer;
  transition: color var(--el-transition-duration-fast), border-color var(--el-transition-duration-fast);
}

.template-variable:hover {
  border-color: var(--el-color-primary);
  color: var(--el-color-primary);
}

.template-variables-toggle {
  padding: 0;
  border: 0;
  background: none;
  color: var(--el-color-primary);
  font-size: calc(var(--app-font-size) - 2px);
  cursor: pointer;
}

.template-variables-toggle:hover {
  text-decoration: underline;
}
</style>
