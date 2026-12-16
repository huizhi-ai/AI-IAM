import { ref } from 'vue'

/**
 * 新说明放在最前面。id 和用户上次看过的不同时，侧栏「发布说明」出未读点。
 * 打开该页后点消失。
 */
export const RELEASE_NOTES = []

const SEEN_KEY = 'iam_release_seen'

export const releaseUnread = ref(false)

export function latestReleaseId() {
  return RELEASE_NOTES[0]?.id || ''
}

export function refreshReleaseUnread() {
  const latest = latestReleaseId()
  releaseUnread.value = !!latest && localStorage.getItem(SEEN_KEY) !== latest
}

export function markReleaseSeen() {
  const latest = latestReleaseId()
  if (latest) localStorage.setItem(SEEN_KEY, latest)
  releaseUnread.value = false
}
