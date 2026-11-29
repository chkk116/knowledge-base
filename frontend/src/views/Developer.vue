<script setup>
/**
 * API 接入指南（独立页面 /developer）
 *
 * 正文渲染统一放在 components/ApiDoc.vue——偏好设置的「接入指南」标签页用的也是同一个组件，
 * 两边永远读同一份 API.md，不会出现页面内嵌版和独立页内容对不上的情况。
 */
import ApiDoc from '../components/ApiDoc.vue'
</script>

<template>
  <ApiDoc />
</template>
