/**
 * 把后端分页接口拉全：按页调用 fetchPage(page)，直到拿满 total 或某页为空。
 * fetchPage 需返回 {items, total}（即 PageResponse 的 data）。
 * 返回 {items, total}，total 取最后一页报告的值（没有时用已拿到的条数）。
 */
export async function fetchAllPages(fetchPage, { maxPages = 1000 } = {}) {
  const items = []
  let total = 0
  for (let page = 1; page <= maxPages; page++) {
    const res = await fetchPage(page)
    const batch = res?.items || []
    total = res?.total ?? batch.length
    items.push(...batch)
    if (!batch.length || items.length >= total) break
  }
  return { items, total: Math.max(total, items.length) }
}
