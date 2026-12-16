<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 48 48"
    fill="none"
    aria-hidden="true"
  >
    <!-- Complete letter C (~90° aperture), not a half-circle slice -->
    <path
      fill="#4285F4"
      d="M40.87 10.8A19 19 0 1 0 40.87 37.2l-5.9-5.7A10.8 10.8 0 1 1 34.97 16.5Z"
    />
  </svg>
</template>

<script setup>
defineProps({
  size: { type: [Number, String], default: 24 }
})
</script>
