import assert from 'node:assert/strict'
import { test } from 'node:test'
import QRCode from 'qrcode'
import jsQR from 'jsqr'
import { createVietQr, crc16, transferReference } from '../src/lib/vietqr.ts'

const bank = { bankBin: '970422', accountNumber: '03900000000' }
function fields(payload) {
  const map = {}
  for (let offset = 0; offset < payload.length;) {
    const id = payload.slice(offset, offset + 2)
    const length = Number(payload.slice(offset + 2, offset + 4))
    assert.ok(Number.isInteger(length) && offset + 4 + length <= payload.length)
    map[id] = payload.slice(offset + 4, offset + 4 + length)
    offset += 4 + length
  }
  return map
}
test('CRC-16/CCITT-FALSE matches the standard check value', () => {
  assert.equal(crc16('123456789'), '29B1')
})
test('the QR preserves the beneficiary account including its leading zero', () => {
  const payload = createVietQr(bank, 1800000, 'HRS 123')
  const root = fields(payload), network = fields(root['38']), beneficiary = fields(network['01'])
  assert.equal(root['00'], '01')
  assert.equal(root['01'], '12')
  assert.equal(network['00'], 'A000000727')
  assert.equal(network['02'], 'QRIBFTTA')
  assert.equal(beneficiary['00'], bank.bankBin)
  assert.equal(beneficiary['01'], bank.accountNumber)
  assert.equal(root['53'], '704')
  assert.equal(root['54'], '1800000')
  assert.equal(root['58'], 'VN')
  assert.equal(fields(root['62'])['08'], 'HRS 123')
  assert.equal(root['63'], crc16(payload.slice(0, -4)))
})
test('changing the payment plan encodes the new exact amount', () => {
  assert.equal(fields(createVietQr(bank, 540000, 'HRS 123'))['54'], '540000')
  assert.notEqual(createVietQr(bank, 540000, 'HRS 123'), createVietQr(bank, 1800000, 'HRS 123'))
})
test('references use complete reservation IDs and fit the 25-character limit', () => {
  assert.notEqual(transferReference(123), transferReference(124))
  assert.equal(transferReference(123), 'HRS 123')
  assert.ok(transferReference(Number.MAX_SAFE_INTEGER).length <= 25)
  for (const id of [0, -1, 1.5, Number.MAX_SAFE_INTEGER + 1]) assert.throws(() => transferReference(id))
})
test('invalid or fractional amounts never generate a transfer QR', () => {
  for (const amount of [0, -100, 1.5, NaN, Infinity, 10000000000000]) {
    assert.throws(() => createVietQr(bank, amount, 'HRS 123'))
  }
})
test('missing or malformed bank details and unsafe references are rejected', () => {
  assert.throws(() => createVietQr({ ...bank, bankBin: '' }, 100000, 'HRS 123'))
  assert.throws(() => createVietQr({ ...bank, accountNumber: '' }, 100000, 'HRS 123'))
  assert.throws(() => createVietQr(bank, 100000, 'A'.repeat(26)))
  assert.throws(() => createVietQr(bank, 100000, 'HRS <script>'))
})
test('a second QR decoder recovers the exact payload from the generated image', () => {
  const payload = createVietQr(bank, 1800000, 'HRS 123')
  const qr = QRCode.create(payload, { errorCorrectionLevel: 'M' })
  const margin = 4, scale = 6, size = (qr.modules.size + margin * 2) * scale
  const rgba = new Uint8ClampedArray(size * size * 4).fill(255)
  for (let y = 0; y < qr.modules.size; y++) for (let x = 0; x < qr.modules.size; x++) {
    if (!qr.modules.get(y, x)) continue
    for (let dy = 0; dy < scale; dy++) for (let dx = 0; dx < scale; dx++) {
      const pixel = (((y + margin) * scale + dy) * size + (x + margin) * scale + dx) * 4
      rgba[pixel] = rgba[pixel + 1] = rgba[pixel + 2] = 0
    }
  }
  assert.equal(jsQR(rgba, size, size)?.data, payload)
})
