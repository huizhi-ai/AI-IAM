<template>
  <span class="brand-wordmark" aria-label="IAM">
    <span
      v-for="(letter, i) in letters"
      :key="i"
      :style="{ color: palette[i % palette.length] }"
    >{{ letter }}</span>
  </span>
</template>

<script setup>
/** Google logo sequence: blue, red, yellow, blue, green, red */
const palette = ['#4285F4', '#EA4335', '#FBBC05', '#4285F4', '#34A853', '#EA4335']
const letters = 'IAM'.split('')
</script>

<style scoped>
.brand-wordmark {
  display: inline-flex;
  font-family: "Google Sans", Roboto, "Helvetica Neue", "Segoe UI", sans-serif;
  font-size: 40px;
  font-weight: 500;
  letter-spacing: -0.03em;
  line-height: 1;
  user-select: none;
}
</style>
