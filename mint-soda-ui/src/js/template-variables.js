/**
 * 重命名与保存路径支持的占位符。
 * common 为常用项，常驻显示；其余默认折叠，避免输入区被变量淹没。
 */
export const RENAME_VARIABLES = [
  {key: 'title', common: true},
  {key: 'subgroup', common: true},
  {key: 'seasonFormat', common: true},
  {key: 'episodeFormat', common: true},
  {key: 'season'},
  {key: 'episode'},
  {key: 'themoviedbName'},
  {key: 'episodeTitle'},
  {key: 'bgmEpisodeTitle'},
  {key: 'bgmJpEpisodeTitle'},
  {key: 'itemTitle'},
  {key: 'resolution'},
  {key: 'jpTitle'},
  {key: 'bgmId'},
  {key: 'year'},
  {key: 'month'},
  {key: 'date'},
  {key: 'tmdbid'}
]

export const DOWNLOAD_PATH_VARIABLES = [
  {key: 'title', common: true},
  {key: 'subgroup', common: true},
  {key: 'season', common: true},
  {key: 'seasonFormat', common: true},
  {key: 'year', common: true},
  {key: 'letter'},
  {key: 'month'},
  {key: 'monthFormat'},
  {key: 'quarter'},
  {key: 'quarterFormat'},
  {key: 'quarterName'},
  {key: 'tmdbYear'},
  {key: 'themoviedbName'},
  {key: 'tmdbid'},
  {key: 'jpTitle'},
  {key: 'bgmId'}
]

export const toTemplateVariable = item => ({
  ...item,
  token: '${' + item.key + '}',
  labelKey: `tpl${item.key}`
})
