export interface TransferAccount {
  bankBin: string
  bankName: string
  accountNumber: string
  accountName: string
}

export function transferReference(reservationId: number): string {
  if (!Number.isSafeInteger(reservationId) || reservationId < 1) {
    throw new Error('Mã đơn không hợp lệ để tạo nội dung chuyển khoản.')
  }
  return `HRS ${reservationId}`
}

export function crc16(payload: string): string {
  let crc = 0xffff
  for (let i = 0; i < payload.length; i++) {
    crc ^= payload.charCodeAt(i) << 8
    for (let bit = 0; bit < 8; bit++) crc = ((crc & 0x8000) ? (crc << 1) ^ 0x1021 : crc << 1) & 0xffff
  }
  return crc.toString(16).toUpperCase().padStart(4, '0')
}

function field(id: string, value: string): string {
  if (!/^[\x20-\x7e]*$/.test(value) || value.length > 99) throw new Error('Thông tin QR không hợp lệ.')
  return id + String(value.length).padStart(2, '0') + value
}

// NAPAS247 transfer-to-account payload. Encoded locally; no bank-account lookup is performed.
export function createVietQr(account: Pick<TransferAccount, 'bankBin' | 'accountNumber'>, amount: number, reference: string): string {
  if (!/^\d{6}$/.test(account.bankBin) || !/^[A-Za-z0-9]{1,19}$/.test(account.accountNumber)) {
    throw new Error('Chưa cấu hình đầy đủ tài khoản nhận chuyển khoản.')
  }
  if (!Number.isSafeInteger(amount) || amount <= 0 || String(amount).length > 13) {
    throw new Error('Số tiền chuyển khoản phải là số nguyên VND dương hợp lệ.')
  }
  if (!/^[A-Z0-9 ]{1,25}$/.test(reference)) throw new Error('Nội dung chuyển khoản không hợp lệ.')
  const beneficiary = field('00', account.bankBin) + field('01', account.accountNumber)
  const network = field('00', 'A000000727') + field('01', beneficiary) + field('02', 'QRIBFTTA')
  const body = field('00', '01') + field('01', '12') + field('38', network)
    + field('53', '704') + field('54', String(amount)) + field('58', 'VN')
    + field('62', field('08', reference)) + '6304'
  return body + crc16(body)
}
