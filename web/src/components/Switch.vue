<script setup>
defineProps({ on: Boolean })
defineEmits(['toggle'])
</script>

<template>
  <button
    v-ripple
    type="button"
    class="switch inset"
    :class="{ on }"
    role="switch"
    :aria-checked="on"
    @click="$emit('toggle')"
  >
    <i>
      <svg v-if="on" class="sw-ico sw-check" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <path d="M3.2 8.4 6.4 11.4 12.8 4.8" />
      </svg>
      <svg v-else class="sw-ico sw-cross" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true">
        <path d="M4.6 4.6 11.4 11.4M11.4 4.6 4.6 11.4" />
      </svg>
    </i>
  </button>
</template>
