<script setup>
defineProps({ on: Boolean })
defineEmits(['toggle'])
</script>

<template>
  <button type="button" class="switch inset" :class="{ on }" @click="$emit('toggle')">
    <i />
  </button>
</template>
