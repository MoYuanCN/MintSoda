<template>
  <div class="settings-stack">
    <SettingsCard :title="$t('downloaderconnection')">
      <SettingsItem :label="$t('downloader')">
        <el-tag type="primary">qBittorrent</el-tag>
      </SettingsItem>
      <SettingsItem :label="$t('address')">
        <el-input v-model.trim="props.config.downloadToolHost" placeholder="http://192.168.1.x:8080"
                  autocomplete="off" class="settings-wide"/>
      </SettingsItem>
      <SettingsItem :label="$t('authenticationmethod')">
        <el-select v-model="props.config.qbAuthType" class="settings-select">
          <el-option label="ApiKey" value="API_KEY"/>
          <el-option :label="$t('usernameandpassword')" value="USER_PASSWORD"/>
        </el-select>
      </SettingsItem>
      <SettingsItem v-if="props.config.qbAuthType !== 'USER_PASSWORD'" label="ApiKey">
        <div class="stack">
          <el-input v-model.trim="props.config.downloadToolPassword"
                    :placeholder="$t('savedleaveblanktokeep')"
                    show-password autocomplete="new-password" class="settings-wide"/>
          <el-alert v-if="props.config.downloadToolPassword && !props.config.downloadToolPassword.startsWith('qbt_')"
                    show-icon type="warning" :closable="false"
                    :title="$t('apikeyisnotconfiguredcorrectly')"/>
        </div>
      </SettingsItem>
      <template v-else>
        <SettingsItem :label="$t('username')">
          <el-input v-model.trim="props.config.qbUsername" autocomplete="username" class="settings-wide"/>
        </SettingsItem>
        <SettingsItem :label="$t('password')">
          <el-input v-model="props.config.qbPassword" type="password" show-password
                    :placeholder="$t('savedleaveblanktokeep')" autocomplete="new-password"
                    class="settings-wide"/>
        </SettingsItem>
      </template>
      <SettingsItem>
        <el-button bg text icon="Odometer" :loading="testing" @click="testLogin">{{ $t('test') }}</el-button>
      </SettingsItem>
    </SettingsCard>

    <SettingsCard :title="$t('taskexecution')">
      <SettingsItem :label="$t('concurrentdownloadlimit')">
        <div class="stack">
          <el-input-number v-model="props.config.downloadCount" :min="0"/>
          <el-text size="small" type="info">{{ $t('setto0fornolimit') }}</el-text>
        </div>
      </SettingsItem>
      <SettingsItem :label="$t('delayeddownload')">
        <el-input-number v-model="props.config.delayedDownload" :min="0">
          <template #suffix><span>{{ $t('minutes') }}</span></template>
        </el-input-number>
      </SettingsItem>
      <SettingsItem :label="$t('retryattempts')">
        <el-input-number v-model="props.config.downloadRetry" :min="3" :max="100"/>
      </SettingsItem>
      <SettingsItem :label="$t('customtags')">
        <CustomTagsView :config="props.config"/>
      </SettingsItem>
    </SettingsCard>

    <SettingsCard :title="$t('naming')" :description="$t('naminghint')">
      <SettingsItem :label="$t('autorename')">
        <el-switch v-model="props.config.rename"/>
      </SettingsItem>
      <SettingsItem :label="$t('renameinterval')">
        <el-input-number v-model="props.config.renameSleepSeconds" :disabled="!props.config.rename" :min="5">
          <template #suffix><span>{{ $t('seconds') }}</span></template>
        </el-input-number>
      </SettingsItem>
      <SettingsItem :label="$t('renametemplate')">
        <div class="stack stack-path">
          <el-input ref="renameInputRef" v-model="props.config.renameTemplate"
                    placeholder="${title} S${seasonFormat}E${episodeFormat}"/>
          <el-alert v-if="!testRenameTemplate(props.config.renameTemplate)" type="warning"
                    show-icon :closable="false"
                    :title="$t('keepsseasonformateepisodeformatorsseasoneepi')"/>
          <TemplateVariablesHint :variables="RENAME_VARIABLES" @insert="insertRenameVariable"/>
        </div>
      </SettingsItem>
      <SettingsItem :label="$t('maxfilenamelength')">
        <el-input-number v-model="props.config.maxFileNameBytes" :min="0">
          <template #suffix>
            <span>{{ $t('bytes') }}</span>
          </template>
        </el-input-number>
      </SettingsItem>
      <SettingsItem :label="$t('removeyear')">
        <el-switch v-model="props.config.renameDelYear"/>
      </SettingsItem>
      <SettingsItem :label="$t('removetmdbid')">
        <el-switch v-model="props.config.renameDelTmdbId"/>
      </SettingsItem>
      <SettingsItem :label="$t('separatesubtitlefolder')">
        <div class="stack">
          <el-switch v-model="props.config.subtitleIndependentFolderEnabled"/>
          <el-input v-model="props.config.subtitleIndependentFolderName"
                    :disabled="!props.config.subtitleIndependentFolderEnabled"/>
          <el-text size="small" type="info">{{ $t('qbittorrentonly') }}</el-text>
        </div>
      </SettingsItem>
    </SettingsCard>

    <SettingsCard :title="$t('savingpaths')">
      <SettingsItem :label="$t('savepath')">
        <div class="stack stack-path">
          <el-input ref="pathInputRef" v-model="props.config.downloadPathTemplate"/>
          <el-alert v-if="!testPathTemplate(props.config.downloadPathTemplate)" type="warning"
                    show-icon :closable="false"
                    :title="$t('yoursavepathdoesnotfollowthetemplatedownload')"/>
          <TemplateVariablesHint :variables="DOWNLOAD_PATH_VARIABLES" @insert="insertPathVariable"/>
        </div>
      </SettingsItem>
      <SettingsItem :label="$t('moviesavepath')">
        <div class="stack stack-path">
          <el-input ref="ovaPathInputRef" v-model="props.config.ovaDownloadPathTemplate"/>
          <el-alert v-if="!testPathTemplate(props.config.ovaDownloadPathTemplate)" type="warning"
                    show-icon :closable="false"
                    :title="$t('yourmoviesavepathdoesnotfollowthetemplatedow')"/>
        </div>
      </SettingsItem>
      <SettingsItem :label="$t('collectionsavepath')">
        <div class="stack stack-path">
          <el-input ref="collectionPathInputRef" v-model="props.config.collectionDownloadPathTemplate"
                    :placeholder="$t('leaveblanktousethenormalsavepath')"/>
          <el-text size="small" type="info">{{ $t('collectionpathhint') }}</el-text>
          <el-alert v-if="props.config.collectionDownloadPathTemplate
                          && !testPathTemplate(props.config.collectionDownloadPathTemplate)"
                    type="warning" show-icon :closable="false"
                    :title="$t('thecollectionsavepathcontainsnovariablessoev')"/>
          <TemplateVariablesHint :variables="DOWNLOAD_PATH_VARIABLES" @insert="insertCollectionPathVariable"/>
        </div>
      </SettingsItem>
    </SettingsCard>
    <SettingsCard :title="$t('cleanuprules')">
      <SettingsItem :label="$t('autodelete')">
        <div class="stack">
          <el-switch v-model="props.config.delete"/>
          <el-text size="small" type="info">{{ $t('autodeletecompletedtasks') }}</el-text>
          <el-checkbox v-model="props.config.awaitStalledUP" :disabled="!props.config.delete"
                       :label="$t('waitforseedingtofinish')"/>
          <el-checkbox v-model="props.config.deleteStandbyRSSOnly" :disabled="!props.config.delete"
                       :label="$t('deletestandbyrssonlyafterthemainrssupdates')"/>
        </div>
      </SettingsItem>
    </SettingsCard>

    <SettingsCard :title="$t('prioritykeep')">
      <SettingsItem :label="$t('enable-3')">
        <div class="stack">
          <el-switch v-model="props.config.priorityKeywordsEnable"/>
          <el-text size="small" type="info">{{ $t('enableprioritykeepfilteringformultifiletorre') }}</el-text>
          <PrioKeysView v-if="props.config.priorityKeywordsEnable"
                        v-model:keywords="props.config.priorityKeywords"
                        :import-global="false" :show-text="true"/>
        </div>
      </SettingsItem>
    </SettingsCard>

    <SettingsCard :title="$t('qbadvanced')">
      <QBittorrentView :config="props.config"/>
    </SettingsCard>
  </div>
</template>

<script setup>
import {ElMessage} from "element-plus"
import {nextTick, ref} from "vue"
import SettingsItem from "@/view/custom/SettingsItem.vue"
import SettingsCard from "@/view/custom/SettingsCard.vue"
import QBittorrentView from "@/view/config/download/qBittorrentView.vue"
import PrioKeysView from "@/view/config/PrioKeysView.vue"
import CustomTagsView from "@/view/config/CustomTagsView.vue"
import TemplateVariablesHint from "@/view/config/TemplateVariablesHint.vue"
import {DOWNLOAD_PATH_VARIABLES, RENAME_VARIABLES} from "@/js/template-variables.js"
import * as http from "@/js/http.js"

const props = defineProps({config: {type: Object, required: true}})

const testPathTemplate = path => /\${[A-Za-z]+\}/.test(path || '')

const testRenameTemplate = template => ['S${season}E${episode}', 'S${seasonFormat}E${episodeFormat}']
    .some(pattern => (template || '').includes(pattern))

const renameInputRef = ref()
const pathInputRef = ref()
const collectionPathInputRef = ref()

// 在光标处插入占位符：选中文本时替换选区，否则插入到光标位置。
// 变量标签在 mousedown 时阻止默认行为，输入框能保留焦点与光标位置。
const insertVariable = (inputRef, value, token) => {
  const input = inputRef.value?.input
  const text = typeof value === 'string' ? value : ''
  const start = input ? (input.selectionStart ?? text.length) : text.length
  const end = input ? (input.selectionEnd ?? text.length) : text.length
  const next = text.slice(0, start) + token + text.slice(end)
  const caret = start + token.length
  // 等 v-model 写回后再恢复光标，避免被重置到末尾。
  nextTick(() => {
    if (!input) return
    input.focus()
    input.setSelectionRange(caret, caret)
  })
  return next
}

const insertRenameVariable = token => {
  props.config.renameTemplate = insertVariable(renameInputRef, props.config.renameTemplate, token)
}

const insertPathVariable = token => {
  props.config.downloadPathTemplate = insertVariable(pathInputRef, props.config.downloadPathTemplate, token)
}

const insertCollectionPathVariable = token => {
  props.config.collectionDownloadPathTemplate = insertVariable(
      collectionPathInputRef, props.config.collectionDownloadPathTemplate, token)
}

const testing = ref(false)
const testLogin = () => {
  testing.value = true
  http.downloadLoginTest(props.config)
      .then(res => ElMessage.success(res.message))
      .finally(() => { testing.value = false })
}
</script>

<style scoped>
.stack {
  display: grid;
  gap: 6px;
  width: 100%;
  justify-items: start;
}

.stack-path {
  justify-items: stretch;
}
</style>
