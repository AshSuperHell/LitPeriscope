<script setup>
/**
 * dock 图标：照搬原生 AppIcons 那五个。
 *
 * 为什么不用通用图标集：原生的「课表」是带色块的格子、「考试」是折角卷面加对勾，
 * 都是为了在 20dp 上一眼分得开。换成任何图标集（都是「带行的纸」）就会重演
 * 「课表和考试点错」的老问题。
 *
 * 三个是实心（Dashboard / BarChart / Settings，Material 原样），
 * 两个是自己画的描边（Timetable / Exam），线宽 1.5/1.6，和原生的视觉重量对齐。
 */
defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 22 },
})
</script>

<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    :fill="name === 'overview' || name === 'grades' || name === 'settings' ? 'currentColor' : 'none'"
    aria-hidden="true"
  >
    <!-- 概览：四格仪表盘（Material Dashboard，实心） -->
    <path
      v-if="name === 'overview'"
      d="M3 13h8V3H3v10zm0 8h8v-6H3v6zm10 0h8V11h-8v10zm0-18v6h8V3h-8z"
    />

    <!-- 课表：表格 + 右下角一格填实（暗示这格有课） -->
    <g v-else-if="name === 'schedule'" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round">
      <rect x="3.6" y="4.2" width="16.8" height="16" rx="2.6" />
      <path d="M3.6 9h16.8M12 9v11.2M3.6 14.6h16.8" />
      <rect x="13.6" y="16" width="5" height="3" rx="0.8" fill="currentColor" stroke="none" />
    </g>

    <!-- 考试：折角卷面 + 对勾 -->
    <g v-else-if="name === 'exam'" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round">
      <path d="M5.2 3.6h9.2L19 8.2v12.2H5.2z" />
      <path d="M14.4 3.6v4.6H19" />
      <path d="M8.2 13.4l2.4 2.4 4.4-4.4" stroke-width="2" stroke-linecap="round" />
    </g>

    <!-- 成绩：三根柱（Material BarChart，实心） -->
    <path v-else-if="name === 'grades'" d="M5 9.2h3V19H5zM10.6 5h2.8v14h-2.8zm5.6 8H19v6h-2.8z" />

    <!-- 设置：齿轮（Material Settings，实心） -->
    <path
      v-else-if="name === 'settings'"
      d="M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.48.48 0 0 0-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54a.48.48 0 0 0-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96a.48.48 0 0 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32a.49.49 0 0 0-.12-.61l-2.01-1.58zM12 15.6A3.6 3.6 0 1 1 12 8.4a3.6 3.6 0 0 1 0 7.2z"
    />
  </svg>
</template>
