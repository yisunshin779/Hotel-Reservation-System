import { useEffect, useMemo, useState } from 'react'
import { createVietQr } from '../lib/vietqr'
import type { TransferAccount } from '../lib/vietqr'
import { vnd } from '../lib'

function CopyValue({ label, value }: { label: string; value: string }) {
  const [notice, setNotice] = useState('')
  useEffect(() => {
    if (!notice) return
    const timer = setTimeout(() => setNotice(''), 2500)
    return () => clearTimeout(timer)
  }, [notice])
  return <div className="transfer-detail"><div><dt>{label}</dt><dd>{value}</dd></div><button type="button" className="transfer-copy" aria-label={`Sao chép ${label.toLowerCase()}`} onClick={async () => {
    try { await navigator.clipboard.writeText(value); setNotice('Đã sao chép') }
    catch { setNotice('Không sao chép được. Hãy chọn và sao chép nội dung.') }
  }}>Sao chép</button><span className="transfer-copy-notice" role="status">{notice}</span></div>
}

export default function BankTransferCard({ account, amount, reference, orderCode, secondsLeft }: {
  account: TransferAccount; amount: number; reference: string; orderCode: string; secondsLeft: number
}) {
  const [qr, setQr] = useState<{ payload: string; image: string } | null>(null)
  const [renderError, setRenderError] = useState('')
  const data = useMemo(() => {
    try {
      if (!account.bankName.trim() || !account.accountName.trim()) throw new Error('Chưa cấu hình đầy đủ tài khoản nhận chuyển khoản.')
      return { payload: createVietQr(account, amount, reference), error: '' }
    } catch (error) { return { payload: '', error: (error as Error).message } }
  }, [account.bankBin, account.bankName, account.accountName, account.accountNumber, amount, reference])
  useEffect(() => {
    if (!data.payload) return
    let active = true
    import('qrcode').then(module => module.toDataURL(data.payload, { errorCorrectionLevel: 'M', margin: 4, width: 320, color: { dark: '#161616', light: '#ffffff' } }))
      .then(image => { if (active) { setQr({ payload: data.payload, image }); setRenderError('') } })
      .catch(() => { if (active) setRenderError('Không tạo được ảnh QR. Bạn có thể chuyển khoản bằng thông tin bên dưới.') })
    return () => { active = false }
  }, [data.payload])
  const currentImage = qr?.payload === data.payload ? qr.image : ''
  const expired = secondsLeft <= 0
  return <section className="bank-transfer" aria-labelledby="transfer-title">
    <div className="transfer-heading"><div><span className="payment-eyebrow">CHUYỂN KHOẢN NGÂN HÀNG</span><h2 id="transfer-title">Quét mã. Thanh toán dễ dàng.</h2></div><span className="transfer-brand">QR PAY</span></div>
    {data.error ? <p className="err" role="alert">{data.error}</p> : <>
      <div className="transfer-body">
        <div className="transfer-qr-panel"><span className="transfer-bank">{account.bankName}</span>
          <div className="transfer-qr-frame">
            {expired ? <div className="transfer-qr-placeholder"><b>Đã hết thời gian giữ phòng</b><span>Vui lòng kiểm tra lại đơn trước khi chuyển khoản.</span></div>
              : currentImage && !renderError ? <img src={currentImage} width={264} height={264} alt={`QR chuyển khoản ${vnd(amount)} đến ${account.bankName}, tài khoản ${account.accountNumber}, nội dung ${reference}`} />
              : <div className="transfer-qr-placeholder" role="status">{renderError || 'Đang tạo mã QR...'}</div>}
          </div>
          <p>Mở ứng dụng ngân hàng<br />và chọn <b>Quét mã QR</b></p>
          {currentImage && !expired && !renderError && <a href={currentImage} download={`su-hotel-${reference.replaceAll(' ', '-')}.png`} className="transfer-download">Tải mã QR</a>}
        </div>
        <div className="transfer-information"><span className="transfer-amount-label">Số tiền chuyển khoản</span><strong className="transfer-amount">{vnd(amount)}</strong><p className="transfer-amount-note">Kiểm tra số tiền và người nhận trong ứng dụng ngân hàng.</p>
          <dl className="transfer-details"><div className="transfer-detail"><div><dt>Ngân hàng</dt><dd>{account.bankName}</dd></div></div><div className="transfer-detail"><div><dt>Chủ tài khoản</dt><dd>{account.accountName}</dd></div></div>
            <CopyValue label="Số tài khoản" value={account.accountNumber} /><CopyValue label="Nội dung chuyển khoản" value={reference} /><CopyValue label="Số tiền (VND)" value={String(amount)} />
          </dl>
          <p className="transfer-order-reference">Mã đặt phòng: <span>{orderCode}</span></p>
        </div>
      </div>
      <div className="transfer-instructions"><b>Thanh toán trong 3 bước</b><ol><li>Mở app ngân hàng, quét QR hoặc nhập thông tin bên trên.</li><li>Đối chiếu chủ tài khoản, số tiền và giữ nguyên nội dung chuyển khoản.</li><li>Lưu biên lai để khách sạn đối soát giao dịch.</li></ol></div>
      <p className="transfer-reconcile-note">Chuyển khoản chưa được xác nhận tự động. Đơn chỉ được ghi nhận đã thanh toán sau khi khách sạn đối soát; nếu gần hết hạn giữ phòng, hãy liên hệ khách sạn trước khi chuyển.</p>
    </>}
  </section>
}
