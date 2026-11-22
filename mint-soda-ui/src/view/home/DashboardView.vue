<template>
  <div class="dashboard-page app-page-layout">
    <EditAniView ref="editAniRef"/>
    <CoverView ref="coverRef"/>
    <DelAniView ref="delAniRef" @callback="reloadAfterDelete"/>
    <PageHeaderView :title="$t('home')" :subtitle="`${todayLabel} · ${todayText}`">
      <template #actions>
        <el-button :loading="refreshLoading" icon="Refresh" @click="loadAll" class="auto-button">
          {{ $t('refresh') }}
        </el-button>
      </template>
    </PageHeaderView>
    <div class="dashboard-body app-page-content app-page-padding">

      <el-scrollbar class="dashboard-scrollbar hide-scrollbar">
        <div class="dashboard-content">
          <div class="metric-grid">
            <div class="metric-item">
              <div class="metric-icon subscriptions">
                <el-icon>
                  <List/>
                </el-icon>
              </div>
              <div>
                <el-text size="small" type="info">{{ $t('subscriptions') }}</el-text>
                <div class="metric-value">{{ subscriptionTotal }}</div>
              </div>
            </div>
            <div class="metric-item">
              <div class="metric-icon enabled">
                <el-icon>
                  <CircleCheck/>
                </el-icon>
              </div>
              <div>
                <el-text size="small" type="info">{{ $t('enabled') }}</el-text>
                <div class="metric-value">{{ enabledTotal }}</div>
              </div>
            </div>
          </div>

          <section class="dashboard-section today-section">
            <div class="today-section-content">
              <div class="section-title">
                <h3>{{ $t('todayssubscriptions') }}</h3>
                <div class="today-heading-actions">
                  <el-tag type="info">{{ todayAnis.length }}</el-tag>
                  <div v-if="todayAnis.length" class="today-scroll-actions">
                    <el-button :aria-label="$t('scrollleft')" bg circle text @click="scrollToday(-1)">
                      <el-icon>
                        <ArrowLeft/>
                      </el-icon>
                    </el-button>
                    <el-button :aria-label="$t('scrollright')" bg circle text @click="scrollToday(1)">
                      <el-icon>
                        <ArrowRight/>
                      </el-icon>
                    </el-button>
                  </div>
                </div>
              </div>
              <el-empty v-if="!todayAnis.length" :description="$t('nosubscriptionstoday')"/>
              <div v-else ref="todayTrack" class="today-track">
                <div v-for="ani in todayAnis"
                     :key="ani.id"
                     class="today-item">
                  <AniCoverView
                      :item="ani"
                      @edit="editAniRef?.show"
                      @cover="coverRef?.show"
                      @del="delAniRef?.show"
                  />
                </div>
              </div>
            </div>
          </section>

        </div>
      </el-scrollbar>
    </div>
  </div>
</template>

<script setup>
import {useI18n} from "vue-i18n"
import {computed, onActivated, ref} from "vue";
import {ArrowLeft, ArrowRight, CircleCheck, List} from "@element-plus/icons-vue";
import * as http from "@/js/http.js";
import AniCoverView from "@/view/home/AniCoverView.vue";
import EditAniView from "@/view/home/EditAniView.vue";
import CoverView from "@/view/home/CoverView.vue";
import DelAniView from "@/view/home/DelAniView.vue";
import PageHeaderView from "@/view/custom/PageHeaderView.vue";
const {t} = useI18n()
const weekLabels = [t('sunday'), t('monday'), t('tuesday'), t('wednesday'), t('thursday'), t('friday'), t('saturday')]

const refreshLoading = ref(false)
const weekList = ref([])
const subscriptionTotalValue = ref(0)
const todayTrack = ref()
const editAniRef = ref()
const delAniRef = ref()
const coverRef = ref()

// 放送日由后端按 30 小时制与东八区计算；分组标题使用后端标签，摘要显示本地化星期名。
const todayWeekLabel = ref('')
const todayLabel = ref('')
const flatAnis = computed(() => weekList.value.flatMap(week => week.items || []))
const enabledAnis = computed(() => flatAnis.value.filter(item => item.enable))
const subscriptionTotal = computed(() => subscriptionTotalValue.value || flatAnis.value.length)
const enabledTotal = computed(() => enabledAnis.value.length)
const todayAnis = computed(() => {
  const today = weekList.value.find(week => week.weekLabel === todayWeekLabel.value)
  return today ? (today.items || []).filter(item => item.enable) : []
})
const todayText = computed(() => todayAnis.value.length ? t('nsubscriptions', {n: todayAnis.value.length}) : t('nosubscriptions'))
const scrollToday = direction => {
  const track = todayTrack.value
  if (!track) {
    return
  }
  track.scrollBy({
    left: direction * Math.min(track.clientWidth * 0.75, 560),
    behavior: 'smooth'
  })
}

const loadAni = async () => {
  const res = await http.listAni()
  weekList.value = res.data.weekList || []
  subscriptionTotalValue.value = res.data.total || 0
  todayWeekLabel.value = res.data.todayWeekLabel || weekLabels[new Date().getDay()]
  todayLabel.value = weekLabels[res.data.todayWeek] || todayWeekLabel.value
}

const loadAll = async () => {
  refreshLoading.value = true
  try {
    await loadAni()
  } finally {
    refreshLoading.value = false
  }
}

// 删除成功后刷新首页列表和统计，并同步缓存中的订阅页列表。
const reloadAfterDelete = async () => {
  window.$reLoadList?.()
  await loadAll()
}

onActivated(loadAll)
</script>

<style scoped>
.metric-grid {
  grid-column: 1 / -1;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.metric-item {
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  border-radius: 8px;
  background-color: color-mix(in srgb, var(--el-bg-color) var(--app-card-opacity), transparent);
  backdrop-filter: blur(var(--app-card-blur));
}

.metric-icon {
  width: 36px;
  height: 36px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.metric-icon.subscriptions {
  color: var(--el-color-primary);
  background-color: var(--el-color-primary-light-9);
}

.metric-icon.enabled {
  color: var(--el-color-success);
  background-color: var(--el-color-success-light-9);
}

.metric-value {
  margin-top: 2px;
  font-size: 24px;
  line-height: 1.2;
  font-weight: 700;
}

.dashboard-scrollbar {
  flex: 1;
  min-height: 0;
}

.dashboard-content {
  display: grid;
  grid-template-columns: minmax(280px, 0.9fr) minmax(320px, 1.1fr);
  gap: 14px;
  padding-bottom: 8px;
}

.dashboard-section {
  min-width: 0;
  padding: 12px;
  border-radius: 8px;
  background-color: color-mix(in srgb, var(--el-bg-color) var(--app-card-opacity), transparent);
  backdrop-filter: blur(var(--app-card-blur));
}

.section-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.section-title h3 {
  font-size: 16px;
  line-height: 1.4;
}

.today-section {
  position: relative;
  grid-column: 1 / -1;
  overflow: hidden;
}

.today-section-content {
  min-width: 0;
}

.today-heading-actions,
.today-scroll-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.today-scroll-actions .el-button {
  width: 28px;
  height: 28px;
  margin-left: 0;
}

.today-track {
  min-width: 0;
  display: flex;
  gap: 10px;
  overflow-x: auto;
  overflow-y: hidden;
  padding: 2px 2px 8px;
  scroll-behavior: smooth;
  scroll-snap-type: x proximity;
  scrollbar-color: var(--el-border-color) transparent;
  scrollbar-width: thin;
}

.today-track::-webkit-scrollbar {
  height: 6px;
}

.today-track::-webkit-scrollbar-thumb {
  border-radius: 999px;
  background-color: var(--el-border-color);
}

.today-track::-webkit-scrollbar-track {
  background-color: transparent;
}

.today-item {
  flex: 0 0 142px;
  min-width: 0;
  scroll-snap-align: start;
}

.dashboard-table {
  width: 100%;
}

@media (max-width: 900px) {
  .metric-grid,
  .dashboard-content {
    grid-template-columns: 1fr 1fr;
  }
}

@media (max-width: 560px) {
  .dashboard-content {
    grid-template-columns: 1fr;
  }

  .metric-grid {
    grid-template-columns: 1fr 1fr;
  }

  .metric-item {
    padding: 10px;
  }

  .today-scroll-actions {
    display: none;
  }

  .today-item {
    flex-basis: 118px;
  }
}
</style>
