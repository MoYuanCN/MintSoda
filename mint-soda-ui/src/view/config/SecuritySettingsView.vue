<template>
  <div class="settings-stack">
    <SettingsCard :title="$t('accountsecurity')">
      <SettingsItem :label="$t('username')">
        <el-input v-model="props.config.login.username" autocomplete="new-password"
                  class="settings-wide"/>
      </SettingsItem>
      <SettingsItem :label="$t('password')">
        <div class="stack">
          <el-input v-model="props.config.login.password" type="password" show-password
                    :placeholder="$t('leaveblanktokeepthecurrentpassword')"
                    autocomplete="new-password" class="settings-wide"/>
          <el-text size="small" type="info">
            {{ $t('changingtheusernameorpasswordsignsoutallsess') }}
          </el-text>
        </div>
      </SettingsItem>
      <SettingsItem :label="$t('sessionvalidity')">
        <el-input-number v-model="props.config.loginEffectiveHours" :min="0">
          <template #suffix><span>{{ $t('hours') }}</span></template>
        </el-input-number>
      </SettingsItem>
      <SettingsItem :label="$t('other')">
        <div class="stack">
          <el-checkbox v-model="props.config.multiLoginForbidden" :label="$t('forbidconcurrentsessions')"/>
          <el-checkbox v-model="props.config.verifyLoginIp" :label="$t('invalidatesessioniftheipchanges')"/>
          <el-checkbox v-model="props.config.limitLoginAttempts" :label="$t('limitloginattempts')"/>
        </div>
      </SettingsItem>
    </SettingsCard>

    <SettingsCard :title="$t('passkey')" :description="$t('passkeyhint')">
      <template #actions>
        <el-button type="primary" plain size="small" icon="Plus"
                   :loading="passkeyRegistering"
                   :disabled="!!passkeyUnsupportedReason"
                   @click="addPasskey">
          {{ $t('passkeyadd') }}
        </el-button>
      </template>
      <el-alert v-if="passkeyUnsupportedReason" :title="passkeyUnsupportedReason"
                type="warning" :closable="false" show-icon class="passkey-alert"/>
      <div v-loading="passkeyLoading" class="passkey-list-wrap">
        <div v-if="!passkeyList.length" class="passkey-empty">
          {{ $t('passkeyempty', {host: currentHostname}) }}
        </div>
        <div v-else class="passkey-list">
          <div v-for="item in passkeyList" :key="item.id" class="passkey-item">
            <div class="passkey-item-main">
              <div class="passkey-item-title-row">
                <span class="passkey-item-name">{{ item.name }}</span>
                <el-tag size="small" :type="item.rpId === currentHostname ? 'success' : 'info'" effect="plain">
                  {{ item.rpId }}
                </el-tag>
                <el-tag v-if="item.backupState" size="small" type="primary" effect="plain">
                  {{ $t('passkeysynced') }}
                </el-tag>
              </div>
              <div class="passkey-item-meta">
                <span>{{ $t('passkeycreated', {time: formatPasskeyTime(item.createdAt)}) }}</span>
                <span class="passkey-meta-dot">·</span>
                <span>{{ item.lastUsedAt ? $t('passkeylastused', {time: formatPasskeyTime(item.lastUsedAt)}) : $t('passkeyneverused') }}</span>
                <template v-if="item.transports && item.transports.length">
                  <span class="passkey-meta-dot">·</span>
                  <span>{{ item.transports.map(passkeyTransportLabel).join(' / ') }}</span>
                </template>
              </div>
            </div>
            <div class="passkey-item-actions">
              <el-button size="small" text bg @click="renamePasskey(item)">{{ $t('rename') }}</el-button>
              <el-button size="small" text bg type="danger" @click="deletePasskey(item)">{{ $t('delete') }}</el-button>
            </div>
          </div>
        </div>
      </div>
    </SettingsCard>

    <SettingsCard :title="$t('accesscontrol')">
      <SettingsItem :label="$t('other')">
        <div class="stack">
          <el-checkbox v-model="props.config.innerIP" :label="$t('blockpublicaccess')"/>
          <el-checkbox v-model="props.config.allowCors" :label="$t('allowcors')"/>
        </div>
      </SettingsItem>
      <SettingsItem :label="$t('ipallowlist')">
        <div class="stack">
          <el-switch v-model="props.config.ipWhitelist"/>
          <el-input class="settings-wide" type="textarea" :autosize="{ minRows: 2, maxRows: 6}"
                    :disabled="!props.config.ipWhitelist"
                    placeholder="127.0.0.1&#10;192.168.1.0/24"
                    v-model="props.config.ipWhitelistStr"/>
          <el-text size="small" type="info">{{ $t('skipauthenticationfortheseipsoneperline') }}</el-text>
        </div>
      </SettingsItem>
      <SettingsItem :label="$t('trustedreverseproxyips')">
        <div class="stack">
          <el-checkbox v-model="props.config.reverseProxyTrustIpListEnabled" :label="$t('enable-3')"/>
          <el-input-tag v-model="props.config.reverseProxyTrustIpList" class="settings-wide"/>
        </div>
      </SettingsItem>
      <SettingsItem :label="$t('loopbackrssallowlist')">
        <div class="stack">
          <el-input v-model="props.config.loopbackRssUrls" class="settings-wide" type="textarea"
                    :autosize="{ minRows: 2, maxRows: 6 }" placeholder="http://127.0.0.1:6000/rss/feed.xml"/>
          <el-text size="small" type="info">{{ $t('loopbackrssallowlisthint') }}</el-text>
        </div>
      </SettingsItem>
      <SettingsItem label="Api Key">
        <div class="inline-fields">
          <el-input v-model="props.config.apiKey" readonly/>
          <el-button bg text @click="createApiKey">{{ $t('generate') }}</el-button>
          <el-button bg text @click="copy(props.config.apiKey)">{{ $t('copy') }}</el-button>
        </div>
      </SettingsItem>
    </SettingsCard>
  </div>
</template>

<script setup>
import {useI18n} from "vue-i18n"
import {ElMessage, ElMessageBox} from "element-plus"
import {onMounted, ref} from "vue"
import dayjs from "dayjs"
import SettingsItem from "@/view/custom/SettingsItem.vue"
import SettingsCard from "@/view/custom/SettingsCard.vue"
import * as http from "@/js/http.js"
import {
  formatPasskeyError,
  getPasskeyUnsupportedReason,
  passkeyTransportLabel,
  startPasskeyRegistration
} from "@/js/passkey.js"

const {t} = useI18n()
const props = defineProps({config: {type: Object, required: true}})

const passkeyList = ref([])
const passkeyLoading = ref(false)
const passkeyRegistering = ref(false)
const passkeyUnsupportedReason = getPasskeyUnsupportedReason()
const currentHostname = typeof window !== 'undefined' ? window.location.hostname : ''

const formatPasskeyTime = ts => ts ? dayjs(ts).format('YYYY-MM-DD HH:mm') : '-'

const loadPasskeys = () => {
  passkeyLoading.value = true
  http.passkeyList()
      .then(res => {
        passkeyList.value = Array.isArray(res.data) ? res.data : []
      })
      .catch(() => {
        passkeyList.value = []
      })
      .finally(() => {
        passkeyLoading.value = false
      })
}

const addPasskey = async () => {
  if (passkeyUnsupportedReason) {
    ElMessage.warning(passkeyUnsupportedReason)
    return
  }
  let inputName = ''
  try {
    const {value} = await ElMessageBox.prompt(
        t('passkeyaddprompt'),
        t('passkeyaddtitle'),
        {
          confirmButtonText: t('passkeyaddconfirm'),
          cancelButtonText: t('cancel'),
          inputPlaceholder: t('passkeyaddplaceholder')
        }
    )
    inputName = (value || '').trim()
  } catch {
    return
  }
  passkeyRegistering.value = true
  try {
    const optRes = await http.passkeyRegisterOptions()
    const {challengeId, publicKey} = optRes.data || {}
    const credential = await startPasskeyRegistration(publicKey)
    await http.passkeyRegisterVerify({
      challengeId,
      name: inputName,
      attestationObject: credential.attestationObject,
      clientDataJSON: credential.clientDataJSON,
      transports: credential.transports
    })
    ElMessage.success(t('passkeyaddsuccess'))
    loadPasskeys()
  } catch (err) {
    if (err && err.name && err.name !== 'Error') {
      ElMessage.error(formatPasskeyError(err))
    }
  } finally {
    passkeyRegistering.value = false
  }
}

const renamePasskey = async item => {
  let newName = ''
  try {
    const {value} = await ElMessageBox.prompt(t('passkeyrenameprompt'), t('passkeyrenametitle'), {
      confirmButtonText: t('confirm'),
      cancelButtonText: t('cancel'),
      inputValue: item.name,
      inputValidator: v => (v && v.trim() ? true : t('passkeyrenamerequired'))
    })
    newName = value.trim()
  } catch {
    return
  }
  http.passkeyRename(item.id, newName)
      .then(() => {
        ElMessage.success(t('passkeyrenamesuccess'))
        loadPasskeys()
      })
}

const deletePasskey = async item => {
  try {
    await ElMessageBox.confirm(
        t('passkeydeleteconfirm', {name: item.name}),
        t('passkeydeletetitle'),
        {
          confirmButtonText: t('delete'),
          cancelButtonText: t('cancel'),
          type: 'warning'
        }
    )
  } catch {
    return
  }
  http.passkeyDelete(item.id)
      .then(() => {
        ElMessage.success(t('passkeydeletesuccess'))
        loadPasskeys()
      })
}

onMounted(() => {
  loadPasskeys()
})

const generateRandomString = length => {
  const charset = 'abcdefghijklmnopqrstuvwxyz0123456789'
  let value = ''
  for (let i = 0; i < length; i++) {
    value += charset[Math.floor(Math.random() * charset.length)]
  }
  return value
}

const createApiKey = () => {
  props.config.apiKey = generateRandomString(64)
}

const copy = value => {
  const input = document.createElement('input')
  input.value = value
  document.body.appendChild(input)
  input.select()
  document.execCommand('copy')
  document.body.removeChild(input)
  ElMessage.success(t('copied'))
}
</script>

<style scoped>
.stack {
  display: grid;
  gap: 6px;
  width: 100%;
  justify-items: start;
}

.inline-fields {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  flex-wrap: wrap;
}

.passkey-alert {
  margin-bottom: 12px;
}

.passkey-list-wrap {
  min-height: 44px;
  margin-bottom: 16px;
}

.passkey-empty {
  padding: 16px 12px;
  border-radius: 10px;
  border: 1px dashed var(--el-border-color);
  font-size: calc(var(--app-font-size) - 2px);
  color: var(--el-text-color-secondary);
  text-align: center;
}

.passkey-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.passkey-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 14px;
  border-radius: calc(var(--app-corner-radius) * .7);
  border: 1px solid var(--el-border-color-lighter);
  background: color-mix(in srgb, var(--el-fill-color-light) 60%, transparent);
}

.passkey-item-main {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.passkey-item-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.passkey-item-name {
  font-size: calc(var(--app-font-size) - .5px);
  font-weight: 600;
  color: var(--el-text-color-primary);
  word-break: break-word;
}

.passkey-item-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: calc(var(--app-font-size) - 2px);
  color: var(--el-text-color-secondary);
}

.passkey-meta-dot {
  opacity: .5;
}

.passkey-item-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.passkey-item-actions .el-button {
  margin-left: 0;
}

@media (max-width: 700px) {
  .passkey-item {
    flex-direction: column;
    align-items: stretch;
  }

  .passkey-item-actions {
    justify-content: flex-end;
  }
}
</style>
