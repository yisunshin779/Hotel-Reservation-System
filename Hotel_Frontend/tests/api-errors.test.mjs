import assert from 'node:assert/strict'
import { test } from 'node:test'
import { getApiErrorMessage } from '../src/api/errors.ts'

test('preserves the login error returned by the server', async () => {
  assert.equal(await getApiErrorMessage({ response: { status: 400, data: { message: 'Thông tin đăng nhập không đúng' } } }), 'Thông tin đăng nhập không đúng')
})
test('reports network failures and timeouts separately', async () => {
  assert.match(await getApiErrorMessage({ code: 'ERR_NETWORK' }), /Không kết nối/)
  for (const code of ['ECONNABORTED', 'ETIMEDOUT']) {
    assert.match(await getApiErrorMessage({ code }), /phản hồi quá lâu/)
  }
})
test('an empty forbidden response is not reported as a connection failure', async () => {
  assert.match(await getApiErrorMessage({ response: { status: 403, data: '' } }), /không có quyền/)
})
test('an unavailable proxy upstream is reported as a server failure', async () => {
  for (const status of [500, 502, 503, 504]) {
    assert.match(await getApiErrorMessage({ response: { status, data: '' } }), /Máy chủ/)
    assert.doesNotMatch(await getApiErrorMessage({ response: { status, data: '' } }), /Không kết nối/)
  }
})
test('decodes JSON errors returned by file-download endpoints', async () => {
  assert.equal(await getApiErrorMessage({ response: { status: 400, data: new Blob([JSON.stringify({ message: 'Khoảng ngày không hợp lệ' })]) } }), 'Khoảng ngày không hợp lệ')
})
test('does not expose HTML error pages as user messages', async () => {
  assert.match(await getApiErrorMessage({ response: { status: 503, data: '<html>Proxy error</html>' } }), /chưa sẵn sàng/)
})
test('handles missing messages without reporting a network error', async () => {
  for (const data of [null, undefined, {}, { message: '' }, { message: ' ' }, { message: 123 }]) {
    assert.match(await getApiErrorMessage({ response: { status: 401, data } }), /Phiên đăng nhập/)
  }
})
