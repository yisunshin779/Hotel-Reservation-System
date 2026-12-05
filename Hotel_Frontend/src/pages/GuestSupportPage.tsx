import { useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import PageHead from '../components/PageHead'
import ReservationSupport from '../components/ReservationSupport'
import { HistoryPager, ROOM_STATUS, historyDate } from '../components/HistoryControls'
import { HistoryApi } from '../api/history'
import { useAuth } from '../store/auth'
import './GuestSupportPage.css'

const PAGE_SIZE = 10

export default function GuestSupportPage() {
  const user = useAuth(s => s.user)
  const [params, setParams] = useSearchParams()
  const selectedCode = params.get('booking') ?? ''
  const [page, setPage] = useState(0)
  const [search, setSearch] = useState('')
  const [filter, setFilter] = useState('')
  const bookings = useQuery({
    queryKey: ['support-bookings', user?.id, page, filter],
    queryFn: () => HistoryApi.rooms({ page, size: PAGE_SIZE, search: filter, paymentStatus: 'ALL', status: 'ALL' }),
    enabled: !!user,
  })
  const selectBooking = (code: string) => setParams(code ? { booking: code } : {})

  return <div className="guest-support op-page">
    <PageHead title="Yêu cầu hỗ trợ" sub="Chọn đơn đặt phòng, gửi vấn đề tới lễ tân và theo dõi phản hồi tại đây."
      crumbs={[{ to: '/', label: 'Trang chủ' }, { label: 'Yêu cầu hỗ trợ' }]} />
    <section className="card guest-support-bookings" aria-labelledby="support-booking-title">
      <h2 id="support-booking-title">Đơn cần hỗ trợ</h2>
      <form className="guest-support-search" onSubmit={event => { event.preventDefault(); setPage(0); setFilter(search.trim()) }}>
        <label htmlFor="support-booking-search">Tìm đơn theo mã hoặc chi nhánh</label>
        <div><input id="support-booking-search" value={search} onChange={event => setSearch(event.target.value)} placeholder="Nhập mã đơn hoặc chi nhánh" />
          <button className="btn" type="submit">Tìm đơn</button></div>
      </form>
      {bookings.isPending && <p role="status">Đang tải đơn đặt phòng...</p>}
      {bookings.error && <p className="err" role="alert">Không tải được đơn đặt phòng. <button className="btn" onClick={() => bookings.refetch()}>Thử lại</button></p>}
      {bookings.data?.items.length === 0 && <p>{filter ? 'Không tìm thấy đơn phù hợp.' : <>Bạn chưa có đơn đặt phòng. <Link to="/search">Tìm phòng</Link> hoặc <Link to="/branches">liên hệ chi nhánh</Link> để được hỗ trợ.</>}</p>}
      {!!bookings.data?.items.length && <div className="guest-support-order-list" role="group" aria-label="Chọn đơn đặt phòng">
        {bookings.data.items.map(booking => <button key={booking.code} type="button" className={selectedCode === booking.code ? 'guest-support-order active' : 'guest-support-order'}
          aria-pressed={selectedCode === booking.code} onClick={() => selectBooking(booking.code)}>
          <span><strong>{booking.code}</strong><small>{booking.branchName} · {historyDate(booking.checkIn)} – {historyDate(booking.checkOut)}</small></span>
          <span>{ROOM_STATUS[booking.reservationStatus] ?? booking.reservationStatus}</span>
        </button>)}
      </div>}
      {bookings.data && <HistoryPager page={page} size={PAGE_SIZE} total={bookings.data.total} busy={bookings.isFetching} onPage={setPage} />}
    </section>
    {selectedCode ? <ReservationSupport key={selectedCode} code={selectedCode} /> :
      <p className="guest-support-prompt" role="status">Chọn một đơn ở trên để gửi yêu cầu hoặc xem phản hồi từ lễ tân.</p>}
  </div>
}
