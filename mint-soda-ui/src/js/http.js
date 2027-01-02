import api from "@/js/api.js";
import {md5} from "js-md5";

/**
 * 获取设置
 * @returns {Promise<unknown>}
 */
export let config = () => api.post('api/config')

export let publicSettings = () => api.post('api/publicSettings')

/**
 * 修改设置
 * @param config 设置
 * @returns {Promise<unknown>}
 */
export let setConfig = (config) => api.post('api/setConfig', config);

/**
 * 获取配置分块清单
 */
export let configSections = () => api.post('api/config/sections')

/**
 * 按分块读取设置
 */
export let configSection = (section) => api.post(`api/config/section?section=${encodeURIComponent(section)}`)

/**
 * 按分块保存设置
 */
export let setConfigSection = (section, config) =>
    api.post(`api/setConfig/section?section=${encodeURIComponent(section)}`, config)

/**
 * 同步全局规则到所有订阅
 * @param payload {exclude, match, reverseMatch, mode}
 * @returns {Promise<unknown>}
 */
export let syncGlobalRules = (payload) => api.post('api/syncGlobalRules', payload)

/**
 * 订阅列表
 * @returns {Promise<unknown>}
 */
export let listAni = (sort) => api.post(sort ? `api/listAni?sort=${encodeURIComponent(sort)}` : 'api/listAni')

/**
 * 添加订阅
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let addAni = (ani, override = false) => api.post(`api/addAni?override=${override}`, ani, {silent: true})

/**
 * 修改订阅
 * @param move 自动移动本地文件
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let setAni = (move, ani) => api.post(`api/setAni?move=${move}`, ani)

/**
 * 删除订阅
 * @param deleteFiles 同时删除本地文件
 * @param ids ids
 * @returns {Promise<unknown>}
 */
export let deleteAni = (deleteFiles, ids) => api.post(`api/deleteAni?deleteFiles=${deleteFiles}`, ids)

/**
 * 关于
 * @returns {Promise<unknown>}
 */
export let about = () => api.post('api/about')

/**
 * 更新
 * @returns {Promise<unknown>}
 */
export let update = () => api.post('api/update')

/**
 * 获取Mikan番剧列表
 * @param text 关键词
 * @param season 季度
 * @returns {Promise<unknown>}
 */
export let mikan = (text, season) => api.post(`api/mikan?text=${encodeURIComponent(text ?? '')}`, season)

/**
 * 获取Mikan番剧的字幕组列表
 * @param url 番剧url
 * @returns {Promise<unknown>}
 */
export let mikanGroup = (url) => api.post(`api/mikanGroup?url=${encodeURIComponent(url)}`)

/**
 * 获取AniBT番剧的字幕组列表
 * @param url 番剧url
 * @returns {Promise<unknown>}
 */
export let aniBTGroup = (url) => api.post(`api/aniBTGroup?bgmId=${encodeURIComponent(url)}`)

/**
 * 刷新全部订阅
 * @returns {Promise<unknown>}
 */
export let refreshAll = () => api.post('api/refreshAll')

/**
 * 刷新订阅
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let refreshAni = (ani) => api.post('api/refreshAni', ani)

/**
 * 获取 RSS 刷新状态
 * @returns {Promise<unknown>}
 */
export let rssStatus = (options = {silent: true}) => api.get('api/rssStatus', options)

/**
 * 将RSS转换为订阅
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let rssToAni = (ani) => api.post('api/rssToAni', ani)

/**
 * 预览订阅
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let previewAni = (ani) => api.post('api/previewAni', ani)

export let setReverseMatch = payload => api.post('api/setReverseMatch', payload)

export let testReverseMatch = payload => api.post('api/testReverseMatch', payload)

/**
 * 日志
 * @returns {Promise<unknown>}
 */
export let logs = () => api.post('api/logs')

/**
 * 清理日志
 * @returns {Promise<unknown>}
 */
export let clearLogs = () => api.post('api/clearLogs')

/**
 * 获取TMDB标题
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let getThemoviedbName = (ani) => api.post('api/getThemoviedbName', ani)

/**
 * 获取TMDB剧集组
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let getThemoviedbGroup = (ani) => api.post('api/getThemoviedbGroup', ani)

/**
 * 测试通知
 * @param notificationConfig 通知设置
 * @returns {Promise<unknown>}
 */
export let testNotification = (notificationConfig) => api.post('api/testNotification', notificationConfig)

/**
 * 新的通知
 * @returns {Promise<unknown>}
 */
export let newNotification = () => api.post('api/newNotification')

/**
 * 获取BGM标题
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let getBgmTitle = (ani) => api.post('api/getBgmTitle', ani)


/**
 * 搜索BGM条目
 * @param name 关键词
 * @returns {Promise<unknown>}
 */
export let searchBgm = (name) => api.post(`api/searchBgm?name=${encodeURIComponent(name ?? '')}`)

/**
 * 代理测试
 * @param url url
 * @param config 设置
 * @returns {Promise<unknown>}
 */
export let testProxy = (url, config) => api.post(`api/testProxy?url=${encodeURIComponent(url)}`, config)

/**
 * 更新总集数
 * @param force 强制
 * @param ids ids
 * @returns {Promise<unknown>}
 */
export let updateTotalEpisodeNumber = (force, ids) => api.post(`api/updateTotalEpisodeNumber?force=${force}`, ids)

/**
 * 批量 启用/禁用 订阅
 * @param value true/false
 * @param ids ids
 * @returns {Promise<unknown>}
 */
export let batchEnable = (value, ids) => api.post(`api/batchEnable?value=${value}`, ids)

/**
 * 导入订阅
 * @param anis 订阅列表
 * @returns {Promise<unknown>}
 */
export let importAni = (anis) => api.post('api/importAni', anis)

/**
 * 停止服务
 * @param status 0:重启 2:关闭
 * @returns {Promise<unknown>}
 */
export let stop = (status) => api.post(`api/stop?status=${status}`)

/**
 * 刷新封面
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let refreshCover = (ani) => api.post('api/refreshCover', ani)

/**
 * 获取下载位置
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let downloadPath = (ani) => api.post('api/downloadPath', ani)

/**
 * 获取当前BGM账号信息
 * @param ani 订阅
 * @returns {Promise<unknown>}
 */
export let meBgm = (ani) => api.post('api/meBgm', ani)

/**
 * 获取Emby媒体库
 * @param config 设置
 * @returns {Promise<unknown>}
 */
export let getEmbyViews = (config) => api.post('api/getEmbyViews', config)

/**
 * 清理缓存
 * @returns {Promise<unknown>}
 */
export let clearCache = () => api.post('api/clearCache')

/**
 * 下载器测试
 * @param config 设置
 * @returns {Promise<unknown>}
 */
export let downloadLoginTest = (config) => api.post('api/downloadLoginTest', config)

/**
 * 获取TG最近消息
 * @param notificationConfig 通知配置
 * @returns {Promise<unknown>}
 */
export let getTgUpdates = (notificationConfig) => api.post('api/getTgUpdates', notificationConfig)

/**
 * 登录
 * @param user
 * @returns {Promise<unknown>}
 */
export let login = (user) => {
    user = JSON.parse(JSON.stringify(user))
    user.password = md5(user.password)
    return api.post('api/login', user)
}

/**
 * 首次启动初始化状态
 * @returns {Promise<unknown>}
 */
export let setupStatus = () => api.post('api/setupStatus', null, {silent: true})

/**
 * 首次启动设置账号
 * @param user 用户名与密码
 * @returns {Promise<unknown>}
 */
export let setup = user => api.post('api/setup', user)

/**
 * 测试IP白名单
 * @returns {Promise<Response>}
 */
export let testIpWhitelist = () => fetch('api/testIpWhitelist', {method: 'post'}).then(res => res.json())

/**
 * 开始下载合集
 * @param info 合集
 * @returns {Promise<unknown>}
 */
export let startCollection = (info) => api.post('api/startCollection', info)

/**
 * 预览合集
 * @param info 合集
 * @returns {Promise<unknown>}
 */
export let previewCollection = (info) => api.post('api/previewCollection', info)

/**
 * 获取合集字幕组
 * @param info 合集
 * @returns {Promise<unknown>}
 */
export let getCollectionSubgroup = (info) => api.post('api/getCollectionSubgroup', info)

/**
 * 获取合集实际使用的保存位置
 * @param ani 合集关联的订阅信息
 * @returns {Promise<unknown>}
 */
export let collectionDownloadPath = (ani) => api.post('api/collectionDownloadPath', ani)

/**
 * 将指定id的BGM番剧转换为订阅
 * @param id BGM的ID
 * @returns {Promise<unknown>}
 */
export let getAniBySubjectId = (id) => api.post(`api/getAniBySubjectId?id=${id}`)

/**
 * 获取AniBT番剧列表
 * @param season 季度
 * @param bgmUrl
 * @param text
 * @returns {Promise<unknown>}
 */
export let aniBT = (season, bgmUrl, text) => api.post('api/aniBT', {
    season,
    bgmUrl,
    title: text
})

/**
 * 删除缓存的种子
 * @param id 订阅id
 * @param hash 种子hash
 * @returns {Promise<unknown>}
 */
export let deleteTorrent = (id, hash) => api.post(`api/deleteTorrent?id=${encodeURIComponent(id)}&hash=${encodeURIComponent(hash)}`)

export let ping = () => api.get("api/ping")

export let devNetworkCheck = () => api.post('api/devNetworkCheck')

export let fontList = () => api.post('api/font/list')

export let deleteFont = filename => api.post(`api/font/delete?filename=${encodeURIComponent(filename)}`)

export let passkeyStatus = () => api.post('api/passkey/status', null, {silent: true})

export let passkeyLoginOptions = () => api.post('api/passkey/login/options')

export let passkeyLoginVerify = (payload) => api.post('api/passkey/login/verify', payload)

export let passkeyList = () => api.post('api/passkey/list')

export let passkeyRegisterOptions = () => api.post('api/passkey/register/options')

export let passkeyRegisterVerify = (payload) => api.post('api/passkey/register/verify', payload)

export let passkeyRename = (id, name) => api.post('api/passkey/rename', {id, name})

export let passkeyDelete = (id) => api.post('api/passkey/delete', {id})
