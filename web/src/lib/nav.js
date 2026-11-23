/**
 * 底栏的图标表。
 *
 * id 与原生 `WebState.routeId` 一一对应，Dock 与设置页的"导航栏"分组都从这里取图标，
 * 避免两处各写一份 map、加一页时漏掉一处。
 */
export const TAB_ICONS = {
  overview: 'home',
  schedule: 'calendar',
  exam: 'exam',
  grades: 'chart',
  settings: 'gear',
}

export function tabIcon(id) {
  return TAB_ICONS[id] || 'home'
}
