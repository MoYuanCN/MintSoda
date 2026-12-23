<template>
  <div class="flex-center about-container">
    <div class="flex about-header">
      <img alt="MintSoda" height="80" :src="appLogo" width="80"/>
      <div>
        <h1>MintSoda</h1>
        <el-tooltip
            :content="`${props.config.gitInfo.branch} ${props.config.gitInfo.shortCommitId}`"
            placement="right">
          <el-text class="mx-1" size="small">
            &nbsp;v{{ props.config.version }}
          </el-text>
        </el-tooltip>
      </div>
    </div>
    <div class="flex button-list">
      <el-button :icon="Github" bg text type="info" @click="openUrl('https://github.com/MoYuanCN/MintSoda')">
        GitHub
      </el-button>
    </div>
    <div v-loading.fullscreen.lock="actionLoading" class="button-list">
      <PopconfirmView :title="$t('signout')" @confirm="logout">
        <template #reference>
          <el-button type="danger" bg text icon="Back">
            {{ $t('signout-2') }}
          </el-button>
        </template>
      </PopconfirmView>
      <PopconfirmView :title="$t('restart')" @confirm="stop(0)">
        <template #reference>
          <el-button bg icon="RefreshRight" text type="warning">{{ $t('restart-2') }}</el-button>
        </template>
      </PopconfirmView>
      <PopconfirmView :title="$t('shutdown')" @confirm="stop(1)">
        <template #reference>
          <el-button bg icon="SwitchButton" text type="danger">{{ $t('close') }}</el-button>
        </template>
      </PopconfirmView>
      <el-badge :hidden="!about.update" class="item" value="new">
        <el-button :loading="about.version.length < 1" bg icon="Top" text type="success" @click="dialogVisible = true">
          {{ $t('update') }}
        </el-button>
      </el-badge>
    </div>
  </div>
  <el-dialog append-to-body v-if="dialogVisible" v-model="dialogVisible" align-center center
             :title="$t('versionupdate')" width="560" class="about-dialog">
    <div v-if="about.update">
      <div>
        <SettingsItem :label="$t('version')">
          <el-link type="default" :href="`https://github.com/MoYuanCN/MintSoda/releases/tag/v${about.latest}`"
                   target="_blank">
            {{ about.latest }}
          </el-link>
        </SettingsItem>
        <SettingsItem :label="$t('publishedat')">
          {{ about.date }}
        </SettingsItem>
        <SettingsItem :label="$t('size')">
          {{ about['formatSize'] }}
        </SettingsItem>
        <SettingsItem :label="$t('releasenotes')">
          <el-scrollbar class="about-scrollbar" :always="true">
            <div class="markdown-body about-markdown" v-html="md.render(about.markdownBody)"></div>
            <el-alert
                show-icon
                :closable="false"
                class="about-alert"
                :title="$t('updatesrelyongithubandrequirenetworkaccess')"
                type="info"
            />
          </el-scrollbar>
        </SettingsItem>
      </div>
    </div>
    <div v-else>
      <el-empty :description="$t('noupdates')"></el-empty>
    </div>
    <div class="flex about-dialog-footer">
      <el-button bg text icon="Tickets"
                 @click="openUrl('https://github.com/MoYuanCN/MintSoda/releases')"
                 type="primary">
        {{ $t('updatehistory') }}
      </el-button>
      <div>
        <el-button :disabled="!about.update" bg text icon="Check"
                   type="success" @click="update">
          {{ $t('startupdate') }}
        </el-button>
        <el-button bg icon="Close" text @click="dialogVisible = false">{{ $t('cancel') }}</el-button>
      </div>
    </div>
  </el-dialog>
</template>

<script setup>
import {useI18n} from "vue-i18n"
import SettingsItem from "@/view/custom/SettingsItem.vue";
import {computed, onMounted, ref} from "vue";
import {ElMessage} from "element-plus";
import PopconfirmView from "@/view/custom/PopconfirmView.vue";
import {Github} from "@vicons/fa";

import markdownit from 'markdown-it'
import MarkdownItGitHubAlerts from 'markdown-it-github-alerts'
import 'markdown-it-github-alerts/styles/github-colors-light.css'
import 'markdown-it-github-alerts/styles/github-colors-dark-media.css'
import 'markdown-it-github-alerts/styles/github-base.css'

import * as http from "@/js/http.js";
import {authorization, uiCustomization, uiAssetUrl} from "@/js/global.js";
const {t} = useI18n()
let md = markdownit({
  html: true,
  linkify: true
})

md.renderer.rules.link_open = (tokens, idx, options, env, self) => {
  const token = tokens[idx]
  token.attrSet('target', '_blank')
  token.attrSet('rel', 'noopener noreferrer')
  return self.renderToken(tokens, idx, options)
}

md.use(MarkdownItGitHubAlerts)

const actionLoading = ref(false)
const appLogo = computed(() => uiCustomization.value.appLogoImage
    ? uiAssetUrl(uiCustomization.value.appLogoImage)
    : '/icon.png')
const probePing = async (timeoutMs = 3000) => {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  try {
    const res = await fetch(`api/ping?_=${Date.now()}`, {
      method: 'GET',
      cache: 'no-store',
      signal: controller.signal
    })
    if (!res.ok) return {ok: false, instanceId: ''}
    const json = await res.json()
    return {ok: json?.code === 200, instanceId: typeof json?.data === 'string' ? json.data : ''}
  } catch {
    return {ok: false, instanceId: ''}
  } finally {
    clearTimeout(timer)
  }
}

const waitForRestart = async previousInstanceId => {
  const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
  let sawDisconnect = false
  for (let i = 0; i < 60; i++) {
    await sleep(2000)
    const {ok, instanceId} = await probePing()
    if (!ok) {
      sawDisconnect = true
      continue
    }
    const isNewInstance = previousInstanceId && instanceId && instanceId !== previousInstanceId
    const recoveredAfterDown = sawDisconnect && (!previousInstanceId || !instanceId || instanceId !== previousInstanceId)
    if (isNewInstance || recoveredAfterDown) {
      authorization.value = ''
      location.reload()
      return true
    }
  }
  return false
}

const stop = async (status) => {
  actionLoading.value = true
  try {
    const previous = status === 0 ? await probePing() : null
    const res = await http.stop(status)
    ElMessage.success(res.message)
    if (status !== 0) {
      authorization.value = ''
      setTimeout(() => location.reload(), 5000)
      return
    }
    const recovered = await waitForRestart(previous?.instanceId || '')
    if (!recovered) {
      ElMessage.error(t("errorwhilerestarting"))
    }
  } finally {
    actionLoading.value = false
  }
}

const update = async () => {
  actionLoading.value = true
  try {
    const previous = await probePing()
    const res = await http.update()
    dialogVisible.value = false
    ElMessage.success(res.message)
    const recovered = await waitForRestart(previous?.instanceId || '')
    if (!recovered) {
      ElMessage.error(t("errorwhilerestarting"))
    }
  } catch {
    // 更新失败时保持弹窗，错误信息已由 http 层提示。
  } finally {
    actionLoading.value = false
  }
}

const about = ref({
  'version': '',
  'latest': '',
  'update': false,
  'markdownBody': ''
})

onMounted(() => {
  http.about()
      .then(res => {
        about.value = res.data
      })
})

let logout = () => {
  authorization.value = ''
  location.reload()
}

let openUrl = (url) => window.open(url)

let dialogVisible = ref(false)
let props = defineProps(['config'])

</script>

<style scoped>
.about-container {
  width: 100%;
  flex-flow: column;
  justify-content: center;
}

.about-header {
  margin-bottom: 12px;
  align-items: end;
}

.cursor-pointer {
  cursor: pointer;
}

.about-scrollbar {
  margin-bottom: 16px;
  max-height: min(400px, 45vh);
}

.about-markdown {
  width: 100%;
  overflow-wrap: anywhere;
}

.about-markdown :deep(img) {
  max-width: 100%;
  height: auto;
}

.about-alert {
  margin-top: 8px;
}

.about-dialog-footer {
  width: 100%;
  justify-content: space-between;
}

.button-list {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  max-width: 100%;
  gap: 12px;
  margin-bottom: 12px;

  .el-button {
    margin: 0;
  }
}

</style>
