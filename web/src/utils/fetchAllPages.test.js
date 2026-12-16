import test from 'node:test'
import assert from 'node:assert/strict'
import { fetchAllPages } from './fetchAllPages.js'

function fakeServer(all, size) {
  const calls = []
  const fetchPage = async (page) => {
    calls.push(page)
    const start = (page - 1) * size
    return { items: all.slice(start, start + size), total: all.length }
  }
  return { fetchPage, calls }
}

test('pulls every page when tenant has more users than one page (the 200-cap regression)', async () => {
  const all = Array.from({ length: 537 }, (_, i) => ({ id: i }))
  const { fetchPage, calls } = fakeServer(all, 200)
  const result = await fetchAllPages(fetchPage)
  assert.equal(result.items.length, 537)
  assert.equal(result.total, 537)
  assert.deepEqual(calls, [1, 2, 3])
  assert.equal(result.items[536].id, 536)
})

test('single page: no extra request', async () => {
  const all = Array.from({ length: 5 }, (_, i) => ({ id: i }))
  const { fetchPage, calls } = fakeServer(all, 200)
  const result = await fetchAllPages(fetchPage)
  assert.equal(result.items.length, 5)
  assert.deepEqual(calls, [1])
})

test('empty tenant returns empty list', async () => {
  const { fetchPage } = fakeServer([], 200)
  const result = await fetchAllPages(fetchPage)
  assert.deepEqual(result, { items: [], total: 0 })
})

test('stops on an empty page even if total says more (no infinite loop)', async () => {
  const calls = []
  const result = await fetchAllPages(async (page) => {
    calls.push(page)
    return page === 1 ? { items: [{ id: 1 }], total: 10 } : { items: [], total: 10 }
  })
  assert.equal(result.items.length, 1)
  assert.deepEqual(calls, [1, 2])
})

test('respects maxPages guard', async () => {
  const calls = []
  await fetchAllPages(async (page) => {
    calls.push(page)
    return { items: [{ id: page }], total: 1e9 }
  }, { maxPages: 3 })
  assert.deepEqual(calls, [1, 2, 3])
})
